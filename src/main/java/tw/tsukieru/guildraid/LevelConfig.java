package tw.tsukieru.guildraid;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * 公會等級設定（level.yml）：每級可自定義升級費用（金錢，從公會銀行扣）、
 * 人數上限、倉庫頁數、銀行上限、抄家分數加成、經驗加成、盟友與公會戰上限。
 * 擊殺經驗只累積抄家分數/統計；升級由會長/副會長手動付費
 * （/guild upgrade 或公會設定）。
 * 檔案缺失或格式錯誤時改用內建預設。
 */
public final class LevelConfig {
    public record LevelDef(int level, int maxMembers, int warehousePages,
                           double bankLimit, long raidScoreBonus, int xpBonusPercent,
                           int allyLimit, int warLimit, double upgradeCost) {
        public boolean bankUnlimited() { return bankLimit < 0; }
    }

    /** 內建預設升級費用（升到該級所需，從公會銀行扣）；level.yml 缺欄位時用此值。 */
    public static double defaultUpgradeCost(int level) {
        double[] cost = {0, 5000, 15000, 40000, 80000, 150000, 250000, 400000, 650000, 1000000};
        if (level <= 1) return 0D;
        if (level <= cost.length) return cost[level - 1];
        double v = cost[cost.length - 1];
        for (int i = cost.length; i < level; i++) v *= 1.5D;
        return Math.round(v / 1000D) * 1000D;
    }
    /** 升到下一級的費用；已滿級回傳 -1。 */
    public double nextUpgradeCost(int level) {
        if (level >= levels.size()) return -1D;
        return levels.get(level).upgradeCost(); // index level = 下一級
    }

    private static volatile LevelConfig current = defaults();

    private final List<LevelDef> levels; // index 0 = Lv.1

    private LevelConfig(List<LevelDef> levels) { this.levels = levels; }

    public static LevelConfig current() { return current; }
    public static void install(LevelConfig config) { if (config != null) current = config; }

    public int maxLevel() { return levels.size(); }
    public List<LevelDef> all() { return levels; }

    /** 指定等級的定義（超出範圍夾到 1..maxLevel）。 */
    public LevelDef def(int level) {
        return levels.get(Math.max(1, Math.min(level, levels.size())) - 1);
    }

    /** 從 level.yml 載入；任何錯誤都回傳內建預設並記錄警告。 */
    public static LevelConfig load(GuildRaidPlugin plugin) {
        try {
            File file = new File(plugin.getDataFolder(), "level.yml");
            if (!file.exists()) plugin.saveResource("level.yml", false);
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            ConfigurationSection root = yaml.getConfigurationSection("levels");
            if (root == null) throw new IllegalStateException("level.yml 缺少 levels 區段");

            TreeMap<Integer, ConfigurationSection> sections = new TreeMap<>();
            for (String key : root.getKeys(false)) {
                try {
                    int lv = Integer.parseInt(key.trim());
                    ConfigurationSection sec = root.getConfigurationSection(key);
                    if (lv >= 1 && sec != null) sections.put(lv, sec);
                } catch (NumberFormatException ignored) { }
            }
            if (sections.isEmpty()) throw new IllegalStateException("level.yml 沒有任何有效等級");

            List<LevelDef> out = new ArrayList<>();
            LevelDef prev = null;
            int expected = 1;
            for (var entry : sections.entrySet()) {
                ConfigurationSection sec = entry.getValue();
                // 等級編號不連續時以順序重新編號，避免跳級混亂
                int lv = expected++;
                double upgradeCost = sec.contains("upgrade-cost")
                        ? sec.getDouble("upgrade-cost") : defaultUpgradeCost(lv);
                if (lv == 1 || !Double.isFinite(upgradeCost) || upgradeCost < 0)
                    upgradeCost = lv == 1 ? 0D : defaultUpgradeCost(lv);
                upgradeCost = Guild.quantize(upgradeCost);
                LevelDef def = new LevelDef(lv,
                        Math.max(1, sec.getInt("max-members", prev == null ? 8 : prev.maxMembers())),
                        Math.max(1, sec.getInt("warehouse-pages", prev == null ? 1 : prev.warehousePages())),
                        sec.getDouble("bank-limit", prev == null ? 100000D : prev.bankLimit()),
                        sec.getLong("raid-score-bonus", prev == null ? 10L : prev.raidScoreBonus()),
                        Math.max(0, sec.getInt("xp-bonus-percent", prev == null ? 0 : prev.xpBonusPercent())),
                        Math.max(0, sec.getInt("ally-limit", prev == null ? 1 : prev.allyLimit())),
                        Math.max(1, sec.getInt("war-limit", prev == null ? 1 : prev.warLimit())),
                        upgradeCost);
                out.add(def);
                prev = def;
            }
            plugin.getLogger().info("level.yml 載入完成：共 " + out.size() + " 個公會等級。");
            return new LevelConfig(List.copyOf(out));
        } catch (Exception e) {
            plugin.getLogger().warning("level.yml 載入失敗（" + e.getMessage() + "），改用內建預設等級。");
            return defaults();
        }
    }

    /** 內建預設等級權益。 */
    public static LevelConfig defaults() {
        int[] members = {8, 10, 12, 14, 16, 18, 20, 22, 24, 26};
        int[] pages = {1, 2, 2, 3, 3, 4, 4, 5, 5, 6};
        double[] bank = {100000, 250000, 500000, 1000000, 2000000, 3500000, 5000000, 7500000, 10000000, -1};
        int[] xpBonus = {0, 0, 5, 5, 10, 10, 15, 15, 20, 25};
        int[] ally = {1, 2, 2, 3, 3, 4, 4, 5, 5, 6};
        int[] war = {1, 2, 2, 3, 3, 3, 4, 4, 5, 5};
        List<LevelDef> out = new ArrayList<>();
        for (int i = 0; i < members.length; i++) {
            out.add(new LevelDef(i + 1, members[i], pages[i], bank[i],
                    (i + 1) * 10L, xpBonus[i], ally[i], war[i], defaultUpgradeCost(i + 1)));
        }
        return new LevelConfig(List.copyOf(out));
    }
}
