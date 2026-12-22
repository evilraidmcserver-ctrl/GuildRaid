package tw.tsukieru.guildraid;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class GuildCommand implements TabExecutor {
    private final GuildRaidPlugin plugin;
    private final String[] subs = {"menu","create","invite","accept","leave","disband","kick","promote","demote","transfer","info","level","upgrade","members","players","list","top","bank","wallet","vault","home","sethome","chat","settings","personal","ally","unally","relations","war","unwar","warinfo","forfeit","admin","help"};
    public GuildCommand(GuildRaidPlugin plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("此指令只能由玩家使用。"); return true; }
        if (!p.hasPermission("guildraid.use")) { fail(p, "你沒有使用公會系統的權限。"); return true; }
        if (args.length == 0 || args[0].equalsIgnoreCase("menu")) { plugin.ui(p); return true; }
        switch (args[0].toLowerCase()) {
            case "create" -> create(p, args);
            case "invite" -> invite(p, args);
            case "accept" -> accept(p);
            case "leave" -> leave(p);
            case "disband" -> disband(p, args);
            case "kick" -> memberAction(p, args, "kick");
            case "promote" -> memberAction(p, args, "promote");
            case "demote" -> memberAction(p, args, "demote");
            case "transfer" -> transfer(p, args);
            case "info" -> info(p, args.length > 1 ? args[1] : null);
            case "level", "levels" -> level(p);
            case "upgrade" -> upgrade(p);
            case "members", "players" -> members(p);
            case "list", "all" -> list(p);
            case "top" -> top(p);
            case "bank", "wallet" -> bank(p, args);
            case "vault", "warehouse", "storage" -> vault(p);
            case "home" -> { Guild g = self(p); if (g != null) plugin.teleportHome(p, g); }
            case "sethome" -> setHome(p);
            case "chat" -> chat(p, args);
            case "settings" -> settings(p, args);
            case "personal", "profile" -> personal(p, args);
            case "ally" -> relation(p, args, true);
            case "unally" -> unally(p, args);
            case "relations" -> relations(p);
            case "war" -> startWar(p, args);
            case "unwar" -> unwar(p, args);
            case "warinfo" -> warInfo(p);
            case "forfeit" -> forfeit(p);
            case "admin" -> admin(p, args);
            default -> help(p);
        }
        return true;
    }

    private void create(Player p, String[] a) {
        int max = Guild.clampVisibleMax(plugin.getConfig().getInt("settings.max-name-length", 16), Guild.MAX_STORED_NAME);
        int min = Math.max(1, Math.min(plugin.getConfig().getInt("settings.min-name-length", 3), max));
        int tagMax = Guild.clampVisibleMax(plugin.getConfig().getInt("settings.max-tag-length", 5), Guild.MAX_STORED_TAG);
        int tagMin = Math.max(1, Math.min(plugin.getConfig().getInt("settings.min-tag-length", 2), tagMax));
        if (a.length < 3) {
            fail(p, "用法：§f/guild create <名稱> <前綴>");
            p.sendMessage(plugin.msg("§7名稱 " + min + "–" + max + " 字、前綴 " + tagMin + "–" + tagMax
                    + " 字，可使用中文、英文、數字、底線與連字號，可加 & 色碼（不算長度）。"));
            return;
        }
        String name = a[1];
        String tag = a[2];
        if (!Guild.validColored(name, "[A-Za-z0-9_\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff-]+", min, max)
                || !Guild.validColored(tag, "[A-Za-z0-9\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]+", tagMin, tagMax)) {
            fail(p, "公會名稱或前綴 格式錯誤（名稱 " + min + "–" + max + " 字、前綴 " + tagMin + "–" + tagMax + " 字）。"); return;
        }
        double cost = plugin.getConfig().getDouble("settings.create-cost", 0.0);
        if (cost > 0) {
            if (plugin.economy() == null || !plugin.economy().available()) { fail(p, "伺服器經濟系統未啟用，無法收取建立費用。"); return; }
            if (plugin.economy().balance(p) < cost) { fail(p, "建立公會需要 §6" + plugin.money(cost) + "§c，你的餘額不足。"); return; }
            if (!plugin.economy().withdraw(p, cost)) { fail(p, "扣款失敗，請稍後再試。"); return; }
        }
        Guild g = plugin.guilds().create(name, Guild.upperVisible(tag), p.getUniqueId());
        if (g == null) {
            if (cost > 0) plugin.economy().deposit(p, cost);
            fail(p, "建立失敗：名稱或前綴 已被使用，或你已經有公會。"); return;
        }
        g.setFriendlyFireProtection(!plugin.getConfig().getBoolean("settings.friendly-fire", false));
        try { g.setWithdrawRank(Guild.Rank.valueOf(plugin.getConfig().getString("bank.withdraw-rank", "OFFICER").toUpperCase())); } catch (Exception ignored) {}
        try { g.setVaultRank(Guild.Rank.valueOf(plugin.getConfig().getString("warehouse.default-rank", "MEMBER").toUpperCase())); } catch (Exception ignored) {}
        plugin.saveUrgent(); // 建立可能已扣款，立即落盤縮小崩潰回滾窗口
        ok(p, "公會建立成功：§f" + g.displayName() + " §8[§c" + g.displayTag() + "§8]"
                + (cost > 0 ? " §7（扣款 §6" + plugin.money(cost) + "§7）" : ""));
        p.sendMessage(plugin.msg("§7輸入 §f/guild §7開啟公會面板，§f/guild invite <玩家> §7邀請成員。"));
    }

    private void invite(Player p, String[] a) {
        Guild g = self(p); if (g == null || !requireManage(p, g)) return;
        if (a.length < 2) { fail(p, "用法：§f/guild invite <玩家>"); return; }
        Player target = Bukkit.getPlayerExact(a[1]);
        if (target == null) { fail(p, "找不到在線玩家 §f" + a[1] + "§c。"); return; }
        if (target.getUniqueId().equals(p.getUniqueId())) { fail(p, "不能邀請自己。"); return; }
        if (plugin.guilds().byPlayer(target.getUniqueId()) != null) { fail(p, "對方已經有公會。"); return; }
        if (!plugin.settings(target).acceptInvites()) { fail(p, "對方已關閉接受公會邀請。"); return; }
        if (g.members().size() >= plugin.maxMembers(g)) { fail(p, "公會已達成員上限（" + plugin.maxMembers(g) + " 人）。"); return; }
        if (plugin.guilds().hasPendingInvite(target.getUniqueId())) { fail(p, "對方已有待處理的公會邀請，請等對方回應或邀請過期。"); return; }
        long inviteCd = plugin.guilds().inviteCooldownRemaining(p.getUniqueId(), target.getUniqueId());
        if (inviteCd > 0) { fail(p, "邀請冷卻中，請 " + (inviteCd / 1000 + 1) + " 秒後再邀請對方。"); return; }
        long timeoutSeconds = plugin.getConfig().getLong("settings.invite-timeout-seconds", 120);
        if (!plugin.guilds().tryInvite(p.getUniqueId(), target.getUniqueId(), g, timeoutSeconds * 1000L)) {
            fail(p, "對方已有待處理的邀請或邀請冷卻中。"); return;
        }
        target.sendMessage(plugin.msg("§6★ §f" + p.getName() + " §7邀請你加入公會 §8[§c" + g.displayTag() + "§8] §f" + g.displayName() + "§7。"));
        target.sendMessage(plugin.msg("§7輸入 §f/guild accept §7接受邀請（" + timeoutSeconds + " 秒內有效）。"));
        plugin.sounds().play(target, "invite"); plugin.sounds().play(p, "click");
        ok(p, "已邀請 §f" + target.getName() + "§7 加入公會。", false);
    }

    private void accept(Player p) {
        if (plugin.guilds().byPlayer(p.getUniqueId()) != null) { fail(p, "你已經有公會了。"); return; }
        Guild g = plugin.guilds().consumeInvite(p.getUniqueId());
        if (g == null) { fail(p, "沒有有效的公會邀請（可能已過期）。"); return; }
        if (g.members().size() >= plugin.maxMembers(g) || plugin.guilds().byPlayer(p.getUniqueId()) != null) { fail(p, "加入失敗：公會已滿，或你已經有公會。"); return; }
        plugin.guilds().addMember(g, p.getUniqueId()); plugin.saveUrgent();
        announce(g, "§6★ §f" + p.getName() + " §7加入了公會。", null);
        ok(p, "你已加入公會 §8[§c" + g.displayTag() + "§8] §f" + g.displayName() + "§7。");
    }

    private void leave(Player p) {
        Guild g = self(p); if (g == null) return;
        if (g.isLeader(p.getUniqueId())) { fail(p, "會長不能直接離開，請先 §f/guild transfer <玩家> §c轉讓，或 §f/guild disband confirm §c解散公會。"); return; }
        plugin.guilds().removeMember(g, p.getUniqueId()); plugin.saveUrgent(); // 退會立即落盤，防回滾後仍有倉庫存取
        announce(g, "§8● §f" + p.getName() + " §7離開了公會。", null);
        p.sendMessage(plugin.msg("你已離開公會 §8[§c" + g.displayTag() + "§8]§7。")); plugin.sounds().play(p, "leave");
    }

    private void disband(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        if (a.length < 2 || !a[1].equalsIgnoreCase("confirm")) {
            fail(p, "此操作無法復原，公會、錢包餘額與倉庫物品將永久刪除。確認請輸入 §f/guild disband confirm§c。"); return;
        }
        plugin.disbandGuild(g);
        ok(p, "已解散公會 §8[§c" + g.displayTag() + "§8] §f" + g.displayName() + "§7。", false);
        plugin.sounds().play(p, "leave");
    }

    private void memberAction(Player p, String[] a, String action) {
        Guild g = self(p); if (g == null) return;
        if (a.length < 2) { fail(p, "用法：§f/guild " + action + " <玩家>"); return; }
        java.util.UUID targetId = findMember(g, a[1]);
        if (targetId == null) { fail(p, "找不到公會成員 §f" + a[1] + "§c。"); return; }
        String error = plugin.memberManage(p, g, targetId, action);
        if (error != null) { fail(p, error); return; }
        ok(p, switch (action) {
            case "kick" -> "已將 §f" + a[1] + " §7踢出公會。";
            case "promote" -> "已將 §f" + a[1] + " §7升為副會長。";
            default -> "已將 §f" + a[1] + " §7降為成員。";
        }, false);
    }

    private java.util.UUID findMember(Guild g, String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null && g.isMember(online.getUniqueId())) return online.getUniqueId();
        for (java.util.UUID id : g.members().keySet()) {
            if (plugin.offlineName(id).equalsIgnoreCase(name)) return id;
        }
        return null;
    }

    private void transfer(Player p, String[] a) {
        Guild g = self(p); if (g == null) return;
        if (a.length < 2) { fail(p, "用法：§f/guild transfer <玩家>"); return; }
        java.util.UUID targetId = findMember(g, a[1]);
        if (targetId == null) { fail(p, "目標必須是公會成員。"); return; }
        String error = plugin.memberManage(p, g, targetId, "transfer");
        if (error != null) fail(p, error);
    }

    private void info(Player p, String name) {
        Guild g = name == null ? self(p) : plugin.guilds().byName(name);
        if (g == null) { fail(p, "找不到公會 §f" + name + "§c。"); return; }
        boolean member = g.isMember(p.getUniqueId());
        String card = Theme.guildCard(plugin, g, member); // 非成員不顯示銀行餘額
        // 資訊卡最後一行分隔線前插入外交摘要與等級權益
        int cut = card.lastIndexOf("\n" + Theme.SEP);
        p.sendMessage(card.substring(0, cut) + "\n"
                + "§7◆ §7盟友 §f" + g.allies().size() + " §8| §7敵對 §f" + g.enemies().size()
                + " §8| §7戰爭中 §f" + g.wars().size() + "\n"
                + Theme.levelBody(plugin, g, member) + "\n" + Theme.SEP);
    }

    private void members(Player p) {
        Guild g = self(p); if (g == null) return;
        List<java.util.Map.Entry<java.util.UUID, Guild.Rank>> sorted = new ArrayList<>(g.members().entrySet());
        sorted.sort(Comparator
                .comparingInt((java.util.Map.Entry<java.util.UUID, Guild.Rank> e) -> e.getValue().ordinal())
                .thenComparing(e -> Bukkit.getPlayer(e.getKey()) == null));
        long onlineCount = sorted.stream().filter(e -> Bukkit.getPlayer(e.getKey()) != null).count();
        p.sendMessage(Theme.SEP);
        p.sendMessage("§6◆ §f§l成員名單 §8[§c" + g.displayTag() + "§8] §7" + g.members().size() + "§8/§7"
                + plugin.maxMembers(g) + " 人 §8| §7在線 §f" + onlineCount);
        for (var e : sorted) {
            Player online = Bukkit.getPlayer(e.getKey());
            String name = online != null ? online.getName() : offlineName(e.getKey());
            p.sendMessage(Theme.rankIcon(e.getValue()) + " "
                    + (online != null ? "§f" : "§8") + name
                    + " §7" + Theme.rankName(e.getValue())
                    + (online != null ? " §8| §6在線" : " §8| 離線"));
        }
        p.sendMessage(Theme.SEP);
    }

    private String offlineName(java.util.UUID id) {
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name != null ? name : id.toString().substring(0, 8);
    }

    private void top(Player p) {
        List<Guild> top = plugin.guilds().top();
        p.sendMessage(Theme.SEP);
        p.sendMessage("§6★ §f§l公會排行 §7（依抄家分數）");
        if (top.isEmpty()) {
            p.sendMessage("§7目前尚無公會，輸入 §f/guild create <名稱> <前綴> §7建立第一個。");
        }
        for (int i = 0; i < Math.min(10, top.size()); i++) {
            Guild g = top.get(i);
            String medal = switch (i) { case 0 -> "§6★"; case 1 -> "§f★"; case 2 -> "§c★"; default -> "§8◆"; };
            p.sendMessage(medal + " §f#" + (i + 1) + " §8[§c" + g.displayTag() + "§8] §f" + g.displayName()
                    + " §8| §7抄家分數 §6" + g.raidScore()
                    + " §8| §7Lv." + g.level()
                    + " §8| §7K/D §f" + String.format("%.2f", g.kd()));
        }
        p.sendMessage(Theme.SEP);
    }

    private void bank(Player p, String[] a) {
        Guild g = self(p); if (g == null) return;
        if (a.length == 1) {
            p.sendMessage(Theme.walletBody(plugin, g, p));
            p.sendMessage(plugin.msg("§7存入 §f/guild bank <金額> §8| §7提領 §f/guild bank <金額> withdraw"));
            return;
        }
        double amount;
        try {
            amount = Double.parseDouble(a[1]);
        } catch (NumberFormatException ex) {
            fail(p, "用法：§f/guild bank <金額> [withdraw]"); return;
        }
        if (a.length > 3 || (a.length == 3 && !a[2].equalsIgnoreCase("withdraw")
                && !a[2].equalsIgnoreCase("deposit"))) {
            fail(p, "用法：§f/guild bank <金額> [withdraw]"); return;
        }
        boolean withdraw = a.length >= 3 && a[2].equalsIgnoreCase("withdraw");
        String error = withdraw ? plugin.bankWithdraw(p, g, amount) : plugin.bankDeposit(p, g, amount);
        if (error != null) { fail(p, error); return; }
        ok(p, (withdraw ? "提領" : "存入") + " §6" + plugin.money(amount)
                + " §7成功，錢包餘額 §6" + plugin.money(g.bank()) + "§7。", false);
    }

    private void setHome(Player p) {
        Guild g = self(p); if (g == null) return;
        String error = plugin.setGuildHome(p, g);
        if (error != null) fail(p, error);
        else ok(p, "公會家已設定，成員可用 §f/guild home §7傳送。", false);
    }

    private void vault(Player p) {
        Guild g = self(p); if (g == null) return;
        plugin.vaultGui().open(p, g, 0);
    }

    private void list(Player p) {
        plugin.uiScreen(p, "list");
    }

    private void chat(Player p, String[] a) {
        Guild g = self(p); if (g == null) return;
        if (a.length == 1) {
            plugin.setGuildChat(p, !plugin.settings(p).guildChat());
            return;
        }
        switch (a[1].toLowerCase()) {
            case "on" -> plugin.setGuildChat(p, true);
            case "off" -> plugin.setGuildChat(p, false);
            case "toggle" -> plugin.setGuildChat(p, !plugin.settings(p).guildChat());
            default -> plugin.sendGuildChat(p, g, String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length)));
        }
    }

    private void settings(Player p, String[] a) {
        Guild g = self(p); if (g == null) return;
        if (a.length == 1) { plugin.uiScreen(p, "settings"); return; }
        if (!g.canManage(p.getUniqueId())) { fail(p, "只有會長或副會長可以修改公會設定。"); return; }
        // 改名/前綴/withdraw-rank/vault-rank 限會長（applyGuildSettings 也會複查）
        if (List.of("name", "tag", "prefix", "withdraw-rank", "vault-rank").contains(a[1].toLowerCase())
                && !g.isLeader(p.getUniqueId())) {
            fail(p, "只有會長可以修改公會名稱、前綴、提領職位與倉庫職位。"); return;
        }
        String name = g.name(), tag = g.tag();
        boolean friendly = g.friendlyFireProtection();
        Guild.Rank withdraw = g.withdrawRank(), vault = g.vaultRank();
        switch (a[1].toLowerCase()) {
            case "name" -> { if (a.length < 3) { fail(p, "用法：§f/guild settings name <名稱>"); return; } name = a[2]; }
            case "tag", "prefix" -> { if (a.length < 3) { fail(p, "用法：§f/guild settings prefix <前綴>"); return; } tag = a[2]; }
            case "friendlyfire", "friendly-fire" -> {
                if (a.length < 3) { fail(p, "用法：§f/guild settings friendlyfire <on|off>（on = 友軍保護開啟）"); return; }
                friendly = a[2].equalsIgnoreCase("on");
            }
            case "withdraw-rank" -> {
                withdraw = parseRank(a.length > 2 ? a[2] : "");
                if (withdraw == null) { fail(p, "用法：§f/guild settings withdraw-rank <leader|officer|member>"); return; }
            }
            case "vault-rank" -> {
                vault = parseRank(a.length > 2 ? a[2] : "");
                if (vault == null) { fail(p, "用法：§f/guild settings vault-rank <leader|officer|member>"); return; }
            }
            default -> { fail(p, "用法：§f/guild settings [name|prefix|friendlyfire|withdraw-rank|vault-rank] <值>"); return; }
        }
        String error = plugin.applyGuildSettings(p, g, name, tag, friendly, withdraw, vault);
        if (error != null) fail(p, error);
        else ok(p, "公會設定已更新。", false);
    }

    private Guild.Rank parseRank(String s) {
        return switch (s.toLowerCase()) {
            case "leader" -> Guild.Rank.LEADER;
            case "officer" -> Guild.Rank.OFFICER;
            case "member" -> Guild.Rank.MEMBER;
            default -> null;
        };
    }

    private void personal(Player p, String[] a) {
        if (a.length == 1) { plugin.uiScreen(p, "personal"); return; }
        PlayerSettings ps = plugin.settings(p);
        if (a.length < 3) { fail(p, "用法：§f/guild personal <chat|invites|notify> <on|off>"); return; }
        boolean on = a[2].equalsIgnoreCase("on");
        switch (a[1].toLowerCase()) {
            case "chat" -> ps.setGuildChat(on);
            case "invites" -> ps.setAcceptInvites(on);
            case "notify" -> ps.setNotifications(on);
            default -> { fail(p, "用法：§f/guild personal <chat|invites|notify> <on|off>"); return; }
        }
        plugin.saveAsync();
        ok(p, "個人設定已更新。", false);
    }

    private void relation(Player p, String[] a, boolean ally) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        if (a.length < 2) { fail(p, "用法：§f/guild ally <前綴>"); return; }
        Guild other = plugin.guilds().byName(a[1]); if (other == null || other == g) { fail(p, "找不到目標公會。"); return; }
        if (ally) {
            if (g.allies().size() >= g.levelDef().allyLimit()) { fail(p, "你的盟友數量已達 Lv." + g.level() + " 上限（" + g.levelDef().allyLimit() + " 個），升級可提高。"); return; }
            if (other.allies().size() >= other.levelDef().allyLimit()) { fail(p, "對方盟友數量已達其等級上限。"); return; }
            g.allies().add(other.id()); other.allies().add(g.id()); g.enemies().remove(other.id()); other.enemies().remove(g.id());
            announce(g, "§6★ §7已與 §8[§c" + other.displayTag() + "§8] §f" + other.displayName() + " §7建立同盟。", null);
            announce(other, "§6★ §7已與 §8[§c" + g.displayTag() + "§8] §f" + g.displayName() + " §7建立同盟。", null);
            plugin.saveAsync();
        }
    }
    private void unally(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        if (a.length < 2) { fail(p, "用法：§f/guild unally <前綴>"); return; }
        Guild other = plugin.guilds().byName(a[1]); if (other == null) { fail(p, "找不到公會。"); return; }
        g.allies().remove(other.id()); other.allies().remove(g.id()); plugin.saveAsync();
        ok(p, "已解除與 §8[§c" + other.displayTag() + "§8] §f" + other.displayName() + " §7的同盟。", false);
    }
    private void relations(Player p) {
        Guild g = self(p); if (g == null) return;
        p.sendMessage(Theme.relationsBody(plugin, g));
    }

    private void startWar(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        if (a.length < 2) { fail(p, "用法：§f/guild war <前綴>"); return; }
        Guild other = plugin.guilds().byName(a[1]); if (other == null || other == g) { fail(p, "找不到目標公會。"); return; }
        if (g.allies().contains(other.id())) { fail(p, "不能向盟友宣戰，請先 §f/guild unally " + other.displayTag() + " §c解除同盟。"); return; }
        if (plugin.guilds().warBetween(g.id(), other.id()) != null) { fail(p, "你們已經在戰爭中了。"); return; }
        long warCd = plugin.guilds().warCooldownRemaining(g.id(), other.id());
        if (warCd > 0) { fail(p, "與此公會的宣戰冷卻中，還需 §f" + Theme.formatDuration(warCd) + " §c才能再次宣戰。"); return; }
        if (plugin.countWars(g.id()) >= g.levelDef().warLimit()) { fail(p, "已達 Lv." + g.level() + " 同時戰爭上限（" + g.levelDef().warLimit() + " 場），升級可提高。"); return; }
        if (plugin.countWars(other.id()) >= other.levelDef().warLimit()) { fail(p, "對方公會已達其等級同時戰爭上限，暫時無法宣戰。"); return; }
        long minutes = plugin.getConfig().getLong("settings.war-duration-minutes", 60);
        War war = plugin.guilds().startWar(g, other, minutes * 60_000L);
        if (war == null) { fail(p, "宣戰失敗，請稍後再試。"); return; }
        plugin.saveAsync(); plugin.sounds().play(p, "war");
        int target = plugin.getConfig().getInt("settings.war-win-points", 50);
        announce(g, "§4▲ §7已向 §8[§c" + other.displayTag() + "§8] §f" + other.displayName()
                + " §7宣戰！§f" + minutes + " §7分鐘內先達 §f" + target + " §7分者勝。", null);
        announce(other, "§4▲ §8[§c" + g.displayTag() + "§8] §f" + g.displayName()
                + " §7向你們宣戰！§f" + minutes + " §7分鐘內先達 §f" + target + " §7分者勝。", null);
    }

    private void unwar(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        if (a.length < 2) { fail(p, "用法：§f/guild unwar <前綴>"); return; }
        Guild other = plugin.guilds().byName(a[1]); if (other == null) { fail(p, "找不到公會。"); return; }
        War war = plugin.guilds().warBetween(g.id(), other.id()); if (war == null) { fail(p, "你們沒有進行中的戰爭。"); return; }
        int mine = war.scoreOf(g.id()), theirs = war.enemyScoreOf(g.id());
        plugin.guilds().endWarDraw(war); plugin.saveAsync(); // 主動停戰平手結束，不發勝場
        ok(p, "已結束與 §8[§c" + other.displayTag() + "§8] §7的戰爭（比分 §f" + mine + " §8- §f" + theirs + "§7，平手結束不計勝敗）。", false);
        announce(other, "§7◆ §8[§c" + g.displayTag() + "§8] §7結束了戰爭（平手結束，不計勝敗）。", null);
    }
    private void warInfo(Player p) {
        Guild g = self(p); if (g == null) return;
        p.sendMessage(Theme.warBody(plugin, g, plugin.guilds().warForGuild(g.id())));
    }
    private void forfeit(Player p) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        War war = plugin.guilds().warForGuild(g.id()); if (war == null) { fail(p, "目前沒有戰爭可以投降。"); return; }
        Guild other = plugin.guilds().get(war.opponent(g.id()));
        int mine = war.scoreOf(g.id()), theirs = war.enemyScoreOf(g.id());
        plugin.guilds().endWarForfeit(war, g.id()); plugin.saveAsync(); // 投降直接判敗
        announce(g, "§4▲ §7公會選擇投降，戰爭結束（比分 §f" + mine + " §8- §f" + theirs + "§7）。", null);
        if (other != null) announce(other, "§6★ §8[§c" + g.displayTag() + "§8] §7投降，戰爭結束（比分 §f" + theirs + " §8- §f" + mine + "§7）。", null);
    }

    private void upgrade(Player p) {
        Guild g = self(p); if (g == null) return;
        if (!g.canManage(p.getUniqueId())) { fail(p, "只有會長或副會長可以升級公會。"); return; }
        if (g.isMaxLevel()) { fail(p, "公會已達最高等級 Lv." + g.level() + "。"); return; }
        String error = plugin.upgradeGuild(p, g);
        if (error != null) { fail(p, error); return; }
        ok(p, "公會已升至 §fLv." + g.level() + "§7，銀行餘額 §6" + plugin.money(g.bank()) + "§7。", false);
    }

    private void level(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        p.sendMessage(Theme.levelTableBody(plugin, g));
        plugin.sounds().play(p, "click");
    }

    private void admin(Player p, String[] a) {
        if (!p.hasPermission("guildraid.admin")) { fail(p, "你沒有管理員權限。"); return; }
        if (a.length >= 2 && a[1].equalsIgnoreCase("reload")) {
            plugin.reloadAll();
            ok(p, "設定已重新載入（config.yml / level.yml，共 " + LevelConfig.current().maxLevel() + " 個等級）。", false);
            return;
        }
        if (a.length < 3 || !a[1].equalsIgnoreCase("disband")) { fail(p, "用法：§f/guild admin <reload|disband <前綴/名稱>>"); return; }
        Guild g = plugin.guilds().byName(a[2]);
        if (g == null) { fail(p, "找不到公會。"); return; }
        plugin.disbandGuild(g); // 統一走解散流程（通知成員、關閉倉庫、存檔）
        ok(p, "已強制解散公會 §8[§c" + g.displayTag() + "§8] §f" + g.displayName() + "§7。", false);
    }

    private Guild self(Player p) { Guild g = plugin.guilds().byPlayer(p.getUniqueId()); if (g == null) fail(p, "你目前沒有公會，輸入 §f/guild create <名稱> <前綴> §c建立。"); return g; }
    private boolean requireManage(Player p, Guild g) { if (!g.canManage(p.getUniqueId())) { fail(p, "只有會長或副會長可以執行此操作。"); return false; } return true; }

    private void help(Player p) {
        p.sendMessage(Theme.SEP);
        p.sendMessage("§6◆ §f§l公會指令 §7（別名 §f/g§7）");
        p.sendMessage("§6★ §7面板 §f/guild §8| §7建立 §f/guild create <名稱> <前綴>");
        p.sendMessage("§c● §7邀請 §f/guild invite <玩家> §8| §7接受 §f/guild accept");
        p.sendMessage("§7◆ §7資訊 §f/guild info [前綴] §8| §7等級 §f/guild level §8| §7成員 §f/guild members §8| §7排行 §f/guild top");
        p.sendMessage("§6$ §7錢包 §f/guild bank [金額] [withdraw] §8| §7倉庫 §f/guild vault §8| §7升級 §f/guild upgrade");
        p.sendMessage("§6◆ §7公會家 §f/guild home §8| §7設定家點 §f/guild sethome §8（會長/副會長）");
        p.sendMessage("§c● §7公會聊天 §f/guild chat [on|off|訊息] §8| §7所有公會 §f/guild list");
        p.sendMessage("§7◆ §7公會設定 §f/guild settings §8| §7個人設定 §f/guild personal");
        p.sendMessage("§4▲ §7宣戰 §f/guild war <前綴> §8| §7戰況 §f/guild warinfo §8| §7投降 §f/guild forfeit");
        p.sendMessage("§7★ §7外交 §f/guild ally/unally <前綴> §8| §7關係 §f/guild relations");
        p.sendMessage("§8◆ §7管理 §f/guild kick/promote/demote/transfer <玩家>");
        p.sendMessage("§8◆ §7離開 §f/guild leave §8| §7解散 §f/guild disband confirm");
        p.sendMessage(Theme.SEP);
    }

    private void fail(Player p, String msg) { p.sendMessage(plugin.msg("§c" + msg)); plugin.sounds().play(p, "error"); }
    private void ok(Player p, String msg) { ok(p, msg, true); }
    private void ok(Player p, String msg, boolean play) { p.sendMessage(plugin.msg("§6★ §7" + msg)); if (play) plugin.sounds().play(p, "success"); }
    private void announce(Guild g, String msg, Player except) { for (var id : g.members().keySet()) { Player p = Bukkit.getPlayer(id); if (p != null && p != except) p.sendMessage(plugin.msg(msg)); } }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        // tab 補全依權限過濾：無 guildraid.use 不給任何補全
        if (!(sender instanceof Player p) || !p.hasPermission("guildraid.use")) return List.of();
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        boolean leader = g != null && g.isLeader(p.getUniqueId());
        boolean manage = g != null && g.canManage(p.getUniqueId());
        boolean admin = p.hasPermission("guildraid.admin");
        if (args.length == 1) {
            return java.util.Arrays.stream(subs)
                    .filter(sub -> switch (sub) {
                        case "admin" -> admin;
                        case "disband", "promote", "demote", "transfer", "ally", "unally", "war", "unwar", "forfeit" -> leader;
                        case "invite", "kick", "settings", "upgrade", "sethome" -> manage;
                        case "accept" -> g == null;
                        case "create" -> g == null;
                        case "leave", "members", "players", "bank", "wallet", "vault", "home", "chat", "relations", "warinfo" -> g != null;
                        default -> true;
                    })
                    .filter(sub -> sub.startsWith(args[0].toLowerCase())).toList();
        }
        String sub = args[0].toLowerCase();
        if (args.length == 2) {
            switch (sub) {
                case "invite" -> {
                    if (!manage) return List.of();
                    return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                            .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
                }
                case "kick" -> {
                    if (!manage) return List.of();
                    Guild.Rank actor = g.rank(p.getUniqueId());
                    return g.members().entrySet().stream()
                            .filter(e -> actor != null && e.getValue().ordinal() > actor.ordinal())
                            .map(e -> plugin.offlineName(e.getKey()))
                            .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
                }
                case "promote", "demote", "transfer" -> {
                    if (!leader) return List.of();
                    return g.members().keySet().stream().map(plugin::offlineName)
                            .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
                }
                case "info" -> {
                    return plugin.guilds().all().stream().map(Guild::tag)
                            .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
                }
                case "ally", "unally", "war", "unwar" -> {
                    if (!leader) return List.of();
                    return plugin.guilds().all().stream().map(Guild::tag)
                            .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
                }
                case "disband" -> { return leader ? List.of("confirm") : List.of(); }
                case "chat" -> { return g != null ? List.of("on", "off", "toggle") : List.of(); }
                case "settings" -> {
                    if (!manage) return List.of();
                    // 改名/前綴/職位限會長，副會長只補全 friendlyfire
                    return (leader
                            ? List.of("name", "tag", "friendlyfire", "withdraw-rank", "vault-rank")
                            : List.of("friendlyfire")).stream()
                            .filter(n -> n.startsWith(args[1].toLowerCase())).toList();
                }
                case "personal" -> { return List.of("chat", "invites", "notify"); }
                case "admin" -> { return admin ? List.of("reload", "disband") : List.of(); }
                default -> { return List.of(); }
            }
        }
        if (args.length == 3) {
            if (sub.equals("bank")) {
                return g != null && g.canWithdraw(p.getUniqueId()) ? List.of("withdraw") : List.of();
            }
            if (sub.equals("settings") && leader
                    && (args[1].equalsIgnoreCase("withdraw-rank") || args[1].equalsIgnoreCase("vault-rank")))
                return List.of("leader", "officer", "member");
            if (sub.equals("settings") && manage && args[1].equalsIgnoreCase("friendlyfire"))
                return List.of("on", "off");
            if (sub.equals("personal")) return List.of("on", "off");
            if (sub.equals("admin") && admin && args[1].equalsIgnoreCase("disband"))
                return plugin.guilds().all().stream().map(Guild::tag)
                        .filter(n -> n.toLowerCase().startsWith(args[2].toLowerCase())).toList();
        }
        return List.of();
    }
}
