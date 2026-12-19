package tw.tsukieru.guildraid;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.CustomForm;
import org.geysermc.cumulus.form.ModalForm;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.floodgate.api.FloodgateApi;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 基岩版公會面板：Floodgate/Cumulus 表單，與 Java Dialog 共用 Theme 文案與入口順序。 */
public final class BedrockForms {
    private final GuildRaidPlugin plugin;
    public BedrockForms(GuildRaidPlugin plugin) { this.plugin = plugin; }

    public boolean isBedrock(Player p) {
        try { return FloodgateApi.getInstance().isFloodgatePlayer(p.getUniqueId()); }
        catch (Throwable ignored) { return false; }
    }

    public void showMain(Player p) {
        if (!isBedrock(p)) return;
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        SimpleForm.Builder f = SimpleForm.builder()
                .title(g == null ? Theme.title("公會系統")
                        : Theme.title("§8[§c" + g.tag() + "§8] §f公會面板"))
                .content(g == null ? Theme.noGuildBody() : Theme.guildCard(plugin, g));
        String[] labels = g == null ? Theme.NO_GUILD_BUTTONS
                : Theme.mainButtons(plugin.settings(p).guildChat());
        for (String label : labels) f.button(label);
        f.closedOrInvalidResultHandler(r -> plugin.sounds().play(p, "click"));
        f.validResultHandler(r -> plugin.scheduler().entity(p, () -> {
            String[] actions = g == null ? Theme.NO_GUILD_ACTIONS : Theme.MAIN_ACTIONS;
            int i = r.clickedButtonId();
            if (i >= 0 && i < actions.length) handle(p, actions[i]);
        }));
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f.build());
        plugin.sounds().play(p, "open");
    }

    public void showScreen(Player p, String screen) {
        if (!isBedrock(p)) return;
        handle(p, screen);
    }

    private Guild self(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        if (g == null) { p.sendMessage(plugin.msg("§c你目前沒有公會。")); plugin.sounds().play(p, "error"); }
        return g;
    }

    private void handle(Player p, String action) {
        plugin.sounds().play(p, "click");
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        switch (action) {
            case "main" -> showMain(p);
            case "vault" -> { if (g != null) plugin.vaultGui().open(p, g, 0); }
            case "members" -> showMembers(p);
            case "settings" -> showSettings(p);
            case "wallet" -> showWallet(p);
            case "chat" -> {
                if (g == null) { p.sendMessage(plugin.msg("§c你目前沒有公會。")); return; }
                plugin.setGuildChat(p, !plugin.settings(p).guildChat());
                showMain(p);
            }
            case "info" -> showInfo(p, g);
            case "list" -> showList(p, 0);
            case "top" -> showTop(p);
            case "war" -> simple(p, "公會戰",
                    g == null ? "§7你目前沒有公會。" : Theme.warBody(plugin, g, plugin.guilds().warForGuild(g.id())));
            case "relations" -> simple(p, "外交關係",
                    g == null ? "§7你目前沒有公會。" : Theme.relationsBody(plugin, g));
            case "personal" -> showPersonal(p);
            case "disband" -> showDisband(p);
            case "create" -> showCreate(p);
            case "accept" -> p.performCommand("guild accept");
            default -> showMain(p);
        }
    }

    /** 簡單內容頁：標題＋內容＋返回按鈕。 */
    private void simple(Player p, String title, String content) {
        SimpleForm f = SimpleForm.builder()
                .title(Theme.title(title))
                .content(content)
                .button(Theme.BACK_BUTTON)
                .validResultHandler(r -> plugin.scheduler().entity(p, () -> showMain(p)))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }

    private void showMembers(Player p) {
        Guild g = self(p); if (g == null) return;
        var sorted = plugin.guilds().sortedMembers(g);
        SimpleForm.Builder f = SimpleForm.builder()
                .title(Theme.title("公會玩家"))
                .content(Theme.membersBody(plugin, g));
        List<UUID> ids = new ArrayList<>();
        for (var e : sorted) {
            Player on = Bukkit.getPlayer(e.getKey());
            String name = on != null ? on.getName() : plugin.offlineName(e.getKey());
            f.button(Theme.rankIcon(e.getValue()) + " " + (on != null ? "§f" : "§8") + name
                    + " §7" + Theme.rankName(e.getValue()) + (on != null ? " §8| §6在線" : " §8| 離線"));
            ids.add(e.getKey());
        }
        f.button(Theme.BACK_BUTTON);
        f.validResultHandler(r -> plugin.scheduler().entity(p, () -> {
            int i = r.clickedButtonId();
            if (i >= 0 && i < ids.size()) showMemberManage(p, ids.get(i));
            else showMain(p);
        }));
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f.build());
    }

    private void showMemberManage(Player p, UUID targetId) {
        Guild g = self(p); if (g == null) return;
        Guild.Rank rank = g.rank(targetId);
        if (rank == null) { showMembers(p); return; }
        Player on = Bukkit.getPlayer(targetId);
        String name = on != null ? on.getName() : plugin.offlineName(targetId);
        String content = Theme.SEP + "\n"
                + Theme.rankIcon(rank) + " §f§l" + name + "\n"
                + "§7職位 §f" + Theme.rankName(rank) + " §8| " + (on != null ? "§6在線" : "§8離線") + "\n"
                + Theme.SEP;
        List<String> labels = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        if (!targetId.equals(p.getUniqueId()) && rank != Guild.Rank.LEADER) {
            if (g.canManage(p.getUniqueId())) { labels.add("§4▲ §f踢出公會"); actions.add("kick"); }
            if (g.isLeader(p.getUniqueId())) {
                if (rank == Guild.Rank.MEMBER) { labels.add("§6★ §f升為副會長"); actions.add("promote"); }
                if (rank == Guild.Rank.OFFICER) { labels.add("§7◆ §f降為成員"); actions.add("demote"); }
                labels.add("§6★ §f轉讓會長"); actions.add("transfer");
            }
        }
        labels.add("§8◆ §f返回成員列表"); actions.add("back");
        SimpleForm.Builder f = SimpleForm.builder()
                .title(Theme.title("管理成員")).content(content);
        labels.forEach(f::button);
        f.validResultHandler(r -> plugin.scheduler().entity(p, () -> {
            int i = r.clickedButtonId();
            if (i < 0 || i >= actions.size()) return;
            switch (actions.get(i)) {
                case "kick" -> confirm(p, "踢出成員",
                        "§4▲ §7確定要把 §f" + name + " §7踢出公會嗎？",
                        () -> manage(p, g, targetId, "kick"), () -> showMemberManage(p, targetId));
                case "transfer" -> confirm(p, "轉讓會長",
                        "§6★ §7確定要把會長轉讓給 §f" + name + " §7嗎？你將變成一般成員。",
                        () -> manage(p, g, targetId, "transfer"), () -> showMemberManage(p, targetId));
                case "promote" -> manage(p, g, targetId, "promote");
                case "demote" -> manage(p, g, targetId, "demote");
                default -> showMembers(p);
            }
        }));
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f.build());
    }

    private void manage(Player p, Guild g, UUID target, String action) {
        String error = plugin.memberManage(p, g, target, action);
        if (error != null) {
            p.sendMessage(plugin.msg("§c" + error));
            plugin.sounds().play(p, "error");
        } else {
            p.sendMessage(plugin.msg("§6★ §7已對 §f" + plugin.offlineName(target) + " §7執行操作。"));
        }
        showMembers(p);
    }

    private void confirm(Player p, String title, String content, Runnable yes, Runnable no) {
        ModalForm f = ModalForm.builder()
                .title(Theme.title(title))
                .content(content)
                .button1("§4▲ §f確認")
                .button2("§8◆ §f取消")
                .validResultHandler(r -> plugin.scheduler().entity(p, () -> {
                    if (r.clickedFirst()) yes.run(); else no.run();
                }))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }

    private List<String> rankLabels() {
        List<String> out = new ArrayList<>();
        for (Guild.Rank r : Guild.Rank.values()) out.add(Theme.rankName(r) + "以上");
        return out;
    }

    private void showSettings(Player p) {
        Guild g = self(p); if (g == null) return;
        if (!g.canManage(p.getUniqueId())) {
            p.sendMessage(plugin.msg("§c只有會長或副會長可以修改公會設定。"));
            plugin.sounds().play(p, "error");
            return;
        }
        CustomForm f = CustomForm.builder()
                .title(Theme.title("公會設定"))
                .input("§7公會名稱", "名稱", g.name())
                .input("§7公會標籤", "TAG", g.tag())
                .toggle("§7友軍保護", g.friendlyFireProtection())
                .dropdown("§7銀行提領職位", rankLabels(), g.withdrawRank().ordinal())
                .dropdown("§7倉庫存取職位", rankLabels(), g.vaultRank().ordinal())
                .validResultHandler(r -> plugin.scheduler().entity(p, () -> {
                    String error = plugin.applyGuildSettings(p, g, r.asInput(0), r.asInput(1), r.asToggle(2),
                            Guild.Rank.values()[r.asDropdown(3)], Guild.Rank.values()[r.asDropdown(4)]);
                    if (error != null) {
                        p.sendMessage(plugin.msg("§c" + error));
                        plugin.sounds().play(p, "error");
                        showSettings(p);
                    } else {
                        p.sendMessage(plugin.msg("§6★ §7公會設定已儲存。"));
                        plugin.sounds().play(p, "success");
                        showMain(p);
                    }
                }))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }

    private void showWallet(Player p) {
        Guild g = self(p); if (g == null) return;
        SimpleForm f = SimpleForm.builder()
                .title(Theme.title("公會錢包"))
                .content(Theme.walletBody(plugin, g, p))
                .button("§6$ §f存入")
                .button("§c$ §f提領")
                .button(Theme.BACK_BUTTON)
                .validResultHandler(r -> plugin.scheduler().entity(p, () -> {
                    switch (r.clickedButtonId()) {
                        case 0 -> showWalletAmount(p, true);
                        case 1 -> showWalletAmount(p, false);
                        default -> showMain(p);
                    }
                }))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }

    private void showWalletAmount(Player p, boolean deposit) {
        Guild g = self(p); if (g == null) return;
        CustomForm f = CustomForm.builder()
                .title(Theme.title(deposit ? "存入公會錢包" : "提領公會錢包"))
                .input("§7金額（公會餘額 " + plugin.money(g.bank()) + "）", "輸入金額", "")
                .validResultHandler(r -> plugin.scheduler().entity(p, () -> {
                    double amount;
                    try {
                        amount = Double.parseDouble(r.asInput(0).trim());
                    } catch (Exception e) {
                        p.sendMessage(plugin.msg("§c金額格式錯誤，請輸入數字。"));
                        plugin.sounds().play(p, "error");
                        showWalletAmount(p, deposit);
                        return;
                    }
                    String error = deposit ? plugin.bankDeposit(p, g, amount)
                            : plugin.bankWithdraw(p, g, amount);
                    if (error != null) {
                        p.sendMessage(plugin.msg("§c" + error));
                        plugin.sounds().play(p, "error");
                    } else {
                        p.sendMessage(plugin.msg("§6★ §7" + (deposit ? "存入" : "提領") + " §6"
                                + plugin.money(amount) + " §7成功，錢包餘額 §6" + plugin.money(g.bank()) + "§7。"));
                    }
                    showWallet(p);
                }))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }

    private void showInfo(Player p, Guild g) {
        if (g == null) { p.sendMessage(plugin.msg("§c找不到公會。")); return; }
        String card = Theme.guildCard(plugin, g);
        int cut = card.lastIndexOf("\n" + Theme.SEP);
        String body = card.substring(0, cut) + "\n"
                + "§7◆ §7盟友 §f" + g.allies().size() + " §8| §7敵對 §f" + g.enemies().size()
                + " §8| §7戰爭中 §f" + g.wars().size() + "\n"
                + Theme.levelBody(plugin, g) + "\n" + Theme.SEP;
        simple(p, "公會資訊", body);
    }

    private static final int LIST_PER_PAGE = 8;

    private void showList(Player p, int page) {
        List<Guild> all = plugin.guilds().top();
        int pages = Math.max(1, (all.size() + LIST_PER_PAGE - 1) / LIST_PER_PAGE);
        int cur = Math.max(0, Math.min(page, pages - 1));
        SimpleForm.Builder f = SimpleForm.builder()
                .title(Theme.title("查看所有公會"))
                .content(Theme.listBody(plugin, cur, LIST_PER_PAGE));
        List<Guild> pageGuilds = new ArrayList<>();
        for (int i = cur * LIST_PER_PAGE; i < Math.min(all.size(), (cur + 1) * LIST_PER_PAGE); i++) {
            Guild g = all.get(i);
            pageGuilds.add(g);
            f.button("§8[§c" + g.tag() + "§8] §f" + g.name()
                    + " §8| §7Lv." + g.level() + " §8| §7成員 §f" + g.members().size());
        }
        boolean hasPrev = cur > 0, hasNext = cur < pages - 1;
        if (hasPrev) f.button("§6◆ §f上一頁");
        if (hasNext) f.button("§6◆ §f下一頁");
        f.button(Theme.BACK_BUTTON);
        f.validResultHandler(r -> plugin.scheduler().entity(p, () -> {
            int i = r.clickedButtonId();
            if (i >= 0 && i < pageGuilds.size()) { showInfo(p, pageGuilds.get(i)); return; }
            int nav = i - pageGuilds.size();
            if (hasPrev && nav == 0) { showList(p, cur - 1); return; }
            if (hasNext && nav == (hasPrev ? 1 : 0)) { showList(p, cur + 1); return; }
            showMain(p);
        }));
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f.build());
    }

    private void showTop(Player p) {
        List<Guild> top = plugin.guilds().top();
        SimpleForm.Builder f = SimpleForm.builder()
                .title(Theme.title("排行榜"))
                .content(Theme.topBody(plugin));
        int count = Math.min(10, top.size());
        for (int i = 0; i < count; i++) {
            Guild g = top.get(i);
            f.button("§6★ §f#" + (i + 1) + " §8[§c" + g.tag() + "§8] §f" + g.name()
                    + " §8| §6" + g.raidScore());
        }
        f.button(Theme.BACK_BUTTON);
        f.validResultHandler(r -> plugin.scheduler().entity(p, () -> {
            int i = r.clickedButtonId();
            if (i >= 0 && i < count) showInfo(p, top.get(i));
            else showMain(p);
        }));
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f.build());
    }

    private void showPersonal(Player p) {
        PlayerSettings ps = plugin.settings(p);
        CustomForm f = CustomForm.builder()
                .title(Theme.title("個人設定"))
                .toggle("§7公會聊天（只送公會成員）", ps.guildChat())
                .toggle("§7接受公會邀請", ps.acceptInvites())
                .toggle("§7公會訊息通知", ps.notifications())
                .validResultHandler(r -> plugin.scheduler().entity(p, () -> {
                    ps.setGuildChat(r.asToggle(0));
                    ps.setAcceptInvites(r.asToggle(1));
                    ps.setNotifications(r.asToggle(2));
                    plugin.saveAsync();
                    p.sendMessage(plugin.msg("§6★ §7個人設定已儲存。"));
                    plugin.sounds().play(p, "success");
                    showMain(p);
                }))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }

    private void showDisband(Player p) {
        Guild g = self(p); if (g == null) return;
        if (!g.isLeader(p.getUniqueId())) {
            p.sendMessage(plugin.msg("§c只有會長可以解散公會。"));
            plugin.sounds().play(p, "error");
            return;
        }
        confirm(p, "解散公會",
                "§4▲ §7解散 §8[§c" + g.tag() + "§8] §f" + g.name()
                        + "§7？公會、錢包餘額 §6" + plugin.money(g.bank())
                        + " §7與倉庫物品將永久刪除，無法復原。",
                () -> {
                    String label = "§8[§c" + g.tag() + "§8] §f" + g.name();
                    plugin.disbandGuild(g);
                    p.sendMessage(plugin.msg("§6★ §7已解散公會 " + label + "§7。"));
                    plugin.sounds().play(p, "leave");
                },
                () -> showMain(p));
    }

    private void showCreate(Player p) {
        CustomForm f = CustomForm.builder()
                .title(Theme.title("建立公會"))
                .input("§7公會名稱（可中文）", "名稱", "")
                .input("§7公會標籤 TAG", "TAG", "")
                .validResultHandler(r -> plugin.scheduler().entity(p, () -> {
                    String name = r.asInput(0).trim();
                    String tag = r.asInput(1).trim();
                    if (name.isBlank() || tag.isBlank() || name.contains(" ") || tag.contains(" ")) {
                        p.sendMessage(plugin.msg("§c請輸入公會名稱與標籤（不可含空格）。"));
                        plugin.sounds().play(p, "error");
                        return;
                    }
                    p.performCommand("guild create " + name + " " + tag);
                }))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }
}
