package tw.tsukieru.guildraid;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class GuildManager {
    public record PendingInvite(UUID guildId, long expiresAt) {}
    private final Map<UUID, Guild> guilds = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> playerGuild = new ConcurrentHashMap<>();
    private final Map<UUID, PendingInvite> invites = new ConcurrentHashMap<>();
    private final Map<UUID, War> wars = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerSettings> playerSettings = new ConcurrentHashMap<>();

    public PlayerSettings settings(UUID player) { return playerSettings.computeIfAbsent(player, PlayerSettings::new); }
    public Collection<PlayerSettings> allSettings() { return playerSettings.values(); }
    public void putLoadedSettings(PlayerSettings ps) { playerSettings.put(ps.playerId(), ps); }

    public Collection<Guild> all() { return guilds.values(); }
    public Guild get(UUID id) { return guilds.get(id); }
    public Guild byPlayer(UUID player) { UUID id = playerGuild.get(player); return id == null ? null : guilds.get(id); }
    public Guild byName(String name) { return guilds.values().stream().filter(g -> g.name().equalsIgnoreCase(name) || g.tag().equalsIgnoreCase(name)).findFirst().orElse(null); }
    public List<Guild> top() { return guilds.values().stream().sorted(Comparator.comparingLong(Guild::raidScore).reversed().thenComparingLong(Guild::kills).reversed()).toList(); }
    public synchronized Guild create(String name, String tag, UUID owner) {
        if (byName(name) != null || byName(tag) != null || byPlayer(owner) != null) return null;
        Guild g = new Guild(UUID.randomUUID(), name, tag, owner);
        guilds.put(g.id(), g); playerGuild.put(owner, g.id()); return g;
    }
    public void remove(Guild g) {
        guilds.remove(g.id()); g.members().keySet().forEach(playerGuild::remove);
        invites.entrySet().removeIf(e -> e.getValue().guildId().equals(g.id()));
        wars.values().stream().filter(w -> w.contains(g.id())).forEach(this::endWar);
    }
    public boolean addMember(Guild g, UUID player) { if (g.isMember(player) || byPlayer(player) != null) return false; g.members().put(player, Guild.Rank.MEMBER); playerGuild.put(player, g.id()); return true; }
    public boolean removeMember(Guild g, UUID player) { if (!g.isMember(player) || g.isLeader(player)) return false; g.members().remove(player); playerGuild.remove(player); return true; }
    public void invite(UUID player, Guild g, long timeoutMs) { invites.put(player, new PendingInvite(g.id(), System.currentTimeMillis() + timeoutMs)); }
    public Guild consumeInvite(UUID player) { PendingInvite invite = invites.remove(player); if (invite == null || invite.expiresAt() < System.currentTimeMillis()) return null; return get(invite.guildId()); }
    public java.util.List<java.util.Map.Entry<UUID, Guild.Rank>> sortedMembers(Guild g) {
        java.util.List<java.util.Map.Entry<UUID, Guild.Rank>> list = new ArrayList<>(g.members().entrySet());
        list.sort(Comparator.comparingInt((java.util.Map.Entry<UUID, Guild.Rank> e) -> e.getValue().ordinal())
                .thenComparing(e -> org.bukkit.Bukkit.getPlayer(e.getKey()) == null));
        return list;
    }
    public int pendingInviteCount() { return invites.size(); }
    public boolean promote(Guild g, UUID player) { if (g.rank(player) != Guild.Rank.MEMBER) return false; g.members().put(player, Guild.Rank.OFFICER); return true; }
    public boolean demote(Guild g, UUID player) { if (g.rank(player) != Guild.Rank.OFFICER) return false; g.members().put(player, Guild.Rank.MEMBER); return true; }
    public boolean transfer(Guild g, UUID player) { if (!g.isMember(player)) return false; UUID old = g.leader(); g.members().put(old, Guild.Rank.MEMBER); g.members().put(player, Guild.Rank.LEADER); g.setLeader(player); return true; }
    public War warForGuild(UUID guildId) { for (War war : wars.values()) if (war.active() && war.contains(guildId)) return war; return null; }
    public War warBetween(UUID a, UUID b) { for (War war : wars.values()) if (war.active() && ((war.first().equals(a) && war.second().equals(b)) || (war.first().equals(b) && war.second().equals(a)))) return war; return null; }
    public List<War> activeWars() { return wars.values().stream().filter(War::active).toList(); }
    public War startWar(Guild a, Guild b, long durationMs) {
        if (warBetween(a.id(), b.id()) != null) return null;
        War war = new War(UUID.randomUUID(), a.id(), b.id(), System.currentTimeMillis(), System.currentTimeMillis() + durationMs);
        wars.put(war.id(), war); a.wars().add(b.id()); b.wars().add(a.id()); a.enemies().add(b.id()); b.enemies().add(a.id()); return war;
    }
    public void endWar(War war) {
        if (!war.active()) return;
        war.setActive(false);
        Guild a = get(war.first()), b = get(war.second());
        if (a != null) a.wars().remove(war.second());
        if (b != null) b.wars().remove(war.first());
        if (a != null && b != null && war.firstScore() != war.secondScore()) {
            if (war.firstScore() > war.secondScore()) { a.addWarWin(); b.addWarLoss(); } else { b.addWarWin(); a.addWarLoss(); }
        }
    }
    public Map<String, Object> serializeGuild(Guild g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", g.id().toString()); m.put("name", g.name()); m.put("tag", g.tag()); m.put("leader", g.leader().toString());
        Map<String, String> members = new LinkedHashMap<>(); g.members().forEach((u, r) -> members.put(u.toString(), r.name())); m.put("members", members);
        m.put("allies", g.allies().stream().map(UUID::toString).toList()); m.put("enemies", g.enemies().stream().map(UUID::toString).toList()); m.put("wars", g.wars().stream().map(UUID::toString).toList());
        m.put("friendly-fire-protection", g.friendlyFireProtection()); m.put("withdraw-rank", g.withdrawRank().name()); m.put("vault-rank", g.vaultRank().name());
        m.put("xp", g.xp()); m.put("level", g.level()); m.put("kills", g.kills()); m.put("deaths", g.deaths()); m.put("war-wins", g.warWins()); m.put("war-losses", g.warLosses()); m.put("bank", g.bank());
        return m;
    }
    public Map<String, Object> serializeWar(War war) {
        Map<String, Object> m = new LinkedHashMap<>(); m.put("id", war.id().toString()); m.put("first", war.first().toString()); m.put("second", war.second().toString()); m.put("started-at", war.startedAt()); m.put("ends-at", war.endsAt()); m.put("first-score", war.firstScore()); m.put("second-score", war.secondScore()); return m;
    }
    @SuppressWarnings("unchecked") public void deserializeGuild(Map<?, ?> m) {
        try {
            UUID id = UUID.fromString(String.valueOf(m.get("id"))); Guild g = new Guild(id, String.valueOf(m.get("name")), String.valueOf(m.get("tag")), UUID.fromString(String.valueOf(m.get("leader"))));
            Object rawMembers = m.get("members"); if (rawMembers instanceof Map<?, ?> members) members.forEach((k,v) -> { try { g.members().put(UUID.fromString(String.valueOf(k)), Guild.Rank.valueOf(String.valueOf(v))); } catch (Exception ignored) {} });
            g.members().put(g.leader(), Guild.Rank.LEADER); for (UUID u : g.members().keySet()) playerGuild.put(u, id);
            parseSet(m.get("allies"), g.allies()); parseSet(m.get("enemies"), g.enemies()); parseSet(m.get("wars"), g.wars()); g.setXp(longNum(m.get("xp"))); g.setLevel(intNum(m.get("level"))); g.setKills(longNum(m.get("kills"))); g.setDeaths(longNum(m.get("deaths"))); g.setWarWins(intNum(m.get("war-wins"))); g.setWarLosses(intNum(m.get("war-losses"))); g.setBank(doubleNum(m.get("bank")));
            g.setFriendlyFireProtection(bool(m.get("friendly-fire-protection"), true));
            try { g.setWithdrawRank(Guild.Rank.valueOf(String.valueOf(m.get("withdraw-rank")))); } catch (Exception ignored) {}
            try { g.setVaultRank(Guild.Rank.valueOf(String.valueOf(m.get("vault-rank")))); } catch (Exception ignored) {}
            guilds.put(id, g);
        } catch (Exception ignored) {}
    }
    public void deserializeWar(Map<?, ?> m) { try { War w = new War(UUID.fromString(String.valueOf(m.get("id"))), UUID.fromString(String.valueOf(m.get("first"))), UUID.fromString(String.valueOf(m.get("second"))), longNum(m.get("started-at")), longNum(m.get("ends-at"))); w.setFirstScore(intNum(m.get("first-score"))); w.setSecondScore(intNum(m.get("second-score"))); wars.put(w.id(), w); } catch (Exception ignored) {} }
    public void putLoaded(Guild guild) { guilds.put(guild.id(), guild); }
    public void linkLoadedPlayer(UUID player, UUID guildId) { playerGuild.put(player, guildId); }
    public void putLoadedWar(War war) { wars.put(war.id(), war); }
    public void clear() { guilds.clear(); playerGuild.clear(); invites.clear(); wars.clear(); playerSettings.clear(); }
    private static boolean bool(Object o, boolean fallback) { return o instanceof Boolean b ? b : fallback; }
    private static long longNum(Object o) { return o instanceof Number n ? n.longValue() : 0L; }
    private static int intNum(Object o) { return o instanceof Number n ? n.intValue() : 1; }
    private static double doubleNum(Object o) { return o instanceof Number n ? n.doubleValue() : 0D; }
    private static void parseSet(Object o, Set<UUID> out) { if (o instanceof Collection<?> c) for (Object x : c) try { out.add(UUID.fromString(String.valueOf(x))); } catch (Exception ignored) {} }
}
