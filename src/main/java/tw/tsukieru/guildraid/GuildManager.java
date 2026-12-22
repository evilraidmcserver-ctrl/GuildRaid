package tw.tsukieru.guildraid;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class GuildManager {
    public record PendingInvite(UUID guildId, long expiresAt) {}
    private final Map<UUID, Guild> guilds = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> playerGuild = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInvite> invites = new ConcurrentHashMap<>();
    private final Map<UUID, War> wars = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerSettings> playerSettings = new ConcurrentHashMap<>();
    /** 同一對公會宣戰冷卻：pairKey -> 上次戰爭結束時間（持久化，防重啟繞過）。 */
    private final Map<String, Long> warCooldowns = new ConcurrentHashMap<>();
    public static final long WAR_DECLARE_COOLDOWN_MS = 60L * 60L * 1000L; // 1 小時
    /** 邀請冷卻：inviter:target -> 上次邀請時間（記憶體即可）。 */
    private final Map<String, Long> inviteCooldowns = new ConcurrentHashMap<>();
    public static final long INVITE_COOLDOWN_MS = 30L * 1000L;

    public static String warPairKey(UUID a, UUID b) {
        return a.compareTo(b) <= 0 ? a + ":" + b : b + ":" + a;
    }
    /** 宣戰冷卻剩餘毫秒，0 = 可宣戰。 */
    public long warCooldownRemaining(UUID a, UUID b) {
        Long ended = warCooldowns.get(warPairKey(a, b));
        if (ended == null) return 0L;
        long remaining = ended + WAR_DECLARE_COOLDOWN_MS - System.currentTimeMillis();
        if (remaining <= 0) { warCooldowns.remove(warPairKey(a, b), ended); return 0L; }
        return remaining;
    }
    public Map<String, Long> warCooldowns() { return warCooldowns; }
    public void putLoadedWarCooldown(String pairKey, long endedAt) {
        if (pairKey != null && endedAt + WAR_DECLARE_COOLDOWN_MS > System.currentTimeMillis())
            warCooldowns.put(pairKey, endedAt);
    }

    /** 深複製整個狀態快照（存檔序列化用，呼叫端在主/全域執行緒呼叫）。 */
    public GuildManager snapshot() {
        GuildManager c = new GuildManager();
        for (Guild g : guilds.values()) {
            Guild copy = g.copy();
            c.guilds.put(copy.id(), copy);
            for (UUID member : copy.members().keySet()) c.playerGuild.put(member, copy.id());
        }
        for (War w : wars.values()) c.wars.put(w.id(), w.copy());
        for (PlayerSettings ps : playerSettings.values()) c.playerSettings.put(ps.playerId(), ps.copy());
        long now = System.currentTimeMillis();
        warCooldowns.forEach((k, v) -> { if (v + WAR_DECLARE_COOLDOWN_MS > now) c.warCooldowns.put(k, v); });
        return c;
    }

    public PlayerSettings settings(UUID player) { return playerSettings.computeIfAbsent(player, PlayerSettings::new); }
    public Collection<PlayerSettings> allSettings() { return playerSettings.values(); }
    public void putLoadedSettings(PlayerSettings ps) { playerSettings.put(ps.playerId(), ps); }

    public Collection<Guild> all() { return guilds.values(); }
    public Guild get(UUID id) { return guilds.get(id); }
    public Guild byPlayer(UUID player) { UUID id = playerGuild.get(player); return id == null ? null : guilds.get(id); }
    public Guild byName(String name) { String plain = Guild.stripColors(name); return guilds.values().stream().filter(g -> g.plainName().equalsIgnoreCase(plain) || g.plainTag().equalsIgnoreCase(plain)).findFirst().orElse(null); }
    public List<Guild> top() { return guilds.values().stream().sorted(Comparator.comparingLong(Guild::raidScore).reversed().thenComparingLong(Guild::kills).reversed()).toList(); }
    public synchronized Guild create(String name, String tag, UUID owner) {
        if (byName(name) != null || byName(tag) != null || byPlayer(owner) != null) return null;
        Guild g = new Guild(UUID.randomUUID(), name, tag, owner);
        guilds.put(g.id(), g); playerGuild.put(owner, g.id()); return g;
    }
    public void remove(Guild g) {
        guilds.remove(g.id()); g.members().keySet().forEach(playerGuild::remove);
        invites.entrySet().removeIf(e -> e.getValue().guildId().equals(g.id()));
        wars.values().stream().filter(w -> w.contains(g.id())).forEach(this::endWarDraw); // 解散停戰不發勝場
    }
    public boolean addMember(Guild g, UUID player) { if (g.isMember(player) || byPlayer(player) != null) return false; g.members().put(player, Guild.Rank.MEMBER); playerGuild.put(player, g.id()); return true; }
    public boolean removeMember(Guild g, UUID player) { if (!g.isMember(player) || g.isLeader(player)) return false; g.members().remove(player); playerGuild.remove(player); return true; }
    /** 是否已有未過期邀請（不覆寫既有邀請）。 */
    public boolean hasPendingInvite(UUID player) {
        PendingInvite inv = invites.get(player);
        if (inv == null) return false;
        if (inv.expiresAt() < System.currentTimeMillis()) { invites.remove(player, inv); return false; }
        return true;
    }
    public long inviteCooldownRemaining(UUID inviter, UUID target) {
        Long at = inviteCooldowns.get(inviter + ":" + target);
        if (at == null) return 0L;
        return Math.max(0L, at + INVITE_COOLDOWN_MS - System.currentTimeMillis());
    }
    /** 原子邀請：已有邀請或冷卻中回傳 false，不覆寫。 */
    public synchronized boolean tryInvite(UUID inviter, UUID player, Guild g, long timeoutMs) {
        if (hasPendingInvite(player)) return false;
        if (inviteCooldownRemaining(inviter, player) > 0) return false;
        invites.put(player, new PendingInvite(g.id(), System.currentTimeMillis() + timeoutMs));
        inviteCooldowns.put(inviter + ":" + player, System.currentTimeMillis());
        if (inviteCooldowns.size() > 4096) {
            long now = System.currentTimeMillis();
            inviteCooldowns.entrySet().removeIf(e -> now - e.getValue() > INVITE_COOLDOWN_MS);
        }
        return true;
    }
    public Guild consumeInvite(UUID player) { PendingInvite invite = invites.remove(player); if (invite == null || invite.expiresAt() < System.currentTimeMillis()) return null; return get(invite.guildId()); }
    public java.util.List<java.util.Map.Entry<UUID, Guild.Rank>> sortedMembers(Guild g) {
        java.util.List<java.util.Map.Entry<UUID, Guild.Rank>> list = new ArrayList<>(g.members().entrySet());
        list.sort(Comparator.comparingInt((java.util.Map.Entry<UUID, Guild.Rank> e) -> e.getValue().ordinal())
                .thenComparing(e -> org.bukkit.Bukkit.getPlayer(e.getKey()) == null));
        return list;
    }
    public boolean promote(Guild g, UUID player) { if (g.rank(player) != Guild.Rank.MEMBER) return false; g.members().put(player, Guild.Rank.OFFICER); return true; }
    public boolean demote(Guild g, UUID player) { if (g.rank(player) != Guild.Rank.OFFICER) return false; g.members().put(player, Guild.Rank.MEMBER); return true; }
    public boolean transfer(Guild g, UUID player) { if (!g.isMember(player)) return false; UUID old = g.leader(); g.members().put(old, Guild.Rank.MEMBER); g.members().put(player, Guild.Rank.LEADER); g.setLeader(player); return true; }
    public War warForGuild(UUID guildId) { for (War war : wars.values()) if (war.active() && war.contains(guildId)) return war; return null; }
    public War warBetween(UUID a, UUID b) { for (War war : wars.values()) if (war.active() && ((war.first().equals(a) && war.second().equals(b)) || (war.first().equals(b) && war.second().equals(a)))) return war; return null; }
    public List<War> activeWars() { return wars.values().stream().filter(War::active).toList(); }
    public War startWar(Guild a, Guild b, long durationMs) {
        if (warBetween(a.id(), b.id()) != null) return null;
        if (warCooldownRemaining(a.id(), b.id()) > 0) return null; // 同一對公會 1 小時冷卻
        War war = new War(UUID.randomUUID(), a.id(), b.id(), System.currentTimeMillis(), System.currentTimeMillis() + durationMs);
        wars.put(war.id(), war); a.wars().add(b.id()); b.wars().add(a.id()); a.enemies().add(b.id()); b.enemies().add(a.id()); return war;
    }
    /** 正常結束（到期/達標）：依比分發勝敗，並啟動同一對宣戰冷卻。 */
    public void endWar(War war) { finishWar(war, true, null); }
    /** 平手結束（unwar 主動停戰）：不發勝場/敗場，防刷分；仍啟動宣戰冷卻。 */
    public void endWarDraw(War war) { finishWar(war, false, null); }
    /** 投降結束：投降方直接判敗、對方判勝（不看比分，防領先時投降鎖勝）。 */
    public void endWarForfeit(War war, UUID loserGuildId) { finishWar(war, false, loserGuildId); }
    private void finishWar(War war, boolean awardByScore, UUID forfeitLoser) {
        if (!war.active()) return;
        war.setActive(false);
        warCooldowns.put(warPairKey(war.first(), war.second()), System.currentTimeMillis());
        Guild a = get(war.first()), b = get(war.second());
        if (a != null) a.wars().remove(war.second());
        if (b != null) b.wars().remove(war.first());
        if (a == null || b == null) return;
        if (forfeitLoser != null) {
            if (forfeitLoser.equals(a.id())) { b.addWarWin(); a.addWarLoss(); }
            else if (forfeitLoser.equals(b.id())) { a.addWarWin(); b.addWarLoss(); }
        } else if (awardByScore && war.firstScore() != war.secondScore()) {
            if (war.firstScore() > war.secondScore()) { a.addWarWin(); b.addWarLoss(); } else { b.addWarWin(); a.addWarLoss(); }
        }
    }
    public void putLoaded(Guild guild) { guilds.put(guild.id(), guild); }
    public void linkLoadedPlayer(UUID player, UUID guildId) { playerGuild.put(player, guildId); }
    public void putLoadedWar(War war) { wars.put(war.id(), war); }
    public void clear() { guilds.clear(); playerGuild.clear(); invites.clear(); wars.clear(); playerSettings.clear(); warCooldowns.clear(); inviteCooldowns.clear(); }
}
