package tw.tsukieru.guildraid;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 公會倉庫：54 格箱子 GUI，前 45 格放物品、最後一行導航（上一頁/頁數/下一頁/返回）。
 * 物品存在 Guild.vaultItems，隨資料庫持久化；同公會多人開啟時同步刷新。
 */
public final class VaultGUI implements Listener {
    public static final int PAGE_SIZE = 45;

    private final GuildRaidPlugin plugin;
    private final Set<VaultHolder> openViews = ConcurrentHashMap.newKeySet();

    public VaultGUI(GuildRaidPlugin plugin) { this.plugin = plugin; }

    public static final class VaultHolder implements InventoryHolder {
        final UUID guildId;
        int page;
        Inventory inventory;
        VaultHolder(UUID guildId, int page) { this.guildId = guildId; this.page = page; }
        @Override public Inventory getInventory() { return inventory; }
    }

    public int pages() {
        return Math.max(1, plugin.getConfig().getInt("warehouse.pages", 3));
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
        g.ensureVaultSize(pages() * PAGE_SIZE);
        int clamped = Math.max(0, Math.min(page, pages() - 1));
        VaultHolder holder = new VaultHolder(g.id(), clamped);
        Inventory inv = Bukkit.createInventory(holder, 54,
                "§8[§6公會倉庫§8] §f" + g.name() + " §8- §7第 " + (clamped + 1) + "/" + pages() + " 頁");
        holder.inventory = inv;
        fill(holder, g);
        openViews.add(holder);
        p.openInventory(inv);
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
        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, "§8◆");
        for (int i = PAGE_SIZE; i < 54; i++) inv.setItem(i, filler);
        inv.setItem(45, holder.page > 0
                ? named(Material.ARROW, "§6◆ §f上一頁")
                : named(Material.GRAY_DYE, "§8◆ §7已是第一頁"));
        inv.setItem(49, named(Material.BOOK, "§6★ §f第 " + (holder.page + 1) + " / " + pages() + " 頁",
                "§7公會倉庫共 §f" + pages() + " §7頁", "§7物品會自動保存"));
        inv.setItem(53, holder.page < pages() - 1
                ? named(Material.ARROW, "§6◆ §f下一頁")
                : named(Material.GRAY_DYE, "§8◆ §7已是最後一頁"));
    }

    private ItemStack named(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore.length > 0) meta.setLore(List.of(lore));
            item.setItemMeta(meta);
        }
        return item;
    }

    /** 把畫面內容寫回公會倉庫並存檔、刷新其他觀看者。 */
    private void sync(VaultHolder holder) {
        Guild g = plugin.guilds().get(holder.guildId);
        if (g == null) return;
        g.ensureVaultSize(pages() * PAGE_SIZE);
        ItemStack[] items = g.vaultItems();
        int base = holder.page * PAGE_SIZE;
        for (int i = 0; i < PAGE_SIZE; i++) {
            ItemStack stack = holder.inventory.getItem(i);
            items[base + i] = stack == null || stack.getType().isAir() ? null : stack.clone();
        }
        plugin.saveAsync();
        for (VaultHolder other : openViews) {
            if (other != holder && other.guildId.equals(holder.guildId) && other.page == holder.page) {
                fill(other, g);
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof VaultHolder holder)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Guild g = plugin.guilds().get(holder.guildId);
        if (g == null || !g.canUseVault(p.getUniqueId())) {
            e.setCancelled(true);
            p.closeInventory();
            return;
        }
        int raw = e.getRawSlot();
        if (raw >= PAGE_SIZE && raw < 54) {
            e.setCancelled(true);
            plugin.sounds().play(p, "click");
            sync(holder);
            if (raw == 45 && holder.page > 0) open(p, g, holder.page - 1);
            else if (raw == 53 && holder.page < pages() - 1) open(p, g, holder.page + 1);
            return;
        }
        // 物品區與玩家背包正常操作，下一 tick 同步保存
        plugin.scheduler().entityDelay(p, 1L, () -> sync(holder));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getInventory().getHolder() instanceof VaultHolder holder)) return;
        for (int raw : e.getRawSlots()) {
            if (raw >= PAGE_SIZE && raw < 54) { e.setCancelled(true); return; }
        }
        if (e.getWhoClicked() instanceof Player p) {
            plugin.scheduler().entityDelay(p, 1L, () -> sync(holder));
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof VaultHolder holder) {
            sync(holder);
            openViews.remove(holder);
        }
    }

    /** 公會解散時關閉所有倉庫畫面。 */
    public void closeAll(UUID guildId) {
        List<VaultHolder> copy = new ArrayList<>(openViews);
        for (VaultHolder holder : copy) {
            if (!holder.guildId.equals(guildId)) continue;
            for (var viewer : new ArrayList<>(holder.inventory.getViewers())) {
                if (viewer instanceof Player p) plugin.scheduler().entity(p, p::closeInventory);
            }
        }
    }
}
