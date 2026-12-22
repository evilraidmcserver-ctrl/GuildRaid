package tw.tsukieru.guildraid;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.connection.PlayerGameConnection;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Java 版公會面板：原生 Paper Dialog，與基岩表單共用 Theme 文案與入口順序。 */
public final class DialogUI implements Listener {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final GuildRaidPlugin plugin;
    /** 每玩家 Dialog 點擊冷卻（防偽造 custom click 連發）。 */
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> lastClick =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long CLICK_COOLDOWN_MS = 250L;
    /**
     * 一次性確認 token：custom click 可被客戶端偽造，破壞性/金錢動作
     * （解散、轉讓、踢出、升/降職、升級、錢包存提、設定儲存）按鈕一律帶
     * 伺服器發行的一次性 token，綁定玩家+公會+動作+目標+到期（120 秒），
     * 用過即銷毀；偽造或重放舊 click 無 token 一律拒絕，不能跳過確認畫面。
     */
    private record ConfirmToken(UUID playerId, UUID guildId, String action, UUID targetId, long expiresAt) {}
    private final java.util.concurrent.ConcurrentHashMap<String, ConfirmToken> confirmTokens =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.security.SecureRandom tokenRandom = new java.security.SecureRandom();
    private static final long CONFIRM_TOKEN_TTL_MS = 120_000L;
    public DialogUI(GuildRaidPlugin plugin) { this.plugin = plugin; }

    private String issueToken(Player p, UUID guildId, String action, UUID targetId) {
        long now = System.currentTimeMillis();
        if (confirmTokens.size() > 1024)
            confirmTokens.entrySet().removeIf(e -> e.getValue().expiresAt() < now);
        byte[] raw = new byte[16];
        tokenRandom.nextBytes(raw);
        String token = java.util.HexFormat.of().formatHex(raw);
        confirmTokens.put(token, new ConfirmToken(p.getUniqueId(), guildId, action, targetId,
                now + CONFIRM_TOKEN_TTL_MS));
        return token;
    }

    /** 驗證並銷毀 token（一次性，驗證失敗也銷毀防猜測重試）。 */
    private boolean consumeToken(Player p, Guild g, String action, UUID targetId, String token) {
        if (token == null || g == null) return false;
        ConfirmToken issued = confirmTokens.remove(token);
        return issued != null
                && issued.expiresAt() >= System.currentTimeMillis()
                && issued.playerId().equals(p.getUniqueId())
                && g.id().equals(issued.guildId())
                && issued.action().equals(action)
                && java.util.Objects.equals(issued.targetId(), targetId);
    }

    private boolean requireToken(Player p, Guild g, String action, UUID targetId, String token) {
        if (consumeToken(p, g, action, targetId, token)) return true;
        p.closeDialog();
        p.sendMessage(plugin.msg("§c確認已過期或無效，請重新開啟面板操作。"));
        plugin.sounds().play(p, "error");
        return false;
    }

    /** 帶一次性 token 的按鈕（action id 格式 base.token，token 為 hex，符合 Key 字元集）。 */
    private ActionButton tokenButton(Player p, String label, String baseAction, UUID guildId, UUID targetId) {
        return button(label, baseAction + "." + issueToken(p, guildId, baseAction, targetId));
    }

    public void showMain(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        if (g == null) {
            open(p, Theme.title("公會系統"), Theme.noGuildBody(), null,
                    buttons(Theme.NO_GUILD_BUTTONS, Theme.NO_GUILD_ACTIONS));
        } else {
            open(p, Theme.title("§8[§c" + g.displayTag() + "§8] §f公會面板"), Theme.guildCard(plugin, g, true), null,
                    buttons(Theme.mainButtons(plugin.settings(p).guildChat(), g.hasHome()), Theme.MAIN_ACTIONS));
        }
        plugin.sounds().play(p, "open");
    }

    public void showScreen(Player p, String screen) {
        switch (screen) {
            case "main" -> showMain(p);
            case "members" -> showMembers(p);
            case "settings" -> showSettings(p);
            case "wallet" -> showWallet(p);
            case "upgrade" -> showUpgrade(p, plugin.guilds().byPlayer(p.getUniqueId()));
            case "info" -> showInfo(p, plugin.guilds().byPlayer(p.getUniqueId()));
            case "list" -> showList(p, 0);
            case "top" -> showTop(p);
            case "war" -> showWar(p);
            case "relations" -> showRelations(p);
            case "personal" -> showPersonal(p);
            case "disband" -> showDisband(p);
            case "create" -> showCreate(p);
            default -> showMain(p);
        }
    }

    private Guild self(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        if (g == null) { p.sendMessage(plugin.msg("§c你目前沒有公會。")); plugin.sounds().play(p, "error"); }
        return g;
    }

    private void showMembers(Player p) {
        Guild g = self(p); if (g == null) return;
        List<ActionButton> btns = new ArrayList<>();
        for (var e : plugin.guilds().sortedMembers(g)) {
            Player on = Bukkit.getPlayer(e.getKey());
            String name = on != null ? on.getName() : plugin.offlineName(e.getKey());
            String label = Theme.rankIcon(e.getValue()) + " " + (on != null ? "§f" : "§8") + name
                    + " §7" + Theme.rankName(e.getValue()) + (on != null ? " §8| §6在線" : " §8| 離線");
            btns.add(button(label, "member_" + e.getKey()));
        }
        btns.add(button(Theme.BACK_BUTTON, "main"));
        open(p, Theme.title("公會玩家"), Theme.membersBody(plugin, g), null, btns);
    }

    private void showMemberManage(Player p, UUID targetId) {
        Guild g = self(p); if (g == null) return;
        Guild.Rank rank = g.rank(targetId);
        if (rank == null) { showMembers(p); return; }
        Player on = Bukkit.getPlayer(targetId);
        String name = on != null ? on.getName() : plugin.offlineName(targetId);
        String body = Theme.SEP + "\n"
                + Theme.rankIcon(rank) + " §f§l" + name + "\n"
                + "§7職位 §f" + Theme.rankName(rank) + " §8| " + (on != null ? "§6在線" : "§8離線") + "\n"
                + Theme.SEP;
        List<ActionButton> btns = new ArrayList<>();
        boolean selfTarget = targetId.equals(p.getUniqueId());
        if (!selfTarget && rank != Guild.Rank.LEADER) {
            Guild.Rank actorRank = g.rank(p.getUniqueId());
            if (g.canManage(p.getUniqueId()) && actorRank != null && actorRank.ordinal() < rank.ordinal())
                btns.add(button("§4▲ §f踢出公會", "kick_" + targetId));
            if (g.isLeader(p.getUniqueId())) {
                if (rank == Guild.Rank.MEMBER) btns.add(tokenButton(p, "§6★ §f升為副會長", "promote_" + targetId, g.id(), targetId));
                if (rank == Guild.Rank.OFFICER) btns.add(tokenButton(p, "§7◆ §f降為成員", "demote_" + targetId, g.id(), targetId));
                btns.add(button("§6★ §f轉讓會長", "transfer_" + targetId));
            }
        }
        btns.add(button("§8◆ §f返回成員列表", "members"));
        open(p, Theme.title("管理成員"), body, null, btns);
    }

    private void showConfirm(Player p, String title, String body, String confirmAction, String backAction,
                             UUID guildId, UUID targetId) {
        open(p, Theme.title(title), body, null, List.of(
                tokenButton(p, "§4▲ §f確認", confirmAction, guildId, targetId),
                button("§8◆ §f取消", backAction)));
    }

    private void showSettings(Player p) {
        Guild g = self(p); if (g == null) return;
        if (!g.canManage(p.getUniqueId())) {
            p.sendMessage(plugin.msg("§c只有會長或副會長可以修改公會設定。"));
            plugin.sounds().play(p, "error");
            return;
        }
        List<DialogInput> inputs = List.of(
                DialogInput.text("name", text("§7公會名稱（可加 & 色碼）")).initial(g.name()).maxLength(32).width(200).build(),
                DialogInput.text("tag", text("§7公會前綴（可加 & 色碼）")).initial(g.tag()).maxLength(21).width(200).build(),
                DialogInput.bool("friendly", text("§7友軍保護")).initial(g.friendlyFireProtection())
                        .onTrue("§6開").onFalse("§7關").build(),
                DialogInput.singleOption("withdraw", text("§7銀行提領職位"), rankOptions(g.withdrawRank())).width(200).build(),
                DialogInput.singleOption("vault", text("§7倉庫存取職位"), rankOptions(g.vaultRank())).width(200).build());
        String upgradeLabel = g.isMaxLevel() ? "§6★ §7已滿級"
                : "§6★ §f升級公會（Lv." + (g.level() + 1) + " 需 " + plugin.money(g.nextUpgradeCost()) + "）";
        open(p, Theme.title("公會設定"), Theme.settingsBody(plugin, g), inputs, List.of(
                tokenButton(p, "§6★ §f儲存設定", "settings_save", g.id(), null),
                button(upgradeLabel, "upgrade"),
                button(Theme.BACK_BUTTON, "main")));
    }

    private List<SingleOptionDialogInput.OptionEntry> rankOptions(Guild.Rank selected) {
        List<SingleOptionDialogInput.OptionEntry> out = new ArrayList<>();
        for (Guild.Rank r : Guild.Rank.values()) {
            out.add(SingleOptionDialogInput.OptionEntry.create(r.name(),
                    text("§f" + Theme.rankName(r) + " §7以上"), r == selected));
        }
        return out;
    }

    private void showUpgrade(Player p, Guild g) {
        if (g == null) { p.sendMessage(plugin.msg("§c你目前沒有公會。")); return; }
        if (!g.canManage(p.getUniqueId())) {
            p.sendMessage(plugin.msg("§c只有會長或副會長可以升級公會。"));
            plugin.sounds().play(p, "error");
            return;
        }
        if (g.isMaxLevel()) {
            p.sendMessage(plugin.msg("§c公會已達最高等級 Lv." + g.level() + "。"));
            return;
        }
        String body = Theme.SEP + "\n"
                + "§6★ §f§l升級公會 §7Lv." + g.level() + " §8→ §fLv." + (g.level() + 1) + "\n"
                + "§7升級費 §6" + plugin.money(g.nextUpgradeCost())
                + " §7（從公會銀行扣，目前 §6" + plugin.money(g.bank()) + "§7）\n"
                + Theme.SEP;
        showConfirm(p, "升級公會", body, "upgrade_confirm", "settings", g.id(), null);
    }

    private void showWallet(Player p) {
        Guild g = self(p); if (g == null) return;
        open(p, Theme.title("公會錢包"), Theme.walletBody(plugin, g, p), null, List.of(
                button("§6$ §f存入", "wallet_deposit"),
                button("§c$ §f提領", "wallet_withdraw"),
                button(Theme.BACK_BUTTON, "main")));
    }

    private void showWalletAmount(Player p, boolean deposit) {
        Guild g = self(p); if (g == null) return;
        List<DialogInput> inputs = List.of(
                DialogInput.text("amount", text("§7金額")).initial("").maxLength(16).width(200).build());
        open(p, Theme.title(deposit ? "存入公會錢包" : "提領公會錢包"),
                Theme.walletBody(plugin, g, p), inputs, List.of(
                        tokenButton(p, deposit ? "§6$ §f確認存入" : "§c$ §f確認提領",
                                deposit ? "wallet_deposit_confirm" : "wallet_withdraw_confirm", g.id(), null),
                        button("§8◆ §f返回錢包", "wallet")));
    }

    private void showInfo(Player p, Guild g) {
        if (g == null || plugin.guilds().get(g.id()) != g) { p.sendMessage(plugin.msg("§c找不到公會。")); return; }
        boolean member = g.isMember(p.getUniqueId());
        String card = Theme.guildCard(plugin, g, member); // 非成員不顯示銀行餘額
        int cut = card.lastIndexOf("\n" + Theme.SEP);
        String body = card.substring(0, cut) + "\n"
                + "§7◆ §7盟友 §f" + g.allies().size() + " §8| §7敵對 §f" + g.enemies().size()
                + " §8| §7戰爭中 §f" + g.wars().size() + "\n"
                + Theme.levelBody(plugin, g, member) + "\n" + Theme.SEP;
        open(p, Theme.title("公會資訊"), body, null,
                List.of(button(Theme.BACK_BUTTON, "main")));
    }

    private static final int LIST_PER_PAGE = 8;

    private void showList(Player p, int page) {
        List<Guild> all = plugin.guilds().top();
        int pages = Math.max(1, (all.size() + LIST_PER_PAGE - 1) / LIST_PER_PAGE);
        int cur = Math.max(0, Math.min(page, pages - 1));
        List<ActionButton> btns = new ArrayList<>();
        for (int i = cur * LIST_PER_PAGE; i < Math.min(all.size(), (cur + 1) * LIST_PER_PAGE); i++) {
            Guild g = all.get(i);
            btns.add(button("§8[§c" + g.displayTag() + "§8] §f" + g.displayName()
                    + " §8| §7Lv." + g.level() + " §8| §7成員 §f" + g.members().size(), "guildinfo_" + g.id()));
        }
        if (cur > 0) btns.add(button("§6◆ §f上一頁", "listpage_" + (cur - 1)));
        if (cur < pages - 1) btns.add(button("§6◆ §f下一頁", "listpage_" + (cur + 1)));
        btns.add(button(Theme.BACK_BUTTON, "main"));
        open(p, Theme.title("查看所有公會"), Theme.listBody(plugin, cur, LIST_PER_PAGE), null, btns);
    }

    private void showTop(Player p) {
        List<Guild> top = plugin.guilds().top();
        List<ActionButton> btns = new ArrayList<>();
        for (int i = 0; i < Math.min(10, top.size()); i++) {
            Guild g = top.get(i);
            btns.add(button("§6★ §f#" + (i + 1) + " §8[§c" + g.displayTag() + "§8] §f" + g.displayName()
                    + " §8| §6" + g.raidScore(), "guildinfo_" + g.id()));
        }
        btns.add(button(Theme.BACK_BUTTON, "main"));
        open(p, Theme.title("排行榜"), Theme.topBody(plugin), null, btns);
    }

    private void showWar(Player p) {
        Guild g = self(p); if (g == null) return;
        open(p, Theme.title("公會戰"), Theme.warBody(plugin, g, plugin.guilds().warForGuild(g.id())),
                null, List.of(button(Theme.BACK_BUTTON, "main")));
    }

    private void showRelations(Player p) {
        Guild g = self(p); if (g == null) return;
        open(p, Theme.title("外交關係"), Theme.relationsBody(plugin, g),
                null, List.of(button(Theme.BACK_BUTTON, "main")));
    }

    private void showPersonal(Player p) {
        PlayerSettings ps = plugin.settings(p);
        List<DialogInput> inputs = List.of(
                DialogInput.bool("chat", text("§7公會聊天（只送公會成員）")).initial(ps.guildChat())
                        .onTrue("§6開").onFalse("§7關").build(),
                DialogInput.bool("invites", text("§7接受公會邀請")).initial(ps.acceptInvites())
                        .onTrue("§6開").onFalse("§7關").build(),
                DialogInput.bool("notify", text("§7公會訊息通知")).initial(ps.notifications())
                        .onTrue("§6開").onFalse("§7關").build());
        open(p, Theme.title("個人設定"), Theme.personalBody(ps), inputs, List.of(
                button("§6★ §f儲存設定", "personal_save"),
                button(Theme.BACK_BUTTON, "main")));
    }

    private void showDisband(Player p) {
        Guild g = self(p); if (g == null) return;
        if (!g.isLeader(p.getUniqueId())) {
            p.sendMessage(plugin.msg("§c只有會長可以解散公會。"));
            plugin.sounds().play(p, "error");
            return;
        }
        String body = Theme.SEP + "\n"
                + "§4▲ §f§l解散公會 §8[§c" + g.displayTag() + "§8] §f" + g.displayName() + "\n"
                + "§7公會、錢包餘額 §6" + plugin.money(g.bank()) + " §7與倉庫物品將永久刪除，無法復原。\n"
                + Theme.SEP;
        showConfirm(p, "解散公會", body, "disband_confirm", "main", g.id(), null);
    }

    private void showCreate(Player p) {
        List<DialogInput> inputs = List.of(
                DialogInput.text("name", text("§7公會名稱（可中文、可加 & 色碼）")).initial("").maxLength(32).width(200).build(),
                DialogInput.text("tag", text("§7公會前綴（可加 & 色碼）")).initial("").maxLength(21).width(200).build());
        open(p, Theme.title("建立公會"), Theme.noGuildBody(), inputs, List.of(
                button("§6★ §f建立公會", "create_confirm"),
                button(Theme.BACK_BUTTON, "main")));
    }

    private void open(Player p, String title, String body, List<DialogInput> inputs, List<ActionButton> actions) {
        Dialog d = Dialog.create(factory -> {
            var base = DialogBase.builder(text(title))
                    .canCloseWithEscape(true)
                    .body(List.of(DialogBody.plainMessage(text(body), 340)));
            if (inputs != null && !inputs.isEmpty()) base.inputs(inputs);
            factory.empty().base(base.build())
                    .type(DialogType.multiAction(actions, null, 2));
        });
        p.showDialog(d);
    }

    private List<ActionButton> buttons(String[] labels, String[] actions) {
        List<ActionButton> out = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) out.add(button(labels[i], actions[i]));
        return out;
    }

    private ActionButton button(String label, String id) {
        var builder = ActionButton.builder(text(label))
                .width(160)
                .action(DialogAction.customClick(Key.key("guildraid", id), null));
        String tip = Theme.tooltip(id);
        if (tip != null) builder.tooltip(text(tip));
        return builder.build();
    }

    private Component text(String legacy) { return LEGACY.deserialize(legacy); }

    @EventHandler
    public void onClick(PlayerCustomClickEvent e) {
        if (!e.getIdentifier().namespace().equals("guildraid")) return;
        if (!(e.getCommonConnection() instanceof PlayerGameConnection c)) return;
        Player p = c.getPlayer();
        // Dialog 偽造防護：custom click 可被客戶端偽造，先查權限 + 每玩家冷卻，
        // 各操作內再複查公會/職位（handle 以 byPlayer 重新查詢，不用舊物件）。
        if (!p.hasPermission("guildraid.use")) return;
        long now = System.currentTimeMillis();
        Long last = lastClick.put(p.getUniqueId(), now);
        if (last != null && now - last < CLICK_COOLDOWN_MS) return;
        if (lastClick.size() > 4096)
            lastClick.entrySet().removeIf(en -> now - en.getValue() > 60_000L);
        String action = e.getIdentifier().value();
        DialogResponseView view = e.getDialogResponseView();
        plugin.scheduler().entity(p, () -> handle(p, action, view));
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        lastClick.remove(e.getPlayer().getUniqueId());
        confirmTokens.entrySet().removeIf(en -> en.getValue().playerId().equals(e.getPlayer().getUniqueId()));
    }

    private void handle(Player p, String rawAction, DialogResponseView view) {
        if (!p.hasPermission("guildraid.use")) return; // 執行當下再查權限
        plugin.sounds().play(p, "click");
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        // 拆一次性 token（base.token）；無 token 的破壞性動作會在各分支被 requireToken 拒絕
        String a = rawAction, token = null;
        int dot = rawAction.lastIndexOf('.');
        if (dot > 0) { a = rawAction.substring(0, dot); token = rawAction.substring(dot + 1); }
        if (a.startsWith("listpage_")) { showList(p, parseInt(a.substring(9))); return; }
        if (a.startsWith("member_")) { showMemberManage(p, uuid(a.substring(7))); return; }
        if (a.startsWith("guildinfo_")) { showInfo(p, plugin.guilds().get(uuid(a.substring(10)))); return; }
        if (a.startsWith("kick_")) {
            UUID target = uuid(a.substring(5));
            showConfirm(p, "踢出成員", Theme.SEP + "\n§4▲ §7確定要把 §f" + plugin.offlineName(target)
                    + " §7踢出公會嗎？\n" + Theme.SEP, "kickconfirm_" + target, "member_" + target,
                    g == null ? null : g.id(), target);
            return;
        }
        if (a.startsWith("kickconfirm_")) {
            UUID target = uuid(a.substring(12));
            if (requireToken(p, g, a, target, token)) manage(p, g, target, "kick");
            return;
        }
        if (a.startsWith("promote_")) {
            UUID target = uuid(a.substring(8));
            if (requireToken(p, g, a, target, token)) manage(p, g, target, "promote");
            return;
        }
        if (a.startsWith("demote_")) {
            UUID target = uuid(a.substring(7));
            if (requireToken(p, g, a, target, token)) manage(p, g, target, "demote");
            return;
        }
        if (a.startsWith("transfer_")) {
            UUID target = uuid(a.substring(9));
            showConfirm(p, "轉讓會長", Theme.SEP + "\n§6★ §7確定要把會長轉讓給 §f" + plugin.offlineName(target)
                    + " §7嗎？你將變成一般成員。\n" + Theme.SEP, "transferconfirm_" + target, "member_" + target,
                    g == null ? null : g.id(), target);
            return;
        }
        if (a.startsWith("transferconfirm_")) {
            UUID target = uuid(a.substring(16));
            if (requireToken(p, g, a, target, token)) manage(p, g, target, "transfer");
            return;
        }
        switch (a) {
            case "main" -> showMain(p);
            case "vault" -> { p.closeDialog(); if (g != null) plugin.vaultGui().open(p, g, 0); }
            case "home" -> { p.closeDialog(); if (g != null) plugin.teleportHome(p, g); }
            case "members" -> showMembers(p);
            case "settings" -> showSettings(p);
            case "upgrade" -> showUpgrade(p, g);
            case "upgrade_confirm" -> {
                if (!requireToken(p, g, a, null, token)) return;
                p.closeDialog();
                if (g == null) { p.sendMessage(plugin.msg("§c你目前沒有公會。")); return; }
                String error = plugin.upgradeGuild(p, g); // 內部複查職位/餘額，原子扣款
                if (error != null) {
                    p.sendMessage(plugin.msg("§c" + error));
                    plugin.sounds().play(p, "error");
                } else {
                    p.sendMessage(plugin.msg("§6★ §7公會已升至 §fLv." + g.level() + "§7。"));
                }
                showWallet(p);
            }
            case "settings_save" -> { if (requireToken(p, g, a, null, token)) saveSettings(p, g, view); }
            case "wallet" -> showWallet(p);
            case "wallet_deposit" -> showWalletAmount(p, true);
            case "wallet_withdraw" -> showWalletAmount(p, false);
            case "wallet_deposit_confirm" -> { if (requireToken(p, g, a, null, token)) walletAmount(p, g, view, true); }
            case "wallet_withdraw_confirm" -> { if (requireToken(p, g, a, null, token)) walletAmount(p, g, view, false); }
            case "chat" -> {
                if (g == null) { p.sendMessage(plugin.msg("§c你目前沒有公會。")); return; }
                plugin.setGuildChat(p, !plugin.settings(p).guildChat());
                showMain(p);
            }
            case "info" -> showInfo(p, g);
            case "list" -> showList(p, 0);
            case "top" -> showTop(p);
            case "war" -> showWar(p);
            case "relations" -> showRelations(p);
            case "personal" -> showPersonal(p);
            case "personal_save" -> savePersonal(p, view);
            case "disband" -> showDisband(p);
            case "disband_confirm" -> {
                if (!requireToken(p, g, a, null, token)) return;
                p.closeDialog();
                if (g != null && g.isLeader(p.getUniqueId())) {
                    String label = "§8[§c" + g.displayTag() + "§8] §f" + g.displayName();
                    plugin.disbandGuild(g);
                    p.sendMessage(plugin.msg("§6★ §7已解散公會 " + label + "§7。"));
                    plugin.sounds().play(p, "leave");
                }
            }
            case "create" -> showCreate(p);
            case "create_confirm" -> {
                String name = view == null ? null : view.getText("name");
                String tag = view == null ? null : view.getText("tag");
                p.closeDialog();
                if (name == null || tag == null || name.isBlank() || tag.isBlank()
                        || name.contains(" ") || tag.contains(" ")) {
                    p.sendMessage(plugin.msg("§c請輸入公會名稱與前綴（不可含空格）。"));
                    plugin.sounds().play(p, "error");
                    return;
                }
                p.performCommand("guild create " + name.trim() + " " + tag.trim());
            }
            case "accept" -> { p.closeDialog(); p.performCommand("guild accept"); }
            default -> showMain(p);
        }
    }

    private int parseInt(String s) {
        try { return Integer.parseInt(s); } catch (Exception e) { return 0; }
    }

    private UUID uuid(String s) {
        try { return UUID.fromString(s); } catch (Exception e) { return new UUID(0, 0); }
    }

    private void manage(Player p, Guild g, UUID target, String action) {
        if (g == null) return;
        String error = plugin.memberManage(p, g, target, action);
        if (error != null) {
            p.sendMessage(plugin.msg("§c" + error));
            plugin.sounds().play(p, "error");
        } else {
            p.sendMessage(plugin.msg("§6★ §7已對 §f" + plugin.offlineName(target) + " §7執行操作。"));
        }
        showMembers(p);
    }

    private void saveSettings(Player p, Guild g, DialogResponseView view) {
        if (g == null || view == null) return;
        Guild.Rank withdraw = rank(view.getText("withdraw"), g.withdrawRank());
        Guild.Rank vault = rank(view.getText("vault"), g.vaultRank());
        Boolean friendly = view.getBoolean("friendly");
        String error = plugin.applyGuildSettings(p, g, view.getText("name"), view.getText("tag"),
                friendly == null ? g.friendlyFireProtection() : friendly, withdraw, vault);
        if (error != null) {
            p.sendMessage(plugin.msg("§c" + error));
            plugin.sounds().play(p, "error");
            showSettings(p);
        } else {
            p.sendMessage(plugin.msg("§6★ §7公會設定已儲存。"));
            plugin.sounds().play(p, "success");
            showMain(p);
        }
    }

    private Guild.Rank rank(String name, Guild.Rank fallback) {
        try { return name == null ? fallback : Guild.Rank.valueOf(name); }
        catch (Exception e) { return fallback; }
    }

    private void walletAmount(Player p, Guild g, DialogResponseView view, boolean deposit) {
        if (g == null || view == null) return;
        double amount;
        try {
            amount = Guild.quantize(Double.parseDouble(String.valueOf(view.getText("amount")).trim()));
        } catch (Exception e) {
            p.sendMessage(plugin.msg("§c金額格式錯誤，請輸入數字。"));
            plugin.sounds().play(p, "error");
            showWalletAmount(p, deposit);
            return;
        }
        String error = deposit ? plugin.bankDeposit(p, g, amount) : plugin.bankWithdraw(p, g, amount);
        if (error != null) {
            p.sendMessage(plugin.msg("§c" + error));
            plugin.sounds().play(p, "error");
        } else {
            p.sendMessage(plugin.msg("§6★ §7" + (deposit ? "存入" : "提領") + " §6" + plugin.money(amount)
                    + " §7成功，錢包餘額 §6" + plugin.money(g.bank()) + "§7。"));
        }
        showWallet(p);
    }

    private void savePersonal(Player p, DialogResponseView view) {
        if (view == null) return;
        PlayerSettings ps = plugin.settings(p);
        Boolean chat = view.getBoolean("chat");
        Boolean invites = view.getBoolean("invites");
        Boolean notify = view.getBoolean("notify");
        if (chat != null) ps.setGuildChat(chat);
        if (invites != null) ps.setAcceptInvites(invites);
        if (notify != null) ps.setNotifications(notify);
        plugin.saveAsync();
        p.sendMessage(plugin.msg("§6★ §7個人設定已儲存。"));
        plugin.sounds().play(p, "success");
        showMain(p);
    }
}
