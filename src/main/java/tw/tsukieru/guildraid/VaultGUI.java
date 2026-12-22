package tw.tsukieru.guildraid;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 公會倉庫：54 格箱子 GUI，前 45 格放物品、最後一行導航（上一頁/頁數/下一頁）。
 * 物品存在 Guild.vaultItems，隨資料庫持久化。
 *
 * 防複製設計：
 * 1. 同公會同一頁共用同一個 Inventory 實例，多人同時開看到的是同一份物品，
 *    不存在各自一份舊快照互相覆寫寫回的問題。
 * 2. 開啟前若玩家正開著其他容器（箱子/另一頁倉庫），先關閉並等 1 tick 才開，
 *    關閉事件會先把舊畫面寫回，避免畫面覆蓋造成物品重現。
 * 3. 同一玩家同時只能有一個倉庫畫面（viewingByPlayer + pendingOpen 擋連點指令）。
 * 4. 每次點擊/拖曳（含 Shift、數字鍵、Q 丟棄、雙擊收集）後 1 tick 以 GUI
 *    內容為準同步寫回（事件當下 GUI 尚未套用點擊，無法同 tick 讀取）並立即
 *    存檔落盤；最後一位觀看者關閉時再寫回一次並釋放共用畫面。
 * 5. 每次操作都重新驗證權限；公會解散/頁數縮減時強制關閉並作廢畫面。
 */
public final class VaultGUI implements Listener {
    public static final int PAGE_SIZE = 45;

    private final GuildRaidPlugin plugin;
    /** 共用畫面：key = guildId:page，同頁所有觀看者共用同一 Inventory。 */
    private final Map<String, VaultHolder> sharedViews = new ConcurrentHashMap<>();
    /** 每位玩家目前開著的倉庫畫面，確保一人同時只有一個。 */
    private final Map<UUID, VaultHolder> viewingByPlayer = new ConcurrentHashMap<>();
    /** 關閉舊容器後等待開啟中的玩家，擋指令連點重複開啟。 */
    private final Set<UUID> pendingOpen = ConcurrentHashMap.newKeySet();

    public VaultGUI(GuildRaidPlugin plugin) { this.plugin = plugin; }

    public static final class VaultHolder implements InventoryHolder {
        final UUID guildId;
        final int page;
        Inventory inventory;
        volatile boolean closed; // 已作廢（解散/頁數縮減），不再寫回
        VaultHolder(UUID guildId, int page) { this.guildId = guildId; this.page = page; }
        @Override public Inventory getInventory() { return inventory; }
        String key() { return guildId + ":" + page; }
    }

    /** 倉庫頁數由公會等級決定（level.yml warehouse-pages）。 */
    public int pages(Guild g) {
        return Math.max(1, g.levelDef().warehousePages());
    }

    public void open(Player p, Guild g, int page) {
        if (!plugin.getConfig().getBoolean("warehouse.enabled", true)) {
            p.sendMessage(plugin.msg("§c公會倉庫目前未啟用。"));
            plugin.sounds().play(p, "error");
            return;
        }
        if (!g.canUseVault(p.getUniqueId())) {
            p.sendMessage(plugin.msg("§c你沒有倉庫存取權限（需" + Theme.rankName(g.vaultRank()) + "以上）。"));
            plugin.sounds().play(p, "error");
            return;
        }
        int clamped = Math.max(0, Math.min(page, pages(g) - 1));
        VaultHolder current = viewingByPlayer.get(p.getUniqueId());
        if (current != null && !current.closed && current.guildId.equals(g.id()) && current.page == clamped) {
            return; // 已經開著同一頁，不重複開啟
        }
        // 正開著其他容器（實體箱子、另一頁倉庫等）：先關閉，等寫回完成再開
        boolean containerOpen = p.getOpenInventory().getType() != InventoryType.CRAFTING;
        if (containerOpen || current != null) {
            if (!pendingOpen.add(p.getUniqueId())) return; // 已在開啟流程中，擋連點
            p.closeInventory();
            plugin.scheduler().entityDelay(p, 1L, () -> {
                pendingOpen.remove(p.getUniqueId());
                if (p.isOnline()) openInternal(p, g, clamped);
            });
            return;
        }
        openInternal(p, g, clamped);
    }

    private void openInternal(Player p, Guild g, int page) {
        // 延遲期間狀態可能已變，重新驗證
        if (plugin.guilds().get(g.id()) != g || !g.canUseVault(p.getUniqueId())) return;
        int clamped = Math.max(0, Math.min(page, pages(g) - 1));
        evictOutOfRangePages(g);
        g.ensureVaultSize(pages(g) * PAGE_SIZE);
        VaultHolder holder = sharedViews.computeIfAbsent(g.id() + ":" + clamped, key -> {
            VaultHolder created = new VaultHolder(g.id(), clamped);
            Inventory inv = Bukkit.createInventory(created, 54,
                    LegacyComponentSerializer.legacySection().deserialize(
                            "§8[§6公會倉庫§8] §f" + g.displayName() + " §8- §7第 " + (clamped + 1) + "/" + pages(g) + " 頁"));
            created.inventory = inv;
            fill(created, g);
            return created;
        });
        viewingByPlayer.put(p.getUniqueId(), holder);
        if (p.openInventory(holder.inventory) == null) {
            // 被其他插件取消開啟：清掉登記，沒人看就釋放共用畫面
            viewingByPlayer.remove(p.getUniqueId(), holder);
            releaseIfEmpty(holder);
            return;
        }
        plugin.sounds().play(p, "open");
    }

    private void fill(VaultHolder holder, Guild g) {
        Inventory inv = holder.inventory;
        ItemStack[] items = g.vaultItems();
        int base = holder.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            int slot = base + i;
            inv.setItem(i, slot < items.length && items[slot] != null ? items[slot].clone() : null);
        }
        for (int i = PAGE_SIZE; i < 54; i++) {
            boolean accent = i == 46 || i == 48 || i == 50 || i == 52;
            inv.setItem(i, named(accent ? Material.RED_STAINED_GLASS_PANE : Material.BLACK_STAINED_GLASS_PANE, "§8◆"));
        }
        inv.setItem(45, holder.page > 0
                ? named(Material.ARROW, "§6◆ §f上一頁")
                : named(Material.GRAY_DYE, "§8◆ §7已是第一頁"));
        var nextDef = g.isMaxLevel() ? null : LevelConfig.current().def(g.level() + 1);
        inv.setItem(47, named(Material.CHEST, "§6◆ §f公會倉庫 §8[§c" + g.displayTag() + "§8]",
                "§7等級 §fLv." + g.level() + " §8| §7頁數 §f" + pages(g) + " §7頁（§f" + pages(g) * PAGE_SIZE + " §7格）",
                nextDef == null ? "§6★ §7已達最高等級"
                        : "§7升至 §fLv." + nextDef.level() + " §7可擴充至 §f" + nextDef.warehousePages() + " §7頁"));
        inv.setItem(49, named(Material.BOOK, "§6★ §f第 " + (holder.page + 1) + " / " + pages(g) + " 頁",
                "§7公會倉庫共 §f" + pages(g) + " §7頁", "§7物品會自動保存"));
        inv.setItem(53, holder.page < pages(g) - 1
                ? named(Material.ARROW, "§6◆ §f下一頁")
                : named(Material.GRAY_DYE, "§8◆ §7已是最後一頁"));
    }

    private ItemStack named(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            var legacy = LegacyComponentSerializer.legacySection();
            meta.displayName(legacy.deserialize(name));
            if (lore.length > 0) meta.lore(java.util.Arrays.stream(lore).map(legacy::deserialize).toList());
            item.setItemMeta(meta);
        }
        return item;
    }

    /** 以 GUI 內容為準寫回公會倉庫並存檔。共用畫面保證寫回的永遠是最新內容。 */
    private void sync(VaultHolder holder) {
        if (holder.closed) return;
        Guild g = plugin.guilds().get(holder.guildId);
        if (g == null) return;
        g.bankLock().lock(); // 與存檔快照/銀行共用 per-guild 鎖，避免複製時競態
        try {
            // 超出目前頁數的舊頁面也要完整寫回，不遺失物品
            g.ensureVaultSize(Math.max(pages(g), holder.page + 1) * PAGE_SIZE);
            ItemStack[] items = g.vaultItems();
            int base = holder.page * PAGE_SIZE;
            for (int i = 0; i < PAGE_SIZE; i++) {
                ItemStack stack = holder.inventory.getItem(i);
                if (base + i < items.length) items[base + i] = stack == null || stack.getType().isAir() ? null : stack.clone();
            }
        } finally { g.bankLock().unlock(); }
        plugin.saveUrgent(); // 倉庫異動立即落盤（點擊後 1 tick 同步 + 立即存檔，不再等 20 tick）
    }

    private void scheduleSync(Player p, VaultHolder holder) {
        plugin.scheduler().entityDelay(p, 1L, () -> {
            if (!holder.closed && sharedViews.get(holder.key()) == holder) sync(holder);
        });
    }

    /** 沒人觀看時釋放共用畫面（呼叫端負責先 sync）。 */
    private void releaseIfEmpty(VaultHolder holder) {
        boolean anyViewer = holder.inventory.getViewers().stream()
                .anyMatch(v -> v instanceof Player);
        if (!anyViewer) sharedViews.remove(holder.key(), holder);
    }

    /** 等級/設定變更導致頁數縮減時，作廢並關閉超出範圍的畫面（物品保留在資料中）。 */
    private void evictOutOfRangePages(Guild g) {
        for (VaultHolder holder : new ArrayList<>(sharedViews.values())) {
            if (!holder.guildId.equals(g.id()) || holder.page < pages(g)) continue;
            sync(holder); // 逐出前先同步寫回，避免物品遺失/回滾
            holder.closed = true;
            sharedViews.remove(holder.key(), holder);
            for (var viewer : new ArrayList<>(holder.inventory.getViewers())) {
                if (viewer instanceof Player p) plugin.scheduler().entity(p, p::closeInventory);
            }
        }
    }

    private boolean invalid(Player p, VaultHolder holder) {
        Guild g = plugin.guilds().get(holder.guildId);
        return holder.closed || g == null || !g.canUseVault(p.getUniqueId())
                || holder.page < 0 || holder.page >= pages(g) // 頁數範圍檢查
                || viewingByPlayer.get(p.getUniqueId()) != holder;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof VaultHolder holder)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (invalid(p, holder)) {
            e.setCancelled(true);
            sync(holder); // 逐出/關閉前先同步（頁數超範圍/權限變更也不遺失物品）
            p.closeInventory();
            return;
        }
        // 雙擊收集（COLLECT_TO_CURSOR）會跨容器掃物品，取消防複製/掃走導航物品
        if (e.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            e.setCancelled(true);
            return;
        }
        Guild g = plugin.guilds().get(holder.guildId);
        int raw = e.getRawSlot();
        if (raw >= PAGE_SIZE && raw < 54) {
            e.setCancelled(true);
            plugin.sounds().play(p, "click");
            sync(holder); // 換頁前先寫回本頁
            if (raw == 45 && holder.page > 0) open(p, g, holder.page - 1);
            else if (raw == 53 && holder.page < pages(g) - 1) open(p, g, holder.page + 1);
            return;
        }
        // 物品區與玩家背包正常操作（Shift/數字鍵/Q/雙擊收集皆走此事件），下一 tick 同步
        scheduleSync(p, holder);
    }

    @EventHandler
    public void onCreativeClick(InventoryCreativeEvent e) {
        // 創造模式中鍵複製不進倉庫，避免複製物品灌入
        if (e.getInventory().getHolder() instanceof VaultHolder) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getInventory().getHolder() instanceof VaultHolder holder)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (invalid(p, holder)) {
            e.setCancelled(true);
            sync(holder);
            p.closeInventory();
            return;
        }
        for (int raw : e.getRawSlots()) {
            if (raw >= PAGE_SIZE && raw < 54) { e.setCancelled(true); return; }
        }
        scheduleSync(p, holder);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof VaultHolder holder)) return;
        if (e.getPlayer() instanceof Player p) viewingByPlayer.remove(p.getUniqueId(), holder);
        boolean othersViewing = holder.inventory.getViewers().stream()
                .anyMatch(v -> v instanceof Player other && !other.getUniqueId().equals(e.getPlayer().getUniqueId()));
        if (!othersViewing) {
            sync(holder); // 最後一位觀看者關閉：以 GUI 內容為準寫回一次
            sharedViews.remove(holder.key(), holder);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        VaultHolder holder = viewingByPlayer.remove(e.getPlayer().getUniqueId());
        pendingOpen.remove(e.getPlayer().getUniqueId());
        if (holder != null && !holder.closed) {
            sync(holder); // 離線前先同步，避免最後操作遺失
            boolean othersViewing = holder.inventory.getViewers().stream()
                    .anyMatch(v -> v instanceof Player other
                            && !other.getUniqueId().equals(e.getPlayer().getUniqueId()));
            if (!othersViewing) sharedViews.remove(holder.key(), holder);
        }
    }

    /** 公會解散時作廢並關閉所有倉庫畫面。 */
    public void closeAll(UUID guildId) {
        for (VaultHolder holder : new ArrayList<>(sharedViews.values())) {
            if (!holder.guildId.equals(guildId)) continue;
            holder.closed = true;
            sharedViews.remove(holder.key(), holder);
            for (var viewer : new ArrayList<>(holder.inventory.getViewers())) {
                if (viewer instanceof Player p) plugin.scheduler().entity(p, p::closeInventory);
            }
        }
    }
}
