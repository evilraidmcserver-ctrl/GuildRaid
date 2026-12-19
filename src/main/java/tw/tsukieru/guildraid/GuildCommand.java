package tw.tsukieru.guildraid;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class GuildCommand implements TabExecutor {
    private final GuildRaidPlugin plugin;
    private final String[] subs = {"menu","create","invite","accept","leave","disband","kick","promote","demote","transfer","info","members","top","bank","ally","unally","relations","war","unwar","warinfo","forfeit","admin"};
    public GuildCommand(GuildRaidPlugin plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        if (!p.hasPermission("guildraid.use")) { p.sendMessage(plugin.msg("你沒有使用 GuildRaid 的權限。")); return true; }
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
            case "members" -> members(p);
            case "top" -> top(p);
            case "bank" -> bank(p, args);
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
        if (a.length < 3) { p.sendMessage(plugin.msg("/guild create <名稱> <TAG>")); return; }
        String name = a[1];
        String tag = a[2];
        int min = plugin.getConfig().getInt("settings.min-name-length", 3);
        int max = plugin.getConfig().getInt("settings.max-name-length", 16);
        int tagMin = plugin.getConfig().getInt("settings.min-tag-length", 2);
        int tagMax = plugin.getConfig().getInt("settings.max-tag-length", 5);
        if (!name.matches("[A-Za-z0-9_-]+") || name.length() < min || name.length() > max || !tag.matches("[A-Za-z0-9]+") || tag.length() < tagMin || tag.length() > tagMax) {
            fail(p, "Guild 名稱或 TAG 格式錯誤。"); return;
        }
        double cost = plugin.getConfig().getDouble("settings.create-cost", 0.0);
        if (cost > 0) {
            if (plugin.economy() == null || !plugin.economy().available()) { fail(p, "伺服器沒有可用的 Vault Economy，無法收取建立費用。"); return; }
            if (plugin.economy().balance(p) < cost) { fail(p, "建立 Guild 需要 " + plugin.money(cost) + "，你的餘額不足。"); return; }
            if (!plugin.economy().withdraw(p, cost)) { fail(p, "扣款失敗，請稍後再試。"); return; }
        }
        Guild g = plugin.guilds().create(name, tag.toUpperCase(), p.getUniqueId());
        if (g == null) {
            if (cost > 0) plugin.economy().deposit(p, cost);
            fail(p, "建立失敗：名稱 / TAG 已被使用，或你已有 Guild。"); return;
        }
        plugin.saveAsync(); ok(p, "Guild 建立成功：" + g.name() + " [" + g.tag() + "]" + (cost > 0 ? "（扣款 " + plugin.money(cost) + "）" : ""));
    }

    private void invite(Player p, String[] a) {
        Guild g = self(p); if (g == null || !requireManage(p, g) || a.length < 2) return;
        Player target = Bukkit.getPlayerExact(a[1]);
        if (target == null) { fail(p, "找不到在線玩家。"); return; }
        if (target.getUniqueId().equals(p.getUniqueId())) { fail(p, "不能邀請自己。"); return; }
        if (plugin.guilds().byPlayer(target.getUniqueId()) != null) { fail(p, "對方已經在 Guild。"); return; }
        if (g.members().size() >= plugin.maxMembers(g)) { fail(p, "Guild 已達成員上限。"); return; }
        plugin.guilds().invite(target.getUniqueId(), g, plugin.getConfig().getLong("settings.invite-timeout-seconds", 120) * 1000L);
        target.sendMessage(plugin.msg("你收到 Guild 「" + g.tag() + "」的邀請，輸入 /guild accept。"));
        plugin.sounds().play(target, "invite"); plugin.sounds().play(p, "click");
        ok(p, "已邀請 " + target.getName() + "。", false);
    }

    private void accept(Player p) {
        if (plugin.guilds().byPlayer(p.getUniqueId()) != null) { fail(p, "你已經有 Guild。"); return; }
        Guild g = plugin.guilds().consumeInvite(p.getUniqueId());
        if (g == null) { fail(p, "沒有有效的 Guild 邀請。"); return; }
        if (g.members().size() >= plugin.maxMembers(g) || plugin.guilds().byPlayer(p.getUniqueId()) != null) { fail(p, "加入失敗：Guild 已滿或你已有 Guild。"); return; }
        plugin.guilds().addMember(g, p.getUniqueId()); plugin.saveAsync();
        announce(g, "§a+ §f" + p.getName() + " 加入了 Guild。", null);
        ok(p, "你已加入 Guild 「" + g.tag() + "」。");
    }

    private void leave(Player p) {
        Guild g = self(p); if (g == null) return;
        if (g.isLeader(p.getUniqueId())) { fail(p, "Leader 不能直接離開，請先 /guild transfer <玩家>，或使用 /guild disband confirm 解散公會。"); return; }
        plugin.guilds().removeMember(g, p.getUniqueId()); plugin.saveAsync();
        p.sendMessage(plugin.msg("你已離開 「" + g.tag() + "」。")); plugin.sounds().play(p, "leave");
    }

    private void disband(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        if (a.length < 2 || !a[1].equalsIgnoreCase("confirm")) {
            fail(p, "此操作無法復原，公會與銀行餘額將永久刪除。請輸入 /guild disband confirm 以確認。"); return;
        }
        announce(g, "§4Guild 「" + g.tag() + "」已被解散。", p);
        plugin.guilds().remove(g);
        plugin.saveAsync();
        ok(p, "已解散 Guild 「" + g.tag() + "」。", false);
        plugin.sounds().play(p, "leave");
    }

    private void memberAction(Player p, String[] a, String action) {
        Guild g = self(p); if (g == null || !requireManage(p, g) || a.length < 2) return;
        Player target = Bukkit.getPlayerExact(a[1]); if (target == null || !g.isMember(target.getUniqueId())) { fail(p, "找不到 Guild 成員。"); return; }
        if (target.getUniqueId().equals(p.getUniqueId()) || g.isLeader(target.getUniqueId())) { fail(p, "不能對此成員執行操作。"); return; }
        boolean changed = switch (action) {
            case "kick" -> plugin.guilds().removeMember(g, target.getUniqueId());
            case "promote" -> g.isLeader(p.getUniqueId()) && plugin.guilds().promote(g, target.getUniqueId());
            case "demote" -> g.isLeader(p.getUniqueId()) && plugin.guilds().demote(g, target.getUniqueId());
            default -> false;
        };
        if (!changed) { fail(p, "操作失敗。"); return; }
        plugin.saveAsync(); plugin.sounds().play(p, "success");
        String text = switch (action) { case "kick" -> "你已被踢出 Guild 「" + g.tag() + "」。"; case "promote" -> "你已被升為 Officer。"; default -> "你的 Guild 職位已被調整。"; };
        target.sendMessage(plugin.msg(text)); ok(p, "操作成功。", false);
    }

    private void transfer(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId()) || a.length < 2) return;
        Player target = Bukkit.getPlayerExact(a[1]); if (target == null || !g.isMember(target.getUniqueId())) { fail(p, "目標必須是在線 Guild 成員。"); return; }
        if (!plugin.guilds().transfer(g, target.getUniqueId())) { fail(p, "轉移失敗。"); return; }
        plugin.saveAsync(); announce(g, "§eLeader 已轉移給 §f" + target.getName() + "§e。", null); plugin.sounds().play(target, "success");
    }

    private void info(Player p, String name) {
        Guild g = name == null ? self(p) : plugin.guilds().byName(name);
        if (g == null) { fail(p, "找不到 Guild。"); return; }
        p.sendMessage("§8§m----------------------------");
        p.sendMessage("§bGuild §f" + g.name() + " §7[§f" + g.tag() + "§7]");
        p.sendMessage("§7Level: §f" + g.level() + " §8| §7XP: §f" + g.xp());
        p.sendMessage("§7Members: §f" + g.members().size() + "/" + plugin.maxMembers(g));
        p.sendMessage("§7K/D: §f" + g.kills() + " / " + g.deaths() + " §8(" + String.format("%.2f", g.kd()) + ")");
        p.sendMessage("§7Bank: §f" + plugin.money(g.bank()));
        p.sendMessage("§7Allies: §f" + g.allies().size() + " §8| §7Wars: §f" + g.wars().size());
        p.sendMessage("§8§m----------------------------");
    }

    private void members(Player p) {
        Guild g = self(p); if (g == null) return;
        p.sendMessage("§b「" + g.tag() + "」成員：");
        List<String> out = new ArrayList<>();
        for (var e : g.members().entrySet()) {
            Player online = Bukkit.getPlayer(e.getKey());
            String name = online != null ? online.getName() : e.getKey().toString().substring(0, 8);
            out.add((e.getValue() == Guild.Rank.LEADER ? "§6★" : e.getValue() == Guild.Rank.OFFICER ? "§e◆" : "§7•") + " §f" + name + " §8(" + e.getValue().name().toLowerCase() + ")");
        }
        out.forEach(p::sendMessage);
    }

    private void top(Player p) {
        p.sendMessage("§bGuild 排行：");
        List<Guild> top = plugin.guilds().top();
        for (int i = 0; i < Math.min(10, top.size()); i++) {
            Guild g = top.get(i);
            p.sendMessage("§f#" + (i + 1) + " §b[" + g.tag() + "] §f" + g.name() + " §7K/D " + g.kills() + "/" + g.deaths() + " §8Lv." + g.level());
        }
    }

    private void bank(Player p, String[] a) {
        Guild g = self(p); if (g == null || !plugin.getConfig().getBoolean("bank.enabled", true)) return;
        if (a.length == 1) { p.sendMessage(plugin.msg("Guild 銀行餘額：" + plugin.money(g.bank()))); return; }
        if (plugin.economy() == null || !plugin.economy().available()) { fail(p, "伺服器沒有可用的 Vault Economy。"); return; }
        try {
            double amount = Double.parseDouble(a[1]); if (!Double.isFinite(amount) || amount <= 0) throw new NumberFormatException();
            if (a.length >= 3 && a[2].equalsIgnoreCase("withdraw")) {
                Guild.Rank minimum = Guild.Rank.valueOf(plugin.getConfig().getString("bank.withdraw-rank", "OFFICER").toUpperCase());
                Guild.Rank rank = g.rank(p.getUniqueId());
                if (rank == null || rank.ordinal() > minimum.ordinal()) { fail(p, "你沒有提領權限。"); return; }
                double minWithdraw = plugin.getConfig().getDouble("settings.bank-withdraw-min", 1.0);
                if (amount < minWithdraw) { fail(p, "最低提領金額為 " + plugin.money(minWithdraw) + "。"); return; }
                if (g.bank() < amount) { fail(p, "Guild 銀行餘額不足。"); return; }
                if (!plugin.economy().deposit(p, amount)) { fail(p, "提領失敗。"); return; }
                g.addBank(-amount); plugin.saveAsync(); plugin.sounds().play(p, "bank"); ok(p, "提領 " + plugin.money(amount) + " 成功。", false); return;
            }
            if (!plugin.economy().withdraw(p, amount)) { fail(p, "你的個人餘額不足。"); return; }
            g.addBank(amount); plugin.saveAsync(); plugin.sounds().play(p, "bank"); ok(p, "存入 " + plugin.money(amount) + " 成功。", false);
        } catch (IllegalArgumentException ex) { fail(p, "用法：/guild bank <金額> [withdraw]"); }
    }

    private void relation(Player p, String[] a, boolean ally) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId()) || a.length < 2) return;
        Guild other = plugin.guilds().byName(a[1]); if (other == null || other == g) { fail(p, "找不到目標 Guild。"); return; }
        if (ally) {
            if (g.allies().size() >= plugin.getConfig().getInt("settings.ally-limit", 3) || other.allies().size() >= plugin.getConfig().getInt("settings.ally-limit", 3)) { fail(p, "任一方的盟友上限已滿。"); return; }
            g.allies().add(other.id()); other.allies().add(g.id()); g.enemies().remove(other.id()); other.enemies().remove(g.id());
            announce(g, "§a與 §f" + other.tag() + " §a建立同盟。", null); plugin.saveAsync();
        }
    }
    private void unally(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId()) || a.length < 2) return;
        Guild other = plugin.guilds().byName(a[1]); if (other == null) { fail(p, "找不到 Guild。"); return; }
        g.allies().remove(other.id()); other.allies().remove(g.id()); plugin.saveAsync(); ok(p, "已解除與 " + other.tag() + " 的同盟。", false);
    }
    private void relations(Player p) {
        Guild g = self(p); if (g == null) return;
        p.sendMessage("§b盟友：§f" + names(g.allies()));
        p.sendMessage("§c敵對：§f" + names(g.enemies()));
        p.sendMessage("§4戰爭：§f" + names(g.wars()));
    }
    private String names(java.util.Set<java.util.UUID> ids) { return ids.stream().map(plugin.guilds()::get).filter(x -> x != null).map(x -> x.tag()).toList().toString(); }

    private void startWar(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId()) || a.length < 2) return;
        Guild other = plugin.guilds().byName(a[1]); if (other == null || other == g) { fail(p, "找不到目標 Guild。"); return; }
        if (g.allies().contains(other.id())) { fail(p, "不能向盟友宣戰，請先解除同盟。"); return; }
        if (plugin.guilds().warBetween(g.id(), other.id()) != null) { fail(p, "你們已經在戰爭中。"); return; }
        int maxWars = plugin.getConfig().getInt("settings.max-active-wars", 3);
        if (plugin.countWars(g.id()) >= maxWars) { fail(p, "已達同時戰爭上限。"); return; }
        if (plugin.countWars(other.id()) >= maxWars) { fail(p, "對方 Guild 已達同時戰爭上限，暫時無法宣戰。"); return; }
        long duration = plugin.getConfig().getLong("settings.war-duration-minutes", 60) * 60_000L;
        War war = plugin.guilds().startWar(g, other, duration);
        if (war == null) { fail(p, "開戰失敗。"); return; }
        plugin.saveAsync(); plugin.sounds().play(p, "war");
        announce(g, "§c已向 §f" + other.tag() + " §c宣戰！戰爭時間 §f" + plugin.getConfig().getLong("settings.war-duration-minutes", 60) + " 分鐘", null);
        announce(other, "§4Guild §f" + g.tag() + " §4向你們宣戰！", null);
    }

    private void unwar(Player p, String[] a) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId()) || a.length < 2) return;
        Guild other = plugin.guilds().byName(a[1]); if (other == null) { fail(p, "找不到 Guild。"); return; }
        War war = plugin.guilds().warBetween(g.id(), other.id()); if (war == null) { fail(p, "你們沒有進行中的戰爭。"); return; }
        plugin.guilds().endWar(war); plugin.saveAsync(); ok(p, "已結束與 " + other.tag() + " 的戰爭。", false);
    }
    private void warInfo(Player p) {
        Guild g = self(p); if (g == null) return;
        War war = plugin.guilds().warForGuild(g.id());
        if (war == null) { p.sendMessage(plugin.msg("目前沒有進行中的戰爭。")); return; }
        Guild other = plugin.guilds().get(war.opponent(g.id()));
        long remaining = Math.max(0L, war.endsAt() - System.currentTimeMillis());
        p.sendMessage("§c戰爭：§f" + (other == null ? "?" : other.tag()) + " §7| §f" + war.scoreOf(g.id()) + " - " + war.enemyScoreOf(g.id()) + " §7| 剩餘 " + (remaining / 60_000) + " 分鐘");
    }
    private void forfeit(Player p) {
        Guild g = self(p); if (g == null || !g.isLeader(p.getUniqueId())) return;
        War war = plugin.guilds().warForGuild(g.id()); if (war == null) { fail(p, "沒有戰爭可投降。"); return; }
        plugin.guilds().endWar(war); plugin.saveAsync(); announce(g, "§4Guild 選擇投降，戰爭結束。", null);
    }

    private void admin(Player p, String[] a) {
        if (!p.hasPermission("guildraid.admin")) { fail(p, "你沒有管理員權限。"); return; }
        if (a.length < 3 || !a[1].equalsIgnoreCase("disband")) { fail(p, "用法：/guild admin disband <TAG/名稱>"); return; }
        Guild g = plugin.guilds().byName(a[2]);
        if (g == null) { fail(p, "找不到 Guild。"); return; }
        announce(g, "§4Guild 「" + g.tag() + "」已被管理員強制解散。", null);
        plugin.guilds().remove(g);
        plugin.saveAsync();
        ok(p, "已強制解散 Guild 「" + g.tag() + "」。", false);
    }

    private Guild self(Player p) { Guild g = plugin.guilds().byPlayer(p.getUniqueId()); if (g == null) fail(p, "你目前沒有 Guild。"); return g; }
    private boolean requireManage(Player p, Guild g) { if (!g.canManage(p.getUniqueId())) { fail(p, "只有 Leader / Officer 可以執行此操作。"); return false; } return true; }
    private void help(Player p) { p.sendMessage("§bGuildRaid§7: /guild menu, create, invite, accept, leave, disband, kick, promote, demote, transfer, info, members, top, bank, ally, unally, relations, war, unwar, warinfo, forfeit"); }
    private void fail(Player p, String msg) { p.sendMessage(plugin.msg("§c" + msg)); plugin.sounds().play(p, "error"); }
    private void ok(Player p, String msg) { ok(p, msg, true); }
    private void ok(Player p, String msg, boolean play) { p.sendMessage(plugin.msg("§a" + msg)); if (play) plugin.sounds().play(p, "success"); }
    private void announce(Guild g, String msg, Player except) { for (var id : g.members().keySet()) { Player p = Bukkit.getPlayer(id); if (p != null && p != except) p.sendMessage(plugin.msg(msg)); } }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return java.util.Arrays.stream(subs).filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if (List.of("invite","kick","promote","demote","transfer").contains(sub)) return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
            if (List.of("info","ally","unally","war","unwar").contains(sub)) return plugin.guilds().all().stream().map(Guild::tag).filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("disband")) return List.of("confirm");
        if (args.length == 3 && args[0].equalsIgnoreCase("bank")) return List.of("withdraw");
        if (args.length == 2 && args[0].equalsIgnoreCase("admin")) return List.of("disband");
        if (args.length == 3 && args[0].equalsIgnoreCase("admin") && args[1].equalsIgnoreCase("disband"))
            return plugin.guilds().all().stream().map(Guild::tag).filter(n -> n.toLowerCase().startsWith(args[2].toLowerCase())).toList();
        return List.of();
    }
}
