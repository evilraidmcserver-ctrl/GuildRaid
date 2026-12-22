package tw.tsukieru.guildraid;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Database-backed persistence. Supports SQLite and MySQL/MariaDB only.
 *
 * 安全設計：
 * 1. loadedSuccessfully 旗標：載入未完整成功前禁止任何存檔，
 *    避免載入失敗後 onDisable 用空資料覆寫資料庫。
 * 2. 存檔序列化：單執行緒 executor 依序寫入；快照在主/全域執行緒
 *    深複製後才交給 executor，背景執行緒不碰活物件。
 * 3. onDisable（saveBlocking + close）等待佇列存檔全部完成才關閉連線。
 */
public final class GuildStorage implements AutoCloseable {
    private final GuildRaidPlugin plugin;
    private final GuildManager manager;
    private final DatabaseProvider database;
    private volatile boolean loadedSuccessfully = false;
    private final ExecutorService saveExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GuildRaid-Save");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean snapshotScheduled = new AtomicBoolean(false);
    private final AtomicBoolean saveDirty = new AtomicBoolean(false);
    /** 全表存檔進行中：期間的新存檔請求只標 dirty，寫完再補存一次最新快照，不排隊堆積。 */
    private final AtomicBoolean saveInFlight = new AtomicBoolean(false);
    private volatile boolean closed = false;

    public GuildStorage(GuildRaidPlugin plugin, GuildManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.database = DatabaseProvider.create(plugin, manager);
    }

    public void load() {
        loadedSuccessfully = false;
        try {
            database.connect();
            database.createTables();
            database.load(manager);
            loadedSuccessfully = true; // 完整載入成功後才允許存檔
            plugin.getLogger().info("Loaded GuildRaid data from " + database.type() + ".");
        } catch (Throwable e) {
            loadedSuccessfully = false;
            throw new IllegalStateException("Failed to initialize " + database.type() + " database", e);
        }
    }

    /**
     * 非同步存檔：先切到主/全域執行緒深複製快照，再丟單執行緒 executor 序列化寫入。
     * 多次呼叫會合併（dirty 旗標保證最後狀態一定會被存到）。
     */
    public CompletableFuture<Void> saveAsync() {
        if (!loadedSuccessfully || closed) return CompletableFuture.completedFuture(null);
        if (!snapshotScheduled.compareAndSet(false, true)) {
            saveDirty.set(true);
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        try {
            plugin.scheduler().global(() -> {
                snapshotScheduled.set(false);
                GuildManager snapshot;
                try {
                    snapshot = manager.snapshot(); // 主/全域執行緒深複製
                } catch (Throwable e) {
                    plugin.getLogger().severe("Failed to snapshot GuildRaid data: " + e);
                    done.complete(null);
                    if (saveDirty.getAndSet(false)) saveAsync();
                    return;
                }
                if (!saveInFlight.compareAndSet(false, true)) {
                    // 已有存檔在寫：標 dirty，寫完後補存最新狀態（快照稍後重取）
                    saveDirty.set(true);
                    done.complete(null);
                    return;
                }
                submitSave(snapshot).whenComplete((v, err) -> {
                    saveInFlight.set(false);
                    done.complete(null);
                    if (!closed && saveDirty.getAndSet(false)) saveAsync();
                });
            });
        } catch (Throwable e) {
            // 排程失敗（例如關服中）：直接在呼叫執行緒取快照送出，仍走序列化 executor
            snapshotScheduled.set(false);
            submitSave(manager.snapshot()).whenComplete((v, err) -> done.complete(null));
        }
        return done;
    }

    private CompletableFuture<Void> submitSave(GuildManager snapshot) {
        if (!loadedSuccessfully) return CompletableFuture.completedFuture(null);
        try {
            return CompletableFuture.runAsync(() -> {
                try { database.save(snapshot); }
                catch (Throwable e) { plugin.getLogger().severe("Failed to save GuildRaid data: " + e); }
            }, saveExecutor);
        } catch (Throwable e) { // executor 已關閉等
            plugin.getLogger().severe("Failed to queue GuildRaid save: " + e);
            return CompletableFuture.completedFuture(null);
        }
    }

    /**
     * 阻塞存檔（onDisable 用）：在呼叫（主）執行緒取快照，
     * 排入同一序列化 executor 並等待完成，確保不與先前非同步存檔交錯。
     * 載入未成功時禁止存檔（保護資料庫不被空資料覆寫）。
     */
    public void saveBlocking() {
        closed = true; // 關服存檔後不再接受非同步補存，避免與 close() 競態
        if (!loadedSuccessfully) {
            plugin.getLogger().severe("GuildRaid 資料未完整載入，跳過存檔以保護資料庫。");
            return;
        }
        GuildManager snapshot = manager.snapshot();
        try {
            submitSave(snapshot).get(30, TimeUnit.SECONDS);
        } catch (Throwable e) {
            plugin.getLogger().severe("Failed to save GuildRaid data on disable: " + e);
        }
    }

    public String type() { return database.type(); }

    /** 等待佇列中存檔全部完成後才關閉資料庫連線。 */
    @Override public void close() {
        closed = true;
        saveExecutor.shutdown();
        try {
            if (!saveExecutor.awaitTermination(30, TimeUnit.SECONDS)) {
                plugin.getLogger().severe("GuildRaid 存檔佇列逾時未完成，強制關閉。");
                saveExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            saveExecutor.shutdownNow();
        }
        database.close();
    }
}
