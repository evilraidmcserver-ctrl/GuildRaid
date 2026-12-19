package tw.tsukieru.guildraid;

import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class Guild {
    public enum Rank { LEADER, OFFICER, MEMBER }

    private final UUID id;
    private String name;
    private String tag;
    private UUID leader;
    private final Map<UUID, Rank> members = new ConcurrentHashMap<>();
    private final Set<UUID> allies = ConcurrentHashMap.newKeySet();
    private final Set<UUID> enemies = ConcurrentHashMap.newKeySet();
    private final Set<UUID> wars = ConcurrentHashMap.newKeySet();
    private long xp;
    private int level = 1;
    private long kills;
    private long deaths;
    private long warWins;
    private long warLosses;
    private double bank;
    // 公會設定（2.2.0）：友軍保護、銀行提領職位、倉庫存取職位
    private boolean friendlyFireProtection = true;
    private Rank withdrawRank = Rank.OFFICER;
    private Rank vaultRank = Rank.MEMBER;
    // 公會倉庫物品（null = 空格），大小由 level.yml 倉庫頁數決定，只增不減以免遺失物品
    private ItemStack[] vaultItems = new ItemStack[0];

    public Guild(UUID id, String name, String tag, UUID leader) {
        this.id = id;
        this.name = name;
        this.tag = tag;
        this.leader = leader;
        this.members.put(leader, Rank.LEADER);
    }

    public UUID id() { return id; }
    public String name() { return name; }
    public String tag() { return tag; }
    public UUID leader() { return leader; }
    public Map<UUID, Rank> members() { return members; }
    public Set<UUID> allies() { return allies; }
    public Set<UUID> enemies() { return enemies; }
    public Set<UUID> wars() { return wars; }
    public long xp() { return xp; }
    public int level() { return level; }
    public long kills() { return kills; }
    public long deaths() { return deaths; }
    public long warWins() { return warWins; }
    public long warLosses() { return warLosses; }
    public double bank() { return bank; }
    public boolean friendlyFireProtection() { return friendlyFireProtection; }
    public Rank withdrawRank() { return withdrawRank; }
    public Rank vaultRank() { return vaultRank; }
    public ItemStack[] vaultItems() { return vaultItems; }
    public void setFriendlyFireProtection(boolean v) { this.friendlyFireProtection = v; }
    public void setWithdrawRank(Rank r) { if (r != null) this.withdrawRank = r; }
    public void setVaultRank(Rank r) { if (r != null) this.vaultRank = r; }
    /** 確保倉庫陣列至少有設定頁數的大小；只增不減，等級下調也不會遺失物品。 */
    public void ensureVaultSize(int slots) {
        if (vaultItems.length >= slots) return;
        ItemStack[] next = new ItemStack[slots];
        System.arraycopy(vaultItems, 0, next, 0, vaultItems.length);
        vaultItems = next;
    }
    public boolean canUseVault(UUID player) {
        Rank r = rank(player);
        return r != null && r.ordinal() <= vaultRank.ordinal();
    }
    public boolean canWithdraw(UUID player) {
        Rank r = rank(player);
        return r != null && r.ordinal() <= withdrawRank.ordinal();
    }

    public void setName(String name) { this.name = name; }
    public void setTag(String tag) { this.tag = tag; }
    public void setLeader(UUID leader) { this.leader = leader; }
    public void setXp(long xp) { this.xp = Math.max(0L, xp); recalcLevel(); }
    public void setLevel(int level) { this.level = Math.max(1, level); }
    public void setKills(long kills) { this.kills = Math.max(0L, kills); }
    public void setDeaths(long deaths) { this.deaths = Math.max(0L, deaths); }
    public void setWarWins(long warWins) { this.warWins = Math.max(0L, warWins); }
    public void setWarLosses(long warLosses) { this.warLosses = Math.max(0L, warLosses); }
    public void setBank(double bank) { this.bank = Math.max(0D, bank); }
    public void addBank(double amount) { setBank(bank + amount); }
    public boolean addXp(long amount) {
        int old = level;
        xp = Math.max(0L, xp + Math.max(0L, amount));
        recalcLevel();
        return level > old;
    }
    public void addKill() { kills++; }
    public void addDeath() { deaths++; }
    public void addWarWin() { warWins++; }
    public void addWarLoss() { warLosses++; }
    public Rank rank(UUID player) { return members.get(player); }
    public boolean isMember(UUID player) { return members.containsKey(player); }
    public boolean canManage(UUID player) { return rank(player) == Rank.LEADER || rank(player) == Rank.OFFICER; }
    public boolean isLeader(UUID player) { return rank(player) == Rank.LEADER; }
    public LevelConfig.LevelDef levelDef() { return LevelConfig.current().def(level); }
    public int maxMembers() { return levelDef().maxMembers(); }
    /** 依 level.yml 重新計算等級（載入或 reload 後呼叫）。 */
    public void refreshLevel() { recalcLevel(); }
    public double kd() { return deaths <= 0 ? kills : (double) kills / deaths; }
    public double warWinRate() {
        long total = warWins + warLosses;
        return total == 0 ? 0D : (double) warWins / total;
    }
    public long raidScore() { return kills * 3L + warWins * 100L + levelDef().raidScoreBonus(); }
    public long xpToNextLevel() { return LevelConfig.current().xpToNext(level, xp); }
    public boolean isMaxLevel() { return level >= LevelConfig.current().maxLevel(); }
    private void recalcLevel() { level = LevelConfig.current().levelForXp(xp); }
}
