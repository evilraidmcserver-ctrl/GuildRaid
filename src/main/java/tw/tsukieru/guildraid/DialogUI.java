package tw.tsukieru.guildraid;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.connection.PlayerGameConnection;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.ArrayList;
import java.util.List;

public final class DialogUI implements Listener {
    private final GuildRaidPlugin plugin;
    public DialogUI(GuildRaidPlugin plugin) { this.plugin = plugin; }

    public void show(Player p) { showMain(p); }

    public void showMain(Player p) {
        Guild g = plugin.guilds().byPlayer(p.getUniqueId());
        if (g == null) {
            open(p, "GuildRaid", Component.text("建立或加入一支 Guild，開始累積你的 Raid Score。\n\n⚔ PvP 擊殺  •  💰 Guild Bank  •  ☠ Guild War"),
                    List.of(button("建立 Guild", "create"), button("接受邀請", "accept"), button("Guild Top", "top")));
            return;
        }
        String body = "§8━━━━━━━━━━━━━━━━━━━━\n" +
                "§b§l" + g.name() + " §7[§f" + g.tag() + "§7]\n" +
                "§7Lv.§f" + g.level() + " §8• §7XP §f" + g.xp() + " §8(距離升級 §f" + g.xpToNextLevel() + "§8)\n" +
                "§7Members §f" + g.members().size() + "/" + plugin.maxMembers(g) + " §8• §7Raid Score §f" + g.raidScore() + "\n" +
                "§7K/D §f" + String.format("%.2f", g.kd()) + " §8• §7War §f" + g.warWins() + "§8W / §f" + g.warLosses() + "§8L\n" +
                "§7Bank §f" + plugin.money(g.bank()) + "\n§8━━━━━━━━━━━━━━━━━━━━";
        open(p, "☠ " + g.tag() + " • Guild Dashboard", Component.text(body), List.of(
                button("📊 Overview", "overview"), button("👥 Members", "members"),
                button("⚔ War", "war"), button("🤝 Diplomacy", "relations"),
                button("💰 Bank", "bank"), button("🏆 Guild Top", "top"),
                button("🔄 Refresh", "refresh")
        ));
        plugin.sounds().play(p, "open");
    }

    private void open(Player p, String title, Component body, List<ActionButton> actions) {
        Dialog d = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text(title))
                        .canCloseWithEscape(true)
                        .body(List.of(io.papermc.paper.registry.data.dialog.body.DialogBody.plainMessage(body)))
                        .build())
                .type(DialogType.multiAction(actions, null, 2)));
        p.showDialog(d);
    }

    private ActionButton button(String label, String id) {
        return ActionButton.builder(Component.text(label))
                .tooltip(Component.text("GuildRaid • " + id))
                .action(DialogAction.customClick(Key.key("guildraid", id), null))
                .build();
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent e) {
        if (!e.getIdentifier().namespace().equals("guildraid")) return;
        if (!(e.getCommonConnection() instanceof PlayerGameConnection c)) return;
        Player p = c.getPlayer(); String action = e.getIdentifier().value();
        plugin.scheduler().entity(p, () -> handle(p, action));
    }

    private void handle(Player p, String a) {
        plugin.sounds().play(p, "click");
        switch (a) {
            case "create" -> { p.closeDialog(); p.sendMessage(plugin.msg("請使用 §f/guild create <名稱> <TAG> §r建立 Guild。")); }
            case "accept" -> { p.closeDialog(); p.performCommand("guild accept"); }
            case "top" -> { p.closeDialog(); p.performCommand("guild top"); }
            case "overview", "refresh" -> showMain(p);
            case "members" -> { p.closeDialog(); p.performCommand("guild members"); }
            case "war" -> { p.closeDialog(); p.performCommand("guild warinfo"); }
            case "relations" -> { p.closeDialog(); p.performCommand("guild relations"); }
            case "bank" -> { p.closeDialog(); p.performCommand("guild bank"); }
        }
    }
}
