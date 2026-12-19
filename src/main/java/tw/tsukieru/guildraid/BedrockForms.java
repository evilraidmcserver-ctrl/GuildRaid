package tw.tsukieru.guildraid;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.floodgate.api.FloodgateApi;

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
        SimpleForm.Builder f = SimpleForm.builder().title(g == null ? "GuildRaid" : "☠ " + g.tag() + " • Guild");
        if (g == null) {
            f.content("你的 Guild 戰旅從這裡開始。\n\n⚔ PvP / War\n💰 Guild Bank\n🏆 Guild Top")
                    .button("建立 Guild").button("接受邀請").button("Guild Top");
        } else {
            f.content("Lv." + g.level() + "  •  " + g.members().size() + "/" + plugin.maxMembers(g) + " 人\n" +
                    "K/D " + String.format("%.2f", g.kd()) + "  •  Raid Score " + g.raidScore() + "\n" +
                    "War " + g.warWins() + "W / " + g.warLosses() + "L\n" +
                    "Bank " + plugin.money(g.bank()));
            f.button("📊 Overview").button("👥 Members").button("⚔ War").button("🤝 Diplomacy").button("💰 Bank").button("🏆 Guild Top").button("🔄 Refresh");
        }
        f.closedOrInvalidResultHandler(r -> plugin.sounds().play(p, "click"));
        f.validResultHandler(r -> plugin.scheduler().entity(p, () -> clickMain(p, g, r.clickedButtonId())));
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f.build());
        plugin.sounds().play(p, "open");
    }

    private void clickMain(Player p, Guild g, int i) {
        plugin.sounds().play(p, "click");
        if (g == null) {
            if (i == 0) p.sendMessage(plugin.msg("§f/guild create <名稱> <TAG>"));
            else if (i == 1) p.performCommand("guild accept");
            else if (i == 2) p.performCommand("guild top");
            return;
        }
        switch (i) {
            case 0 -> showOverview(p);
            case 1 -> { p.performCommand("guild members"); }
            case 2 -> showWar(p);
            case 3 -> showRelations(p);
            case 4 -> { p.performCommand("guild bank"); }
            case 5 -> { p.performCommand("guild top"); }
            default -> showMain(p);
        }
    }

    private void showOverview(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId()); if (g == null) return;
        SimpleForm form = SimpleForm.builder().title("📊 Guild Overview").content(
                g.name() + " [" + g.tag() + "]\nLv." + g.level() + " • XP " + g.xp() + "\n" +
                        "Kills " + g.kills() + " / Deaths " + g.deaths() + "\n" +
                        "K/D " + String.format("%.2f", g.kd()) + "\n" +
                        "War " + g.warWins() + "W / " + g.warLosses() + "L\n" +
                        "Raid Score " + g.raidScore())
                .button("返回 Guild")
                .validResultHandler(r -> showMain(p))
                .build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), form);
    }

    private void showWar(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId()); if (g == null) return;
        War w = plugin.guilds().warForGuild(g.id());
        String content = w == null ? "目前沒有進行中的 War。\n\n使用 /guild war <TAG> 向其他 Guild 宣戰。" :
                "對手：" + (plugin.guilds().get(w.opponent(g.id())) == null ? "?" : plugin.guilds().get(w.opponent(g.id())).tag()) +
                "\n\nScore: " + w.scoreOf(g.id()) + " - " + w.enemyScoreOf(g.id()) +
                "\n剩餘：" + Math.max(0, (w.endsAt() - System.currentTimeMillis()) / 60000) + " 分鐘";
        SimpleForm f = SimpleForm.builder().title("⚔ Guild War").content(content).button("返回 Guild").validResultHandler(r -> showMain(p)).build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }

    private void showRelations(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId()); if (g == null) return;
        String allies = g.allies().stream().map(plugin.guilds()::get).filter(x -> x != null).map(Guild::tag).toList().toString();
        String enemies = g.enemies().stream().map(plugin.guilds()::get).filter(x -> x != null).map(Guild::tag).toList().toString();
        SimpleForm f = SimpleForm.builder().title("🤝 Diplomacy").content("盟友\n" + allies + "\n\n敵對\n" + enemies).button("返回 Guild").validResultHandler(r -> showMain(p)).build();
        FloodgateApi.getInstance().sendForm(p.getUniqueId(), f);
    }
}
