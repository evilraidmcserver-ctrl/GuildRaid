package tw.tsukieru.guildraid;

import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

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
    private volatile double bank;
    /** per-guild 銀行/倉庫/快照鎖：銀行原子操作與存檔深複製共用，避免競態。 */
    private final ReentrantLock bankLock = new ReentrantLock();
    public ReentrantLock bankLock() { return bankLock; }
    /** 金額量化到分（四捨五入）；非有限值回傳 NaN 供呼叫端拒絕。 */
    public static double quantize(double amount) {
        if (!Double.isFinite(amount)) return Double.NaN;
        return java.math.BigDecimal.valueOf(amount)
                .setScale(2, java.math.RoundingMode.HALF_UP).doubleValue();
    }
    // 公會設定：友軍保護、銀行提領職位、倉庫存取職位
    private boolean friendlyFireProtection = true;
    private Rank withdrawRank = Rank.OFFICER;
    private Rank vaultRank = Rank.MEMBER;
    // 公會倉庫物品（null = 空格），大小由 level.yml 倉庫頁數決定，只增不減以免遺失物品
    private ItemStack[] vaultItems = new ItemStack[0];
    /** 公會家點；null = 尚未設定。volatile 供跨執行緒讀取。 */
    public record GuildHome(String world, double x, double y, double z, float yaw, float pitch) {}
    private volatile GuildHome home;

    public Guild(UUID id, String name, String tag, UUID leader) {
        this.id = id;
        this.name = name;
        this.tag = tag;
        this.leader = leader;
        this.members.put(leader, Rank.LEADER);
    }


    /** DB 欄位長度上限（guilds.name VARCHAR(64) / tag VARCHAR(32)），含色碼的儲存長度不得超過。 */
    public static final int MAX_STORED_NAME = 64;
    public static final int MAX_STORED_TAG = 32;
    /**
     * 設定檔可見長度上限夾制：可見字數 + 最多 8 個色碼（16 字元）不得超過 DB 欄位，
     * 否則 config 把 max 調大就會製造 MySQL strict mode 整批存檔失敗的毒丸列。
     */
    public static int clampVisibleMax(int configuredMax, int storedMax) {
        return Math.max(1, Math.min(configuredMax, storedMax - 16));
    }

    // ---- 公會名稱/前綴色碼：儲存原始 & 色碼，顯示時轉 §；§ 一律擋下防注入 ----
    private static final java.util.regex.Pattern COLOR_CODE =
            java.util.regex.Pattern.compile("&[0-9a-fk-or]", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** 去掉 & 色碼與 §，只留可見文字（長度計算、唯一性比對、log 用）。 */
    public static String stripColors(String s) {
        return s == null ? "" : COLOR_CODE.matcher(s).replaceAll("").replace("§", "");
    }
    /** & 色碼轉 § 顯示；先剝掉任何 § 防注入，無效 & 保持原樣。 */
    public static String colorize(String s) {
        if (s == null) return "";
        return COLOR_CODE.matcher(s.replace("§", ""))
                .replaceAll(m -> "§" + Character.toLowerCase(m.group().charAt(1)));
    }
    /**
     * 驗證含色碼的名稱/前綴：可見文字須符合 visibleRegex 且長度在 min–max（不含色碼）；
     * 色碼最多 8 個、總長度上限 max+16、禁止 § 與空格。
     */
    public static boolean validColored(String s, String visibleRegex, int min, int max) {
        if (s == null || s.isBlank() || s.contains("§") || s.contains(" ")) return false;
        String visible = stripColors(s);
        int codes = (s.length() - visible.length()) / 2;
        return codes <= 8 && s.length() <= max + 16
                && visible.length() >= min && visible.length() <= max
                && visible.matches(visibleRegex);
    }
    /** 前綴可見字母轉大寫，色碼字母保持原樣。 */
    public static String upperVisible(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length() && "0123456789abcdefklmnorABCDEFKLMNOR".indexOf(s.charAt(i + 1)) >= 0) {
                b.append(c).append(s.charAt(i + 1)); i++;
            } else b.append(Character.toUpperCase(c));
        }
        return b.toString();
    }
    public String displayName() { return colorize(name); }
    public String displayTag() { return colorize(tag); }
    public String plainName() { return stripColors(name); }
    public String plainTag() { return stripColors(tag); }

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
    public GuildHome home() { return home; }
    public boolean hasHome() { return home != null; }
    public void setHome(GuildHome home) { this.home = home; }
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
    /** 經驗只作抄家分數/統計。 */
    public void setXp(long xp) { this.xp = Math.max(0L, xp); }
    public void setLevel(int level) { this.level = Math.max(1, level); }
    public void setKills(long kills) { this.kills = Math.max(0L, kills); }
    public void setDeaths(long deaths) { this.deaths = Math.max(0L, deaths); }
    public void setWarWins(long warWins) { this.warWins = Math.max(0L, warWins); }
    public void setWarLosses(long warLosses) { this.warLosses = Math.max(0L, warLosses); }
    public void setBank(double bank) {
        if (!Double.isFinite(bank)) return; // 擋 NaN/Infinity，保留原值
        this.bank = Math.max(0D, quantize(bank));
    }
    public void addBank(double amount) {
        if (!Double.isFinite(amount)) return; // 擋 NaN/Infinity
        double next = bank + quantize(amount);
        if (!Double.isFinite(next)) return; // 溢位保護
        setBank(next);
    }
    /** 深複製快照（存檔序列化用）；呼叫端應在主/全域執行緒呼叫。 */
    public Guild copy() {
        bankLock.lock();
        try {
            Guild c = new Guild(id, name, tag, leader);
            c.members.clear(); c.members.putAll(members);
            c.allies.addAll(allies); c.enemies.addAll(enemies); c.wars.addAll(wars);
            c.xp = xp; c.level = level; c.kills = kills; c.deaths = deaths;
            c.warWins = warWins; c.warLosses = warLosses; c.bank = bank;
            c.friendlyFireProtection = friendlyFireProtection;
            c.withdrawRank = withdrawRank; c.vaultRank = vaultRank;
            c.home = home; // record 不可變，直接共用
            c.vaultItems = new ItemStack[vaultItems.length];
            for (int i = 0; i < vaultItems.length; i++)
                c.vaultItems[i] = vaultItems[i] == null ? null : vaultItems[i].clone();
            return c;
        } finally { bankLock.unlock(); }
    }
    /** 累積經驗（抄家分數/統計用）。 */
    public void addXp(long amount) {
        xp = Math.max(0L, xp + Math.max(0L, amount));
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
    /** 載入/reload 後夾住等級範圍。 */
    public void refreshLevel() {
        level = Math.max(1, Math.min(level, LevelConfig.current().maxLevel()));
    }
    public double kd() { return deaths <= 0 ? kills : (double) kills / deaths; }
    public double warWinRate() {
        long total = warWins + warLosses;
        return total == 0 ? 0D : (double) warWins / total;
    }
    /** 抄家分數：擊殺*3 + 公會戰勝場*100 + 經驗/10 + 等級加成。 */
    public long raidScore() { return kills * 3L + warWins * 100L + xp / 10L + levelDef().raidScoreBonus(); }
    /** 升到下一級費用（金錢，從公會銀行扣）；已滿級回傳 -1。 */
    public double nextUpgradeCost() { return LevelConfig.current().nextUpgradeCost(level); }
    public boolean isMaxLevel() { return level >= LevelConfig.current().maxLevel(); }
}
