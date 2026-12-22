package tw.tsukieru.guildraid;

import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

public final class SoundService {
    private final GuildRaidPlugin plugin;
    public SoundService(GuildRaidPlugin plugin) { this.plugin = plugin; }

    public void play(Player player, String key) {
        float pitch = switch (key) {
            case "success", "level-up" -> 1.2f;
            case "error", "leave" -> 0.8f;
            case "war" -> 0.9f;
            default -> 1.0f;
        };
        play(player, key, pitch);
    }

    private void play(Player player, String key, float pitch) {
        if (!plugin.getConfig().getBoolean("ui.sound-feedback", true)) return;
        String name = plugin.getConfig().getString("sounds." + key, "UI_BUTTON_CLICK");
        Sound sound = Registry.SOUNDS.stream()
                .filter(candidate -> Registry.SOUNDS.getKey(candidate).getKey().replace('.', '_').equalsIgnoreCase(name))
                .findFirst().orElse(null);
        if (sound != null) player.playSound(player.getLocation(), sound, 0.8f, pitch);
    }

    /** 升級音效：三連上升音，質感拉滿。 */
    public void playLevelUp(Player player) {
        play(player, "level-up", 0.9f);
        plugin.scheduler().entityDelay(player, 4L, () -> play(player, "level-up", 1.1f));
        plugin.scheduler().entityDelay(player, 8L, () -> play(player, "level-up", 1.35f));
    }
}
