package tw.tsukieru.guildraid;

import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class SoundService {
    private final GuildRaidPlugin plugin;
    public SoundService(GuildRaidPlugin plugin) { this.plugin = plugin; }
    public void play(Player player, String key) {
        if (!plugin.getConfig().getBoolean("ui.sound-feedback", true)) return;
        String name = plugin.getConfig().getString("sounds." + key, "UI_BUTTON_CLICK");
        try {
            Sound sound = Sound.valueOf(name);
            player.playSound(player.getLocation(), sound, 0.8f, 1.0f);
        } catch (IllegalArgumentException ignored) { }
    }
}
