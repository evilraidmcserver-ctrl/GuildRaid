package tw.tsukieru.guildraid;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * 公會等級設定（level.yml）：每級可自定義經驗門檻、人數上限、倉庫頁數、
 * 銀行上限、抄家分數加成、經驗加成、盟友與公會戰上限。
 * 檔案缺失或格式錯誤時改用內建預設（與舊版寫死公式相同的曲線）。
 */
public final class LevelConfig {
    public record LevelDef(int level, long xpRequired, int maxMembers, int warehousePages,
                           double bankLimit, long raidScoreBonus, int xpBonusPercent,
                           int allyLimit, int warLimit) {
        public boolean bankUnlimited() { return bankLimit < 0; }
    }

    private static volatile LevelConfig current = defaults();

    private final List<LevelDef> levels; // index 0 = Lv.1，依 xpRequired 遞增

    private LevelConfig(List<LevelDef> levels) { this.levels = levels; }

    public static LevelConfig current() { return current; }
    public static void install(LevelConfig config) { if (config != null) current = config; }

    public int maxLevel() { return levels.size(); }
    public List<LevelDef> all() { return levels; }

    /** 指定等級的定義（超出範圍夾到 1..maxLevel）。 */
    public LevelDef def(int level) {
        return levels.get(Math.max(1, Math.min(level, levels.size())) - 1);
    }

    /** 依累積經驗計算等級。 */
    public int levelForXp(long xp) {
        int result = 1;
        for (LevelDef def : levels) {
            if (xp >= def.xpRequired()) result = def.level();
            else break;
        }
        return result;
    }

    /** 距離下一級還差多少經驗；已滿級回傳 0。 */
    public long xpToNext(int level, long xp) {
        if (level >= levels.size()) return 0L;
        return Math.max(0L, levels.get(level).xpRequired() - xp);
    }

    /** 目前等級內的經驗進度 0.0–1.0；滿級為 1.0。 */
    public double progress(int level, long xp) {
        if (level >= levels.size()) return 1.0;
        long from = def(level).xpRequired();
        long to = levels.get(level).xpRequired();
        if (to <= from) return 1.0;
        return Math.max(0.0, Math.min(1.0, (double) (xp - from) / (double) (to - from)));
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
                long xp = sec.getLong("xp-required", prev == null ? 0L : prev.xpRequired());
                if (lv == 1) xp = 0L;
                else if (xp <= prev.xpRequired()) xp = prev.xpRequired() + 1L; // 門檻強制遞增
                LevelDef def = new LevelDef(lv, xp,
                        Math.max(1, sec.getInt("max-members", prev == null ? 8 : prev.maxMembers())),
                        Math.max(1, sec.getInt("warehouse-pages", prev == null ? 1 : prev.warehousePages())),
                        sec.getDouble("bank-limit", prev == null ? 100000D : prev.bankLimit()),
                        sec.getLong("raid-score-bonus", prev == null ? 10L : prev.raidScoreBonus()),
                        Math.max(0, sec.getInt("xp-bonus-percent", prev == null ? 0 : prev.xpBonusPercent())),
                        Math.max(0, sec.getInt("ally-limit", prev == null ? 1 : prev.allyLimit())),
                        Math.max(1, sec.getInt("war-limit", prev == null ? 1 : prev.warLimit())));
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

    /** 內建預設：經驗門檻與人數沿用舊版公式曲線，確保既有公會等級不跳動。 */
    public static LevelConfig defaults() {
        long[] xp = {0, 250, 1000, 2250, 4000, 6250, 9000, 12250, 16000, 20250};
        int[] members = {8, 10, 12, 14, 16, 18, 20, 22, 24, 26};
        int[] pages = {1, 2, 2, 3, 3, 4, 4, 5, 5, 6};
        double[] bank = {100000, 250000, 500000, 1000000, 2000000, 3500000, 5000000, 7500000, 10000000, -1};
        int[] xpBonus = {0, 0, 5, 5, 10, 10, 15, 15, 20, 25};
        int[] ally = {1, 2, 2, 3, 3, 4, 4, 5, 5, 6};
        int[] war = {1, 2, 2, 3, 3, 3, 4, 4, 5, 5};
        List<LevelDef> out = new ArrayList<>();
        for (int i = 0; i < xp.length; i++) {
            out.add(new LevelDef(i + 1, xp[i], members[i], pages[i], bank[i],
                    (i + 1) * 10L, xpBonus[i], ally[i], war[i]));
        }
        return new LevelConfig(List.copyOf(out));
    }
}
