package tw.tsukieru.guildraid;

import org.bukkit.Location;
import org.bukkit.entity.Player;

public final class FoliaScheduler {
    private final GuildRaidPlugin plugin;
    public FoliaScheduler(GuildRaidPlugin plugin) { this.plugin = plugin; }
    public void global(Runnable task) { plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> task.run()); }
    public void delayGlobal(long ticks, Runnable task) { plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, t -> task.run(), ticks); }
    public void entity(Player p, Runnable task) { p.getScheduler().run(plugin, t -> task.run(), null); }
    public void entityDelay(Player p, long ticks, Runnable task) { p.getScheduler().runDelayed(plugin, t -> task.run(), null, ticks); }
    public void region(Location location, Runnable task) { plugin.getServer().getRegionScheduler().run(plugin, location, t -> task.run()); }
}
