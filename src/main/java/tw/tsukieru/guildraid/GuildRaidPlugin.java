package tw.tsukieru.guildraid;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class GuildRaidPlugin extends JavaPlugin implements Listener {
    private GuildManager guilds;
    private GuildStorage storage;
    private FoliaScheduler scheduler;
    private SoundService sounds;
    private EconomyService economy;
    private BedrockForms forms;
    private DialogUI dialog;
    private final AtomicBoolean saveQueued = new AtomicBoolean(false);

    @Override public void onEnable() {
        saveDefaultConfig();
        guilds = new GuildManager();
        scheduler = new FoliaScheduler(this);
        sounds = new SoundService(this);
        storage = new GuildStorage(this, guilds);
        economy = new EconomyService(this);
        forms = new BedrockForms(this);
        dialog = new DialogUI(this);

        storage.load();
        cleanupExpiredWars();

        GuildCommand command = new GuildCommand(this);
        var pluginCommand = getCommand("guild");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(dialog, this);

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new GuildExpansion(this).register();
            getLogger().info("PlaceholderAPI expansion registered.");
        }

        scheduleWarWatcher();
        getLogger().info("GuildRaid 2.0.0 enabled for Paper/Folia 26.2 using " + storage.type() + ".");
    }

    @Override public void onDisable() {
        if (storage != null) { storage.saveBlocking(); storage.close(); }
    }

    private void scheduleWarWatcher() {
        scheduler.delayGlobal(20L, () -> {
            cleanupExpiredWars();
            scheduleWarWatcher();
        });
    }

    private void cleanupExpiredWars() {
        long now = System.currentTimeMillis();
        for (War war : guilds.activeWars()) {
            if (war.active() && war.endsAt() <= now) {
                Guild a = guilds.get(war.first());
                Guild b = guilds.get(war.second());
                guilds.endWar(war);
                if (a != null) notifyGuild(a, "§c與 §f" + (b == null ? "?" : b.tag()) + " §c的戰爭已結束。", "war");
                if (b != null) notifyGuild(b, "§c與 §f" + (a == null ? "?" : a.tag()) + " §c的戰爭已結束。", "war");
                queueSave();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFriendlyFire(EntityDamageByEntityEvent event) {
        if (!event.getEntity().getType().isAlive() || !(event.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        if (event.getDamager() instanceof Player p) attacker = p;
        else if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player p) attacker = p;
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) return;
        Guild a = guilds.byPlayer(attacker.getUniqueId());
        Guild v = guilds.byPlayer(victim.getUniqueId());
        if (a != null && a == v && !getConfig().getBoolean("settings.friendly-fire", false)) {
            event.setCancelled(true);
            sounds.play(attacker, "error");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Guild victimGuild = guilds.byPlayer(victim.getUniqueId());
        if (victimGuild != null && getConfig().getBoolean("settings.death-stat-enabled", true)) {
            victimGuild.addDeath();
            queueSave();
        }

        Player killer = victim.getKiller();
        if (killer == null) return;
        Guild killerGuild = guilds.byPlayer(killer.getUniqueId());
        if (killerGuild == null || victimGuild == null || killerGuild == victimGuild) return;

        killerGuild.addKill();
        long xp = getConfig().getLong("settings.xp-per-kill", 25);
        boolean leveled = killerGuild.addXp(xp);
        sounds.play(killer, "kill");

        War war = guilds.warBetween(killerGuild.id(), victimGuild.id());
        if (war != null) {
            war.score(killerGuild.id(), getConfig().getInt("settings.war-kill-point", 1));
            killerGuild.addXp(getConfig().getLong("settings.xp-per-war-kill", 50));
            notifyGuild(killerGuild, "§c⚔ §f" + killer.getName() + " §c擊殺了 §f" + victim.getName() + " §c(+" + getConfig().getInt("settings.war-kill-point", 1) + " War Point)", "kill");
            notifyGuild(victimGuild, "§4⚔ §f" + victim.getName() + " §4被 §f" + killer.getName() + " §4擊殺。", "kill");
            if (war.scoreOf(killerGuild.id()) >= getConfig().getInt("settings.war-win-points", 50)) {
                Guild opponent = guilds.get(war.opponent(killerGuild.id()));
                guilds.endWar(war);
                notifyGuild(killerGuild, "§6War 勝利！ §f" + (opponent == null ? "?" : opponent.tag()) + " §6已被擊敗。", "war");
                if (opponent != null) notifyGuild(opponent, "§4War 失敗。 §f" + killerGuild.tag() + " §4取得勝利。", "war");
            }
        } else {
            notifyGuild(killerGuild, "§a⚔ §f" + killer.getName() + " §a擊殺了 §f" + victim.getName() + " §7(Win +" + xp + " XP)", "kill");
        }
        if (leveled) {
            sounds.play(killer, "level-up");
            notifyGuild(killerGuild, "§e★ §fGuild 等級提升至 §6Lv." + killerGuild.level() + "§f！", "level-up");
        }
        queueSave();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Guild g = guilds.byPlayer(p.getUniqueId());
        if (g != null) scheduler.entity(p, () -> p.sendMessage(msg("你目前在 Guild 「" + g.tag() + "」 Lv." + g.level() + "，輸入 /guild menu 開啟面板。")));
    }

    public int maxMembers(Guild g) {
        return g.maxMembers(getConfig().getInt("settings.max-members-base", 8), getConfig().getInt("settings.max-members-per-level", 2));
    }
    public int countWars(UUID guildId) {
        return (int) guilds.activeWars().stream().filter(w -> w.active() && w.contains(guildId)).count();
    }
    public GuildManager guilds() { return guilds; }
    public FoliaScheduler scheduler() { return scheduler; }
    public SoundService sounds() { return sounds; }
    public BedrockForms forms() { return forms; }
    public EconomyService economy() { return economy; }
    public void saveAsync() { queueSave(); }

    private void queueSave() {
        if (!saveQueued.compareAndSet(false, true)) return;
        scheduler.delayGlobal(20L, () -> {
            saveQueued.set(false);
            storage.saveAsync();
        });
    }

    public String money(double amount) {
        if (economy != null && economy.available()) return economy.getCurrency(amount);
        return String.format("%.2f", amount);
    }

    public String msg(String text) {
        return getConfig().getString("messages.prefix", "") + text;
    }

    public void notifyGuild(Guild guild, String message, String soundKey) {
        for (UUID id : guild.members().keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            scheduler.entity(p, () -> {
                p.sendMessage(msg(message));
                if (soundKey != null) sounds.play(p, soundKey);
            });
        }
    }

    public void ui(Player p) {
        if (getConfig().getBoolean("ui.use-bedrock-forms", true) && forms.isBedrock(p)) {
            forms.showMain(p);
            return;
        }
        if (getConfig().getBoolean("ui.use-dialog", true)) {
            dialog.show(p);
            return;
        }
        p.sendMessage(msg("請使用 /guild info。"));
    }

    public static final class GuildExpansion extends PlaceholderExpansion {
        private final GuildRaidPlugin plugin;
        public GuildExpansion(GuildRaidPlugin plugin) { this.plugin = plugin; }
        @Override public String getIdentifier() { return "guildraid"; }
        @Override public String getAuthor() { return "Tsukieru"; }
        @Override public String getVersion() { return plugin.getDescription().getVersion(); }
        @Override public boolean persist() { return true; }
        @Override public String onRequest(OfflinePlayer player, String params) {
            if (player == null) return "";
            Guild g = plugin.guilds().byPlayer(player.getUniqueId());
            if (g == null) return switch (params.toLowerCase()) {
                case "name" -> ""; case "tag" -> ""; case "level" -> "0"; case "kills" -> "0"; case "deaths" -> "0"; case "kd" -> "0.00"; case "members" -> "0"; case "xp" -> "0"; case "bank" -> "0.00"; case "raid_score" -> "0"; case "war_wins" -> "0"; case "war_losses" -> "0"; default -> null;
            };
            return switch (params.toLowerCase()) {
                case "name" -> g.name(); case "tag" -> g.tag(); case "level" -> String.valueOf(g.level()); case "kills" -> String.valueOf(g.kills());
                case "deaths" -> String.valueOf(g.deaths()); case "kd" -> String.format("%.2f", g.kd()); case "members" -> String.valueOf(g.members().size()); case "xp" -> String.valueOf(g.xp()); case "bank" -> String.format("%.2f", g.bank()); case "raid_score" -> String.valueOf(g.raidScore()); case "war_wins" -> String.valueOf(g.warWins()); case "war_losses" -> String.valueOf(g.warLosses()); default -> null;
            };
        }
    }
}
