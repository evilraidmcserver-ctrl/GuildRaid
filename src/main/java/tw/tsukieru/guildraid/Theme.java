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

    // 主選單入口（Java Dialog 與基岩表單共用，順序與 action 對應，見 mainButtons/mainActions）
    public static final String[] MAIN_ACTIONS = {
            "vault", "members", "settings", "wallet", "chat", "info",
            "list", "top", "war", "relations", "personal", "disband"
    };
    public static String[] mainButtons(boolean guildChatOn) {
        return new String[]{
                "§6◆ §f公會倉庫", "§c● §f公會玩家", "§7◆ §f公會設定",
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

    /** 公會資訊卡（主面板 / 總覽 / info 共用）。 */
    public static String guildCard(GuildRaidPlugin plugin, Guild g) {
        return SEP + "\n"
                + "§6◆ §f§l" + g.name() + " §8[§c" + g.tag() + "§8]\n"
                + "§6★ §7等級 §fLv." + g.level() + " §8| §7經驗 §f" + g.xp()
                + " §8（距升級 " + g.xpToNextLevel() + "）\n"
                + "§c● §7成員 §f" + g.members().size() + "§8/§f" + plugin.maxMembers(g)
                + " §8| §7抄家分數 §6" + g.raidScore() + "\n"
                + "§7◆ §7戰績 §f" + g.kills() + " §7殺 §8/ §f" + g.deaths() + " §7死"
                + " §8| §7K/D §f" + String.format("%.2f", g.kd()) + "\n"
                + "§4▲ §7公會戰 §f" + g.warWins() + " §7勝 §8/ §f" + g.warLosses() + " §7敗"
                + " §8| §7勝率 §f" + Math.round(g.warWinRate() * 100) + "%\n"
                + "§6$ §7銀行 §6" + plugin.money(g.bank()) + "\n"
                + SEP;
    }

    /** 外交關係內容（盟友 / 敵對 / 戰爭中）。 */
    public static String relationsBody(GuildRaidPlugin plugin, Guild g) {
        return SEP + "\n"
                + "§6◆ §f§l外交關係 §8[§c" + g.tag() + "§8]\n"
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
                    + "§7會長可輸入 §f/guild war <TAG> §7向其他公會宣戰。\n"
                    + SEP;
        }
        Guild other = plugin.guilds().get(war.opponent(g.id()));
        long remaining = Math.max(0L, war.endsAt() - System.currentTimeMillis());
        return SEP + "\n"
                + "§4▲ §f§l公會戰 §8[§c" + g.tag() + "§8] §7對 §8[§c"
                + (other == null ? "?" : other.tag()) + "§8]\n"
                + "§c● §7比分 §f" + war.scoreOf(g.id()) + " §8- §f" + war.enemyScoreOf(g.id())
                + " §8| §7目標 §f" + plugin.getConfig().getInt("settings.war-win-points", 50) + " §7分\n"
                + "§7◆ §7剩餘時間 §f" + formatDuration(remaining) + "\n"
                + SEP;
    }

    public static String tagList(GuildRaidPlugin plugin, Collection<java.util.UUID> ids) {
        String joined = ids.stream()
                .map(plugin.guilds()::get)
                .filter(x -> x != null)
                .map(x -> "§8[§c" + x.tag() + "§8]§f")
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
        return SEP + "\n"
                + "§6$ §f§l公會錢包 §8[§c" + g.tag() + "§8]\n"
                + "§7公會餘額 §6" + plugin.money(g.bank()) + "\n"
                + "§7你的餘額 §6" + plugin.money(plugin.economy() == null ? 0 : plugin.economy().balance(p)) + "\n"
                + "§7提領權限 §f" + rankName(g.withdrawRank()) + " §7以上"
                + (g.canWithdraw(p.getUniqueId()) ? " §8（你可提領）" : " §8（你不可提領）") + "\n"
                + SEP;
    }

    /** 公會設定內容（目前值）。 */
    public static String settingsBody(Guild g) {
        return SEP + "\n"
                + "§7◆ §f§l公會設定 §8[§c" + g.tag() + "§8]\n"
                + "§7名稱 §f" + g.name() + " §8| §7標籤 §f" + g.tag() + "\n"
                + "§7友軍保護 " + onOff(g.friendlyFireProtection()) + "\n"
                + "§7銀行提領職位 §f" + rankName(g.withdrawRank()) + " §7以上\n"
                + "§7倉庫存取職位 §f" + rankName(g.vaultRank()) + " §7以上\n"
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
            b.append(medal).append(" §f#").append(i + 1).append(" §8[§c").append(g.tag()).append("§8] §f")
                    .append(g.name()).append(" §8| §7抄家分數 §6").append(g.raidScore())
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
            b.append("§8[§c").append(g.tag()).append("§8] §f").append(g.name())
                    .append(" §8| §7Lv.").append(g.level())
                    .append(" §8| §7成員 §f").append(g.members().size())
                    .append(" §8| §7抄家分數 §6").append(g.raidScore()).append("\n");
        }
        b.append("§7點選下方公會查看資訊。\n");
        return b.append(SEP).toString();
    }

    /** 所有公會列表內容。 */
    public static String listBody(GuildRaidPlugin plugin) {
        java.util.List<Guild> all = plugin.guilds().top();
        StringBuilder b = new StringBuilder(SEP + "\n§7● §f§l所有公會 §7（共 §f" + all.size() + " §7個）\n");
        if (all.isEmpty()) b.append("§7目前尚無公會。\n");
        for (Guild g : all) {
            b.append("§8[§c").append(g.tag()).append("§8] §f").append(g.name())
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
        StringBuilder b = new StringBuilder(SEP + "\n§c● §f§l公會玩家 §8[§c" + g.tag() + "§8] §7"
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
}
