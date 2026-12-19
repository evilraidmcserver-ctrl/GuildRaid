package tw.tsukieru.guildraid;

import java.io.File;
import java.util.concurrent.CompletableFuture;

/** Database-backed persistence. Supports SQLite and MySQL/MariaDB only. */
public final class GuildStorage implements AutoCloseable {
    private final GuildRaidPlugin plugin;
    private final GuildManager manager;
    private final DatabaseProvider database;

    public GuildStorage(GuildRaidPlugin plugin, GuildManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.database = DatabaseProvider.create(plugin, manager);
    }

    public void load() {
        try {
            database.connect();
            database.createTables();
            database.load(manager);
            plugin.getLogger().info("Loaded GuildRaid data from " + database.type() + ".");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize " + database.type() + " database", e);
        }
    }

    public CompletableFuture<Void> saveAsync() {
        return CompletableFuture.runAsync(() -> {
            try { database.save(manager); }
            catch (Exception e) { plugin.getLogger().severe("Failed to save GuildRaid data: " + e.getMessage()); }
        });
    }

    public void saveBlocking() {
        try { database.save(manager); }
        catch (Exception e) { plugin.getLogger().severe("Failed to save GuildRaid data: " + e.getMessage()); }
    }

    public String type() { return database.type(); }
    @Override public void close() { database.close(); }
}
