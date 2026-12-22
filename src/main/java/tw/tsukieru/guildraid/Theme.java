package tw.tsukieru.guildraid;

import java.util.Collection;
import java.util.stream.Collectors;

/**
 * EVIL RAID 統一視覺主題：黑紅金配色（§4/§c/§6/§f/§7/§8）、繁體中文、
 * 基岩版能正常顯示的符號（◆ ▲ ● ★ $）。
 * Java Dialog 與基岩表單共用這裡的文案，確保兩邊風格一致。
 */
public final class Theme {
    private Theme() {}

    public static final String PREFIX = "§8[§6公會§8] §7";
    public static final String SEP = "§8§m------------------------";
    public static final String SEP_GOLD = "§8§m-----------§r §6◆ §8§m-----------";

    /** 進度條（20 格），Java 與基岩版皆可顯示。 */
    public static String progressBar(double ratio) {
        int filled = (int) Math.round(Math.max(0, Math.min(1, ratio)) * 20);
        return "§6" + "■".repeat(filled) + "§8" + "■".repeat(20 - filled);
    }

    public static String bankLimitText(GuildRaidPlugin plugin, LevelConfig.LevelDef def) {
        return def.bankUnlimited() ? "§6無上限" : "§6" + plugin.money(def.bankLimit());
    }

    // 主選單入口（Java Dialog 與基岩表單共用，順序與 action 對應，見 mainButtons/mainActions）
    public static final String[] MAIN_ACTIONS = {
            "vault", "home", "members", "settings", "wallet", "chat", "info",
            "list", "top", "war", "relations", "personal", "disband"
    };
    public static String[] mainButtons(boolean guildChatOn, boolean homeSet) {
        return new String[]{
                "§6◆ §f公會倉庫",
                "§6◆ §f公會家" + (homeSet ? "" : " §8[§7未設定§8]"),
                "§c● §f公會玩家", "§7◆ §f公會設定",
                "§6$ §f公會錢包",
                "§c● §f公會聊天 " + (guildChatOn ? "§8[§6開§8]" : "§8[§7關§8]"),
                "§6◆ §f公會資訊", "§7● §f查看所有公會", "§6★ §f排行榜",
                "§4▲ §f公會戰", "§7◆ §f外交", "§8● §f個人設定", "§4▲ §f解散公會"
        };
    }
    public static final String[] NO_GUILD_ACTIONS = {"create", "accept", "list", "top", "personal"};
    public static final String[] NO_GUILD_BUTTONS = {
            "§6★ §f建立公會", "§c● §f接受邀請", "§7● §f查看所有公會",
            "§6★ §f排行榜", "§8● §f個人設定"
    };
    public static String onOff(boolean v) { return v ? "§6開" : "§7關"; }
    public static final String BACK_BUTTON = "§8◆ §f返回公會面板";

    /** Java Dialog 按鈕提示（滑鼠停留顯示）；基岩版不使用。 */
    public static String tooltip(String action) {
        return switch (action) {
            case "vault" -> "§7開啟公會倉庫（頁數依等級）";
            case "home" -> "§7傳送到公會家（讀取中不可移動）";
            case "members" -> "§7查看成員與在線狀態";
            case "settings" -> "§7會長/副會長可修改公會設定";
            case "wallet" -> "§7公會銀行存入與提領";
            case "chat" -> "§7切換公會聊天模式";
            case "info" -> "§7公會資訊與等級權益";
            case "list" -> "§7查看伺服器所有公會";
            case "top" -> "§7依抄家分數排行";
            case "war" -> "§7查看公會戰狀態";
            case "relations" -> "§7盟友、敵對與戰爭關係";
            case "personal" -> "§7聊天、邀請與通知開關";
            case "disband" -> "§c解散公會（無法復原）";
            case "create" -> "§7建立你的公會";
            case "accept" -> "§7接受公會邀請";
            case "main" -> "§7返回公會面板";
            default -> null;
        };
    }

    public static String title(String text) {
        return "§8[§6公會§8] §f" + text;
    }

    public static String rankName(Guild.Rank rank) {
        if (rank == null) return "成員";
        return switch (rank) {
            case LEADER -> "會長";
            case OFFICER -> "副會長";
            case MEMBER -> "成員";
        };
    }

    public static String rankIcon(Guild.Rank rank) {
        if (rank == null) return "§7●";
        return switch (rank) {
            case LEADER -> "§6★";
            case OFFICER -> "§c◆";
            case MEMBER -> "§7●";
        };
    }

    /** 尚未加入公會時的主面板內容。 */
    public static String noGuildBody() {
        return SEP + "\n"
                + "§6◆ §f§l公會系統\n"
                + "§7建立或加入公會，累積你的抄家分數。\n"
                + "\n"
                + "§4▲ §7公會戰　擊殺計分、爭奪勝場\n"
                + "§6$ §7公會銀行　成員共同資金\n"
                + "§6★ §7抄家排行　擊殺與勝場決定名次\n"
                + SEP;
    }

    /** 公會資訊卡；showBank 僅限成員（自己公會）時為 true，非成員不顯示銀行餘額。 */
    public static String guildCard(GuildRaidPlugin plugin, Guild g, boolean showBank) {
        double cost = g.nextUpgradeCost();
        String upgradeLine;
        if (g.isMaxLevel()) upgradeLine = "§6★ §7已滿級";
        else if (showBank) {
            double ratio = cost <= 0 ? 1.0 : Math.min(1.0, g.bank() / cost);
            upgradeLine = "§7升 Lv." + (g.level() + 1) + " 需 §6" + plugin.money(cost)
                    + " " + progressBar(ratio)
                    + (g.bank() >= cost ? " §6可升級（/guild upgrade）" : " §8還差 §6" + plugin.money(cost - g.bank()));
        } else upgradeLine = "§7升 Lv." + (g.level() + 1) + " 需 §6" + plugin.money(cost);
        return SEP_GOLD + "\n"
                + "§6◆ §f§l" + g.displayName() + " §8[§c" + g.displayTag() + "§8] §6★ §fLv." + g.level()
                + (g.isMaxLevel() ? " §6§lMAX" : "") + "\n"
                + upgradeLine + "\n"
                + "§c● §7成員 §f" + g.members().size() + "§8/§f" + plugin.maxMembers(g)
                + " §8| §7抄家分數 §6" + g.raidScore()
                + " §8| §7經驗 §f" + g.xp() + "\n"
                + "§7◆ §7戰績 §f" + g.kills() + " §7殺 §8/ §f" + g.deaths() + " §7死"
                + " §8| §7K/D §f" + String.format("%.2f", g.kd()) + "\n"
                + "§4▲ §7公會戰 §f" + g.warWins() + " §7勝 §8/ §f" + g.warLosses() + " §7敗"
                + " §8| §7勝率 §f" + Math.round(g.warWinRate() * 100) + "%\n"
                + (showBank
                        ? "§6$ §7銀行 §6" + plugin.money(g.bank()) + " §8/ " + bankLimitText(plugin, g.levelDef())
                                + " §8| §7倉庫 §f" + g.levelDef().warehousePages() + " §7頁\n"
                        : "§6◆ §7倉庫 §f" + g.levelDef().warehousePages() + " §7頁\n")
                + SEP;
    }

    /** 外交關係內容（盟友 / 敵對 / 戰爭中）。 */
    public static String relationsBody(GuildRaidPlugin plugin, Guild g) {
        return SEP + "\n"
                + "§6◆ §f§l外交關係 §8[§c" + g.displayTag() + "§8]\n"
                + "§6★ §7盟友 §f" + tagList(plugin, g.allies()) + "\n"
                + "§c● §7敵對 §f" + tagList(plugin, g.enemies()) + "\n"
                + "§4▲ §7戰爭中 §f" + tagList(plugin, g.wars()) + "\n"
                + SEP;
    }

    /** 公會戰狀態內容；沒有戰爭時 war 為 null。 */
    public static String warBody(GuildRaidPlugin plugin, Guild g, War war) {
        if (war == null) {
            return SEP + "\n"
                    + "§4▲ §f§l公會戰\n"
                    + "§7目前沒有進行中的戰爭。\n"
                    + "§7會長可輸入 §f/guild war <前綴> §7向其他公會宣戰。\n"
                    + SEP;
        }
        Guild other = plugin.guilds().get(war.opponent(g.id()));
        long remaining = Math.max(0L, war.endsAt() - System.currentTimeMillis());
        return SEP + "\n"
                + "§4▲ §f§l公會戰 §8[§c" + g.displayTag() + "§8] §7對 §8[§c"
                + (other == null ? "?" : other.displayTag()) + "§8]\n"
                + "§c● §7比分 §f" + war.scoreOf(g.id()) + " §8- §f" + war.enemyScoreOf(g.id())
                + " §8| §7目標 §f" + plugin.getConfig().getInt("settings.war-win-points", 50) + " §7分\n"
                + "§7◆ §7剩餘時間 §f" + formatDuration(remaining) + "\n"
                + SEP;
    }

    public static String tagList(GuildRaidPlugin plugin, Collection<java.util.UUID> ids) {
        String joined = ids.stream()
                .map(plugin.guilds()::get)
                .filter(x -> x != null)
                .map(x -> "§8[§c" + x.displayTag() + "§8]§f")
                .collect(Collectors.joining("§7、"));
        return joined.isEmpty() ? "§8無" : joined;
    }

    public static String formatDuration(long millis) {
        long totalSeconds = millis / 1000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        if (minutes >= 60) return (minutes / 60) + " 小時 " + (minutes % 60) + " 分";
        return minutes + " 分 " + seconds + " 秒";
    }

    /** 公會錢包內容。 */
    public static String walletBody(GuildRaidPlugin plugin, Guild g, org.bukkit.entity.Player p) {
        double limit = g.levelDef().bankLimit();
        String usage = limit > 0
                ? " " + progressBar(g.bank() / limit) + " §8" + Math.min(100, Math.round(g.bank() / limit * 100)) + "%"
                : "";
        return SEP + "\n"
                + "§6$ §f§l公會錢包 §8[§c" + g.displayTag() + "§8] §7Lv." + g.level() + "\n"
                + "§7公會餘額 §6" + plugin.money(g.bank()) + " §8/ " + bankLimitText(plugin, g.levelDef()) + usage + "\n"
                + "§7你的餘額 §6" + plugin.money(plugin.economy() == null ? 0 : plugin.economy().balance(p)) + "\n"
                + "§7提領權限 §f" + rankName(g.withdrawRank()) + " §7以上"
                + (g.canWithdraw(p.getUniqueId()) ? " §8（你可提領）" : " §8（你不可提領）") + "\n"
                + (g.isMaxLevel() ? "§6★ §7已滿級\n"
                        : "§6★ §7升 Lv." + (g.level() + 1) + " 需 §6" + plugin.money(g.nextUpgradeCost())
                                + "§7（從公會銀行扣，§f/guild upgrade§7）\n")
                + SEP;
    }

    /** 公會設定內容（目前值，含金錢升級資訊；僅成員畫面使用）。 */
    public static String settingsBody(GuildRaidPlugin plugin, Guild g) {
        double cost = g.nextUpgradeCost();
        return SEP + "\n"
                + "§7◆ §f§l公會設定 §8[§c" + g.displayTag() + "§8] §7Lv." + g.level() + "\n"
                + "§7名稱 §f" + g.displayName() + " §8| §7前綴 §f" + g.displayTag() + "\n"
                + "§7友軍保護 " + onOff(g.friendlyFireProtection()) + "\n"
                + "§7銀行提領職位 §f" + rankName(g.withdrawRank()) + " §7以上\n"
                + "§7倉庫存取職位 §f" + rankName(g.vaultRank()) + " §7以上\n"
                + (g.isMaxLevel() ? "§6★ §7已滿級\n"
                        : "§6$ §7升 Lv." + (g.level() + 1) + " 需 §6" + plugin.money(cost)
                                + "§7（銀行 §6" + plugin.money(g.bank()) + "§7）\n")
                + SEP;
    }

    /** 個人設定內容。 */
    public static String personalBody(PlayerSettings ps) {
        return SEP + "\n"
                + "§8● §f§l個人設定\n"
                + "§7公會聊天 " + onOff(ps.guildChat()) + " §8（開啟後聊天只送公會成員）\n"
                + "§7接受公會邀請 " + onOff(ps.acceptInvites()) + "\n"
                + "§7公會訊息通知 " + onOff(ps.notifications()) + "\n"
                + SEP;
    }

    /** 排行榜內容（前 10 名）。 */
    public static String topBody(GuildRaidPlugin plugin) {
        java.util.List<Guild> top = plugin.guilds().top();
        StringBuilder b = new StringBuilder(SEP + "\n§6★ §f§l排行榜 §7（依抄家分數）\n");
        if (top.isEmpty()) b.append("§7目前尚無公會。\n");
        for (int i = 0; i < Math.min(10, top.size()); i++) {
            Guild g = top.get(i);
            String medal = switch (i) { case 0 -> "§6★"; case 1 -> "§f★"; case 2 -> "§c★"; default -> "§8◆"; };
            b.append(medal).append(" §f#").append(i + 1).append(" §8[§c").append(g.displayTag()).append("§8] §f")
                    .append(g.displayName()).append(" §8| §7抄家分數 §6").append(g.raidScore())
                    .append(" §8| §7Lv.").append(g.level()).append("\n");
        }
        return b.append(SEP).toString();
    }

    /** 所有公會列表內容（分頁）。 */
    public static String listBody(GuildRaidPlugin plugin, int page, int perPage) {
        java.util.List<Guild> all = plugin.guilds().top();
        int pages = Math.max(1, (all.size() + perPage - 1) / perPage);
        int cur = Math.max(0, Math.min(page, pages - 1));
        StringBuilder b = new StringBuilder(SEP + "\n§7● §f§l所有公會 §7（共 §f" + all.size()
                + " §7個，第 §f" + (cur + 1) + "§8/§f" + pages + " §7頁）\n");
        if (all.isEmpty()) b.append("§7目前尚無公會。\n");
        for (int i = cur * perPage; i < Math.min(all.size(), (cur + 1) * perPage); i++) {
            Guild g = all.get(i);
            b.append("§8[§c").append(g.displayTag()).append("§8] §f").append(g.displayName())
                    .append(" §8| §7Lv.").append(g.level())
                    .append(" §8| §7成員 §f").append(g.members().size())
                    .append(" §8| §7抄家分數 §6").append(g.raidScore()).append("\n");
        }
        b.append("§7點選下方公會查看資訊。\n");
        return b.append(SEP).toString();
    }

    /** 成員列表內容。 */
    public static String membersBody(GuildRaidPlugin plugin, Guild g) {
        var sorted = plugin.guilds().sortedMembers(g);
        long online = sorted.stream().filter(e -> org.bukkit.Bukkit.getPlayer(e.getKey()) != null).count();
        StringBuilder b = new StringBuilder(SEP + "\n§c● §f§l公會玩家 §8[§c" + g.displayTag() + "§8] §7"
                + g.members().size() + "§8/§7" + plugin.maxMembers(g) + " 人 §8| §7在線 §f" + online + "\n");
        for (var e : sorted) {
            org.bukkit.entity.Player on = org.bukkit.Bukkit.getPlayer(e.getKey());
            String name = on != null ? on.getName() : plugin.offlineName(e.getKey());
            b.append(rankIcon(e.getValue())).append(" ").append(on != null ? "§f" : "§8").append(name)
                    .append(" §7").append(rankName(e.getValue()))
                    .append(on != null ? " §8| §6在線\n" : " §8| 離線\n");
        }
        return b.append(SEP).toString();
    }

    /** showBank 僅限成員：顯示目前銀行餘額與下一級升級費用。 */
    public static String levelBody(GuildRaidPlugin plugin, Guild g, boolean showBank) {
        var def = g.levelDef();
        StringBuilder b = new StringBuilder();
        b.append("§6★ §f§l等級權益 §7Lv.").append(g.level()).append("\n");
        b.append(benefitLine(plugin, def, null));
        if (g.isMaxLevel()) {
            b.append("\n§6★ §7已達最高等級，所有權益全開。");
        } else {
            var next = LevelConfig.current().def(g.level() + 1);
            b.append("\n§8◆ §7下一級 §fLv.").append(next.level())
                    .append(" §8（升級費 §6").append(plugin.money(next.upgradeCost())).append("§8");
            if (showBank) b.append(" §7銀行 §6").append(plugin.money(g.bank()));
            b.append("§8）\n");
            b.append(benefitLine(plugin, next, def));
        }
        return b.toString();
    }

    /** 一行權益摘要；prev 非 null 時只標出有提升的項目（§6▲）。 */
    private static String benefitLine(GuildRaidPlugin plugin, LevelConfig.LevelDef def, LevelConfig.LevelDef prev) {
        java.util.function.BiFunction<Boolean, String, String> mark =
                (up, text) -> (prev != null && up ? "§6▲" : "§7") + text;
        return "§c● " + mark.apply(prev != null && def.maxMembers() > prev.maxMembers(), "成員 §f" + def.maxMembers() + " §7人")
                + " §8| §6◆ " + mark.apply(prev != null && def.warehousePages() > prev.warehousePages(), "倉庫 §f" + def.warehousePages() + " §7頁")
                + " §8| §6$ " + mark.apply(prev != null && (def.bankUnlimited() != prev.bankUnlimited()
                        || (!def.bankUnlimited() && !prev.bankUnlimited() && def.bankLimit() > prev.bankLimit())),
                        "銀行上限 " + bankLimitText(plugin, def))
                + "\n§6★ " + mark.apply(prev != null && def.raidScoreBonus() > prev.raidScoreBonus(), "抄家分數 §f+" + def.raidScoreBonus())
                + " §8| §7◆ " + mark.apply(prev != null && def.xpBonusPercent() > prev.xpBonusPercent(), "經驗加成 §f+" + def.xpBonusPercent() + "%")
                + " §8| §7● " + mark.apply(prev != null && def.allyLimit() > prev.allyLimit(), "盟友 §f" + def.allyLimit())
                + " §8| §4▲ " + mark.apply(prev != null && def.warLimit() > prev.warLimit(), "公會戰 §f" + def.warLimit() + " §7場");
    }

    /** 全部等級一覽（/guild level）。 */
    public static String levelTableBody(GuildRaidPlugin plugin, Guild g) {
        StringBuilder b = new StringBuilder(SEP_GOLD + "\n§6★ §f§l公會等級一覽"
                + (g == null ? "" : " §7（你目前 §fLv." + g.level() + "§7）") + "\n");
        for (var def : LevelConfig.current().all()) {
            boolean mine = g != null && g.level() == def.level();
            b.append(mine ? "§6◆ " : "§8◆ ")
                    .append(mine ? "§f§lLv." : "§fLv.").append(def.level())
                    .append(" §8| §7升級費 §6").append(def.level() == 1 ? "免費" : plugin.money(def.upgradeCost()))
                    .append(" §8| §7成員 §f").append(def.maxMembers())
                    .append(" §8| §7倉庫 §f").append(def.warehousePages()).append(" §7頁")
                    .append(" §8| §7銀行 ").append(bankLimitText(plugin, def))
                    .append(mine ? " §6◀ 目前" : "").append("\n");
        }
        b.append("§7升級用金錢：會長/副會長輸入 §f/guild upgrade §7從公會銀行扣款升級。\n");
        b.append("§7擊殺經驗只累積抄家分數（每 10 經驗 +1 分）與統計。\n");
        return b.append(SEP).toString();
    }

    /** 升級廣播：顯示新等級與解鎖/提升的權益。 */
    public static String levelUpText(GuildRaidPlugin plugin, Guild g, int oldLevel) {
        var def = g.levelDef();
        var prev = LevelConfig.current().def(oldLevel);
        StringBuilder unlocks = new StringBuilder();
        if (def.maxMembers() > prev.maxMembers()) unlocks.append("§7成員上限 §f").append(def.maxMembers()).append(" §7人　");
        if (def.warehousePages() > prev.warehousePages()) unlocks.append("§7倉庫 §f").append(def.warehousePages()).append(" §7頁　");
        if (def.bankUnlimited() && !prev.bankUnlimited()) unlocks.append("§7銀行上限 §6無上限　");
        else if (!def.bankUnlimited() && !prev.bankUnlimited() && def.bankLimit() > prev.bankLimit())
            unlocks.append("§7銀行上限 §6").append(plugin.money(def.bankLimit())).append("　");
        if (def.xpBonusPercent() > prev.xpBonusPercent()) unlocks.append("§7經驗加成 §f+").append(def.xpBonusPercent()).append("%　");
        if (def.allyLimit() > prev.allyLimit()) unlocks.append("§7盟友上限 §f").append(def.allyLimit()).append("　");
        if (def.warLimit() > prev.warLimit()) unlocks.append("§7公會戰上限 §f").append(def.warLimit()).append(" §7場　");
        String tail = unlocks.isEmpty() ? "" : "\n§8◆ §7解鎖：" + unlocks.toString().strip();
        return "§6★ §7公會等級提升至 §f§lLv." + g.level() + "§7！" + tail;
    }
}
