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
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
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
    private VaultGUI vaultGui;
    private final AtomicBoolean saveQueued = new AtomicBoolean(false);
    /** 同 killer->victim 擊殺獎勵遞減：10 分鐘內重複擊殺同一人，計分/經驗遞減至 0（防刷）。 */
    private static final long KILL_REWARD_WINDOW_MS = 10L * 60L * 1000L;
    private static final class KillReward {
        final java.util.ArrayDeque<Long> times = new java.util.ArrayDeque<>();
        double killCredit;  // 擊殺統計分數累積（小數）
        double warCredit;   // 公會戰分數累積（小數）
    }
    private final java.util.concurrent.ConcurrentHashMap<String, KillReward> killRewards =
            new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * 計算本次擊殺獎勵倍率並記錄：10 分鐘窗內第 1 次 100%、第 2 次 75%、
     * 第 3 次 50%、第 4 次 25%、第 5 次起 0。回傳倍率。
     */
    private double killRewardFactor(UUID killer, UUID victim, KillReward[] out) {
        String key = killer + ":" + victim;
        KillReward state = killRewards.computeIfAbsent(key, k -> new KillReward());
        out[0] = state;
        long now = System.currentTimeMillis();
        synchronized (state) {
            while (!state.times.isEmpty() && now - state.times.peekFirst() > KILL_REWARD_WINDOW_MS)
                state.times.pollFirst();
            int prior = state.times.size();
            state.times.addLast(now); // 連 0 獎勵也記錄，持續刷會延長遞減窗
            if (killRewards.size() > 8192) {
                killRewards.entrySet().removeIf(e -> {
                    synchronized (e.getValue()) {
                        return e.getValue().times.isEmpty()
                                || now - e.getValue().times.peekLast() > KILL_REWARD_WINDOW_MS;
                    }
                });
            }
            return Math.max(0D, 1D - 0.25D * prior);
        }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        LevelConfig.install(LevelConfig.load(this));
        guilds = new GuildManager();
        scheduler = new FoliaScheduler(this);
        sounds = new SoundService(this);
        storage = new GuildStorage(this, guilds);
        economy = new EconomyService(this);
        forms = new BedrockForms(this);
        dialog = new DialogUI(this);
        vaultGui = new VaultGUI(this);

        storage.load();
        guilds.all().forEach(Guild::refreshLevel);
        cleanupExpiredWars();

        GuildCommand command = new GuildCommand(this);
        var pluginCommand = getCommand("guild");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(dialog, this);
        getServer().getPluginManager().registerEvents(vaultGui, this);

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new GuildExpansion(this).register();
            getLogger().info("PlaceholderAPI 擴充已註冊。");
        }

        scheduleWarWatcher();
        getLogger().info("GuildRaid " + getPluginMeta().getVersion() + " 已啟用（Paper 26.2，資料庫：" + storage.type() + "）。");
    }

    @Override public void onDisable() {
        // 載入未完整成功時 saveBlocking 會禁止存檔（保護 DB 不被空資料覆寫）；
        // close() 會等待序列化存檔佇列全部完成才關連線。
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
                int aScore = war.firstScore(), bScore = war.secondScore();
                guilds.endWar(war);
                if (a != null) notifyGuild(a, warEndText(b, aScore, bScore), "war");
                if (b != null) notifyGuild(b, warEndText(a, bScore, aScore), "war");
                queueSave();
            }
        }
    }

    private String warEndText(Guild opponent, int mine, int theirs) {
        String vs = "§8[§c" + (opponent == null ? "?" : opponent.displayTag()) + "§8]";
        String score = "§7（比分 §f" + mine + " §8- §f" + theirs + "§7）";
        if (mine > theirs) return "§6★ §7與 " + vs + " §7的公會戰結束，你們 §f獲勝" + score + "。";
        if (mine < theirs) return "§4▲ §7與 " + vs + " §7的公會戰結束，你們 §f落敗" + score + "。";
        return "§7◆ §7與 " + vs + " §7的公會戰結束，雙方 §f平手" + score + "。";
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
        if (a != null && a == v && a.friendlyFireProtection()) {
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

        // 防刷：同 killer->victim 10 分鐘內計分/經驗遞減至 0
        KillReward[] rewardBox = new KillReward[1];
        double factor = killRewardFactor(killer.getUniqueId(), victim.getUniqueId(), rewardBox);
        KillReward reward = rewardBox[0];
        War war = guilds.warBetween(killerGuild.id(), victimGuild.id());
        long generalXp = bonusXp(killerGuild, getConfig().getLong("settings.xp-per-kill", 25));
        long warXp = war == null ? 0L
                : bonusXp(killerGuild, getConfig().getLong("settings.xp-per-war-kill", 50));
        // 公會戰經驗不與一般疊加，取高
        long baseXp = Math.max(generalXp, warXp);
        long xp = Math.round(baseXp * factor);
        int warPoints = 0;
        synchronized (reward) {
            reward.killCredit += factor;
            while (reward.killCredit >= 1D) { reward.killCredit -= 1D; killerGuild.addKill(); }
            if (war != null) {
                reward.warCredit += getConfig().getInt("settings.war-kill-point", 1) * factor;
                warPoints = (int) Math.floor(reward.warCredit);
                reward.warCredit -= warPoints;
            }
        }
        if (xp > 0) killerGuild.addXp(xp); // 經驗只累積抄家分數/統計
        if (factor > 0) sounds.play(killer, "kill");

        if (war != null) {
            if (warPoints > 0) war.score(killerGuild.id(), warPoints);
            notifyGuild(killerGuild, "§4▲ §f" + killer.getName() + " §7擊殺了 §f" + victim.getName()
                    + " §7（公會戰 §f+" + warPoints + " §7分，比分 §f" + war.scoreOf(killerGuild.id())
                    + " §8- §f" + war.enemyScoreOf(killerGuild.id()) + "§7"
                    + (factor < 1D ? "，重複擊殺獎勵遞減" : "") + "）", "kill");
            notifyGuild(victimGuild, "§4▲ §f" + victim.getName() + " §7被 §f" + killer.getName()
                    + " §7擊殺（比分 §f" + war.scoreOf(victimGuild.id())
                    + " §8- §f" + war.enemyScoreOf(victimGuild.id()) + "§7）。", "kill");
            if (war.scoreOf(killerGuild.id()) >= getConfig().getInt("settings.war-win-points", 50)) {
                Guild opponent = guilds.get(war.opponent(killerGuild.id()));
                guilds.endWar(war);
                notifyGuild(killerGuild, "§6★ §7公會戰勝利！已擊敗 §8[§c" + (opponent == null ? "?" : opponent.displayTag()) + "§8]§7。", "war");
                if (opponent != null) notifyGuild(opponent, "§4▲ §7公會戰落敗，§8[§c" + killerGuild.displayTag() + "§8] §7取得勝利。", "war");
            }
        } else if (factor > 0) {
            notifyGuild(killerGuild, "§c● §f" + killer.getName() + " §7擊殺了 §f" + victim.getName() + " §7（經驗 §f+" + xp + "§7）", "kill");
        }
        queueSave();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Guild g = guilds.byPlayer(p.getUniqueId());
        if (g != null) scheduler.entity(p, () -> p.sendMessage(msg("§6★ §7你在公會 §8[§c" + g.displayTag() + "§8] §f" + g.displayName()
                + " §7（Lv." + g.level() + "），輸入 §f/guild §7開啟面板。")));
    }

    public int maxMembers(Guild g) { return g.maxMembers(); }

    /** 套用等級經驗加成（level.yml xp-bonus-percent）。 */
    public long bonusXp(Guild g, long base) {
        int percent = g.levelDef().xpBonusPercent();
        return percent <= 0 ? base : base + base * percent / 100L;
    }

    /** 重新載入 config.yml 與 level.yml，並夾住所有公會等級範圍。 */
    public void reloadAll() {
        reloadConfig();
        LevelConfig.install(LevelConfig.load(this));
        guilds.all().forEach(Guild::refreshLevel);
    }
    public int countWars(UUID guildId) {
        return (int) guilds.activeWars().stream().filter(w -> w.active() && w.contains(guildId)).count();
    }
    public GuildManager guilds() { return guilds; }
    public FoliaScheduler scheduler() { return scheduler; }
    public SoundService sounds() { return sounds; }
    public EconomyService economy() { return economy; }
    public void saveAsync() { queueSave(); }

    /**
     * 立即排程存檔（不經 20 tick 合併延遲）：金錢/倉庫/解散/轉讓等異動用，
     * 縮小崩潰回滾複製窗口。快照仍在全域執行緒深複製、單執行緒序列化寫入，
     * 寫入中重複呼叫由 GuildStorage 合併為補存一次，不堆積全表寫入。
     */
    public void saveUrgent() {
        if (storage != null) storage.saveAsync();
    }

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
        return getConfig().getString("messages.prefix", Theme.PREFIX) + text;
    }

    public void notifyGuild(Guild guild, String message, String soundKey) {
        for (UUID id : guild.members().keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !guilds.settings(id).notifications()) continue;
            scheduler.entity(p, () -> {
                p.sendMessage(msg(message));
                if (soundKey != null) sounds.play(p, soundKey);
            });
        }
    }

    public VaultGUI vaultGui() { return vaultGui; }
    public PlayerSettings settings(Player p) { return guilds.settings(p.getUniqueId()); }

    public String offlineName(UUID id) {
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name != null ? name : id.toString().substring(0, 8);
    }

    public boolean isBedrock(Player p) {
        return getConfig().getBoolean("ui.use-bedrock-forms", true) && forms.isBedrock(p);
    }

    /** 公會聊天：開啟模式時聊天只送公會成員。
     *  必須用 LOWEST 最早攔截：CMI / InteractiveChat / DiscordSRV 若先處理，
     *  訊息會被渲染到公共頻道或轉發到 Discord，之後再取消也來不及。 */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onGuildChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (!settings(p).guildChat()) return;
        Guild g = guilds.byPlayer(p.getUniqueId());
        if (g == null) return;
        event.setCancelled(true);
        // 保險：就算之後有插件取消了我們的取消，觀眾也只剩公會成員。
        event.viewers().removeIf(v -> !(v instanceof Player member) || !g.members().containsKey(member.getUniqueId()));
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (markGuildChatSent(p, text)) sendGuildChat(p, g, text);
    }

    /** 相容聊天事件：基岩 / Geyser 路徑可能走這裡，一併最早取消，避免外洩到公共頻道。 */
    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onGuildChatLegacy(AsyncPlayerChatEvent event) {
        Player p = event.getPlayer();
        if (!settings(p).guildChat()) return;
        Guild g = guilds.byPlayer(p.getUniqueId());
        if (g == null) return;
        event.setCancelled(true);
        event.getRecipients().removeIf(member -> !g.members().containsKey(member.getUniqueId()));
        String text = event.getMessage();
        if (markGuildChatSent(p, text)) sendGuildChat(p, g, text);
    }

    // 新舊事件可能對同一句話各觸發一次，用玩家+內容+時間去重，避免公會聊天重複兩行。
    private final java.util.concurrent.ConcurrentHashMap<UUID, String> lastGuildChat = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> lastGuildChatAt = new java.util.concurrent.ConcurrentHashMap<>();

    private boolean markGuildChatSent(Player p, String text) {
        long now = System.currentTimeMillis();
        Long at = lastGuildChatAt.get(p.getUniqueId());
        if (at != null && now - at < 750 && text.equals(lastGuildChat.get(p.getUniqueId()))) return false;
        lastGuildChat.put(p.getUniqueId(), text);
        lastGuildChatAt.put(p.getUniqueId(), now);
        return true;
    }

    /** 剝除 § 顏色碼與換行，防偽造系統訊息/洗版。 */
    public static String sanitizeChat(String text) {
        if (text == null) return "";
        return text.replaceAll("§.", "").replace("§", "")
                .replace('\r', ' ').replace('\n', ' ');
    }

    public void sendGuildChat(Player p, Guild g, String text) {
        String clean = sanitizeChat(text);
        // 後台主控台/log 同步可見（內容已剝除 § 碼）
        getLogger().info("[公會聊天] [" + sanitizeChat(g.plainTag()) + "] " + p.getName() + ": " + clean);
        String line = "§8[§6公會聊天§8] §8[§c" + g.displayTag() + "§8] §f" + p.getName() + " §8: §f" + clean;
        for (UUID id : g.members().keySet()) {
            Player member = Bukkit.getPlayer(id);
            if (member != null) scheduler.entity(member, () -> member.sendMessage(line));
        }
    }

    public void setGuildChat(Player p, boolean on) {
        settings(p).setGuildChat(on);
        saveAsync();
        p.sendMessage(msg(on ? "§6★ §7公會聊天已 §6開啟§7，聊天只會送給公會成員（§f/guild chat off §7關閉）。"
                : "§7◆ §7公會聊天已 §f關閉§7，回到公開聊天。"));
        sounds.play(p, "click");
    }

    /** 套用公會設定；回傳錯誤訊息，成功回傳 null。 */
    public String applyGuildSettings(Player p, Guild g, String name, String tag,
                                     boolean friendlyFireProtection, Guild.Rank withdrawRank, Guild.Rank vaultRank) {
        if (!g.canManage(p.getUniqueId())) return "只有會長或副會長可以修改公會設定。";
        // 副會長越權防護：改名/前綴/withdraw-rank/vault-rank 限會長（友軍保護副會長可改）
        boolean leaderOnlyChange =
                (name != null && !name.isBlank() && !name.equals(g.name()))
                || (tag != null && !tag.isBlank() && !tag.equalsIgnoreCase(g.tag()))
                || (withdrawRank != null && withdrawRank != g.withdrawRank())
                || (vaultRank != null && vaultRank != g.vaultRank());
        if (leaderOnlyChange && !g.isLeader(p.getUniqueId()))
            return "只有會長可以修改公會名稱、前綴、提領職位與倉庫職位。";
        if (name != null && !name.isBlank() && !name.equals(g.name())) {
            int max = Guild.clampVisibleMax(getConfig().getInt("settings.max-name-length", 16), Guild.MAX_STORED_NAME);
            int min = Math.max(1, Math.min(getConfig().getInt("settings.min-name-length", 3), max));
            if (!Guild.validColored(name, "[A-Za-z0-9_\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff-]+", min, max))
                return "公會名稱格式錯誤（" + min + "–" + max + " 字，中文、英文、數字、底線、連字號，可加 & 色碼）。";
            Guild clash = guilds.byName(name);
            if (clash != null && clash != g) return "公會名稱已被使用。";
            g.setName(name);
        }
        if (tag != null && !tag.isBlank() && !tag.equalsIgnoreCase(g.tag())) {
            String upper = Guild.upperVisible(tag);
            int max = Guild.clampVisibleMax(getConfig().getInt("settings.max-tag-length", 5), Guild.MAX_STORED_TAG);
            int min = Math.max(1, Math.min(getConfig().getInt("settings.min-tag-length", 2), max));
            if (!Guild.validColored(upper, "[A-Za-z0-9\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]+", min, max))
                return "公會前綴格式錯誤（" + min + "–" + max + " 字，中文、英文與數字，可加 & 色碼）。";
            Guild clash = guilds.byName(upper);
            if (clash != null && clash != g) return "公會前綴已被使用。";
            g.setTag(upper);
        }
        g.setFriendlyFireProtection(friendlyFireProtection);
        g.setWithdrawRank(withdrawRank);
        g.setVaultRank(vaultRank);
        saveUrgent(); // 提領/倉庫職位異動立即落盤
        notifyGuild(g, "§7◆ §f" + p.getName() + " §7更新了公會設定。", null);
        return null;
    }

    /** 錢包存入；回傳錯誤訊息，成功回傳 null。金額量化到分、最低存入、per-guild 鎖原子操作。 */
    public String bankDeposit(Player p, Guild g, double amount) {
        if (!getConfig().getBoolean("bank.enabled", true)) return "公會錢包目前未啟用。";
        if (economy == null || !economy.available()) return "伺服器經濟系統未啟用。";
        amount = Guild.quantize(amount);
        if (!Double.isFinite(amount) || amount <= 0) return "金額必須是大於 0 的數字。";
        double min = Math.max(0D, Guild.quantize(getConfig().getDouble("settings.bank-deposit-min", 1.0)));
        if (amount < min) return "最低存入金額為 §6" + money(min) + "§c。";
        g.bankLock().lock();
        try {
            if (!g.isMember(p.getUniqueId())) return "你不是此公會成員。";
            double limit = g.levelDef().bankLimit();
            if (limit >= 0 && g.bank() + amount > limit)
                return "公會銀行已達 Lv." + g.level() + " 上限 §6" + money(limit) + "§c（升級可提高上限）。";
            if (!economy.withdraw(p, amount)) return "你的個人餘額不足。";
            g.addBank(amount);
        } finally { g.bankLock().unlock(); }
        saveUrgent(); // 金錢/權限異動立即落盤，縮小崩潰回滾窗口
        sounds.play(p, "bank");
        return null;
    }

    /** 錢包提領；先扣公會再入帳，入帳失敗退回公會。per-guild 鎖原子操作。 */
    public String bankWithdraw(Player p, Guild g, double amount) {
        if (!getConfig().getBoolean("bank.enabled", true)) return "公會錢包目前未啟用。";
        if (economy == null || !economy.available()) return "伺服器經濟系統未啟用。";
        amount = Guild.quantize(amount);
        if (!Double.isFinite(amount) || amount <= 0) return "金額必須是大於 0 的數字。";
        double min = Math.max(0D, Guild.quantize(getConfig().getDouble("settings.bank-withdraw-min", 1.0)));
        if (amount < min) return "最低提領金額為 §6" + money(min) + "§c。";
        g.bankLock().lock();
        try {
            if (!g.canWithdraw(p.getUniqueId())) return "你沒有提領權限（需" + Theme.rankName(g.withdrawRank()) + "以上）。";
            if (g.bank() < amount) return "公會錢包餘額不足（目前 §6" + money(g.bank()) + "§c）。";
            g.addBank(-amount); // 先扣公會
            if (!economy.deposit(p, amount)) {
                g.addBank(amount); // 入帳失敗退回
                return "提領失敗，已退回公會錢包，請稍後再試。";
            }
        } finally { g.bankLock().unlock(); }
        saveUrgent(); // 金錢/權限異動立即落盤，縮小崩潰回滾窗口
        sounds.play(p, "bank");
        return null;
    }

    /**
     * 金錢升級：會長/副會長手動升級，費用從公會銀行扣。
     * per-guild 鎖內原子檢查餘額+扣款+升級，失敗不扣款。回傳錯誤訊息，成功 null。
     */
    public String upgradeGuild(Player p, Guild g) {
        if (!g.canManage(p.getUniqueId())) return "只有會長或副會長可以升級公會。";
        int oldLevel;
        double cost;
        g.bankLock().lock();
        try {
            if (guilds.get(g.id()) != g) return "公會已不存在。";
            if (!g.canManage(p.getUniqueId())) return "只有會長或副會長可以升級公會。";
            if (g.isMaxLevel()) return "公會已達最高等級 Lv." + g.level() + "。";
            cost = Guild.quantize(g.nextUpgradeCost());
            if (!Double.isFinite(cost) || cost < 0) return "升級費用設定錯誤，請聯絡管理員。";
            if (g.bank() < cost)
                return "公會銀行餘額不足：升 Lv." + (g.level() + 1) + " 需 §6" + money(cost)
                        + "§c，目前 §6" + money(g.bank()) + "§c。";
            oldLevel = g.level();
            g.addBank(-cost); // 原子扣款（鎖內）
            g.setLevel(oldLevel + 1);
            g.ensureVaultSize(g.levelDef().warehousePages() * VaultGUI.PAGE_SIZE);
        } finally { g.bankLock().unlock(); }
        saveUrgent(); // 金錢/權限異動立即落盤，縮小崩潰回滾窗口
        sounds.playLevelUp(p);
        notifyGuild(g, Theme.levelUpText(this, g, oldLevel)
                + " §7（升級費 §6" + money(cost) + "§7，銀行餘額 §6" + money(g.bank()) + "§7）", "level-up");
        return null;
    }

    /** 成員管理（踢出/升職/降職/轉讓，支援離線成員）；回傳錯誤訊息，成功回傳 null。 */
    public String memberManage(Player actor, Guild g, UUID targetId, String action) {
        if (!g.isMember(targetId)) return "對方不是公會成員。";
        if (targetId.equals(actor.getUniqueId())) return "不能對自己執行此操作。";
        if (g.isLeader(targetId)) return "不能對會長執行此操作。";
        String targetName = offlineName(targetId);
        Player online = Bukkit.getPlayer(targetId);
        boolean changed;
        String notice;
        switch (action) {
            case "kick" -> {
                if (!g.canManage(actor.getUniqueId())) return "只有會長或副會長可以踢出成員。";
                // 只能踢職位低於自己的人（副會長不能踢副會長/會長）
                Guild.Rank actorRank = g.rank(actor.getUniqueId());
                Guild.Rank targetRank = g.rank(targetId);
                if (actorRank == null || targetRank == null || actorRank.ordinal() >= targetRank.ordinal())
                    return "只能踢出職位低於你的成員。";
                changed = guilds.removeMember(g, targetId);
                notice = "§4▲ §7你已被踢出公會 §8[§c" + g.displayTag() + "§8]§7。";
            }
            case "promote" -> {
                if (!g.isLeader(actor.getUniqueId())) return "只有會長可以升職。";
                changed = guilds.promote(g, targetId);
                notice = "§6★ §7你已被升為 §f副會長§7。";
                if (!changed) return "升職失敗：對方必須是一般成員。";
            }
            case "demote" -> {
                if (!g.isLeader(actor.getUniqueId())) return "只有會長可以降職。";
                changed = guilds.demote(g, targetId);
                notice = "§7◆ §7你的職位已被調整為 §f成員§7。";
                if (!changed) return "降職失敗：對方必須是副會長。";
            }
            case "transfer" -> {
                if (!g.isLeader(actor.getUniqueId())) return "只有會長可以轉讓。";
                changed = guilds.transfer(g, targetId);
                notice = "§6★ §7你已成為公會 §8[§c" + g.displayTag() + "§8] §7的會長。";
            }
            default -> { return "未知操作。"; }
        }
        if (!changed) return "操作失敗。";
        saveUrgent(); // 金錢/權限異動立即落盤，縮小崩潰回滾窗口
        sounds.play(actor, "success");
        if (online != null) scheduler.entity(online, () -> online.sendMessage(msg(notice)));
        if (action.equals("transfer")) notifyGuild(g, "§6★ §7會長已轉讓給 §f" + targetName + "§7。", null);
        return null;
    }

    /** 解散公會（會長限定由呼叫端檢查）；通知成員並關閉倉庫。 */
    public void disbandGuild(Guild g) {
        notifyGuild(g, "§4▲ §7公會 §8[§c" + g.displayTag() + "§8] §f" + g.displayName() + " §7已被解散。", null);
        vaultGui.closeAll(g.id());
        guilds.remove(g);
        saveUrgent(); // 金錢/權限異動立即落盤，縮小崩潰回滾窗口
    }


    // ================= 公會家點 =================
    /** 傳送讀取中的玩家：guildId + 起始位置（移動判定）。 */
    private record PendingHome(UUID guildId, Location from) {}
    private final java.util.concurrent.ConcurrentHashMap<UUID, PendingHome> pendingHome =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** RaidPvP 戰鬥狀態（反射呼叫公開 API，無 RaidPvP 時回傳 false）。 */
    private volatile java.lang.reflect.Method raidPvpGet;
    private volatile java.lang.reflect.Method raidPvpIsInCombat;
    private volatile boolean raidPvpChecked;
    public boolean isInCombat(Player p) {
        try {
            if (!raidPvpChecked) {
                raidPvpChecked = true;
                Class<?> api = Class.forName("me.tsukieru.raidpvp.api.RaidPvPAPI");
                raidPvpGet = api.getMethod("get");
                raidPvpIsInCombat = api.getMethod("isInCombat", UUID.class);
            }
            if (raidPvpGet == null) return false;
            Object instance = raidPvpGet.invoke(null);
            if (instance == null) return false;
            return Boolean.TRUE.equals(raidPvpIsInCombat.invoke(instance, p.getUniqueId()));
        } catch (Throwable ignored) {
            return false; // RaidPvP 未安裝/未啟用就不擋
        }
    }

    /** 設定公會家（會長/副會長）；回傳錯誤訊息，成功 null。 */
    public String setGuildHome(Player p, Guild g) {
        if (!getConfig().getBoolean("home.enabled", true)) return "公會家目前未啟用。";
        if (guilds.get(g.id()) != g) return "公會已不存在。";
        if (!g.canManage(p.getUniqueId())) return "只有會長或副會長可以設定公會家。";
        Location loc = p.getLocation();
        if (loc.getWorld() == null) return "目前位置無法設定公會家。";
        if (getConfig().getStringList("home.disabled-worlds").contains(loc.getWorld().getName()))
            return "此世界不能設定公會家。";
        g.setHome(new Guild.GuildHome(loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(),
                loc.getYaw(), loc.getPitch()));
        saveAsync();
        sounds.play(p, "success");
        notifyGuild(g, "§6◆ §f" + p.getName() + " §7已設定公會家（§f" + loc.getWorld().getName()
                + " §7" + (int) loc.getX() + ", " + (int) loc.getY() + ", " + (int) loc.getZ()
                + "§7），成員可用 §f/guild home §7傳送。", null);
        return null;
    }

    /** 傳送到公會家：戰鬥檢查 → 讀取（移動/受傷/傳送取消）→ teleportAsync。 */
    public void teleportHome(Player p, Guild g) {
        if (!getConfig().getBoolean("home.enabled", true)) { homeFail(p, "公會家目前未啟用。"); return; }
        if (guilds.get(g.id()) != g || !g.isMember(p.getUniqueId())) {
            homeFail(p, "你不是此公會成員。"); return;
        }
        Guild.GuildHome home = g.home();
        if (home == null) {
            homeFail(p, g.canManage(p.getUniqueId())
                    ? "公會家尚未設定，請站在想設定的位置輸入 §f/guild sethome§c。"
                    : "公會家尚未設定，請會長或副會長用 §f/guild sethome §c設定。");
            return;
        }
        World world = Bukkit.getWorld(home.world());
        if (world == null) { homeFail(p, "公會家所在世界（" + home.world() + "）目前未載入。"); return; }
        if (pendingHome.containsKey(p.getUniqueId())) {
            homeFail(p, "公會家傳送讀取中，請勿移動。"); return;
        }
        if (isInCombat(p)) { homeFail(p, "戰鬥中不能傳送公會家。"); return; }
        Location dest = new Location(world, home.x(), home.y(), home.z(), home.yaw(), home.pitch());
        long warmup = Math.max(0L, getConfig().getLong("home.warmup-seconds", 3L));
        if (warmup == 0) { doTeleportHome(p, g, dest); return; }
        pendingHome.put(p.getUniqueId(), new PendingHome(g.id(), p.getLocation().clone()));
        p.sendMessage(msg("§6◆ §7公會家傳送讀取中（§f" + warmup + " §7秒），請勿移動或受傷。"));
        sounds.play(p, "click");
        homeWarmupTick(p, g, dest, warmup * 20L);
    }

    private void homeWarmupTick(Player p, Guild g, Location dest, long ticksLeft) {
        scheduler.entityDelay(p, 1L, () -> {
            PendingHome pending = pendingHome.get(p.getUniqueId());
            if (pending == null || !pending.guildId().equals(g.id())) return; // 已取消
            if (!p.isOnline() || p.isDead()) { pendingHome.remove(p.getUniqueId()); return; }
            if (guilds.get(g.id()) != g || !g.isMember(p.getUniqueId())) {
                cancelHome(p, "公會狀態已變更，公會家傳送取消。"); return;
            }
            if (isInCombat(p)) { cancelHome(p, "進入戰鬥狀態，公會家傳送取消。"); return; }
            if (ticksLeft <= 1) {
                pendingHome.remove(p.getUniqueId());
                doTeleportHome(p, g, dest);
                return;
            }
            if (ticksLeft % 20 == 0) {
                p.sendActionBar(net.kyori.adventure.text.Component.text(
                        "公會家傳送 " + (ticksLeft / 20) + " 秒…請勿移動",
                        net.kyori.adventure.text.format.NamedTextColor.GOLD));
            }
            homeWarmupTick(p, g, dest, ticksLeft - 1);
        });
    }

    private void doTeleportHome(Player p, Guild g, Location dest) {
        if (isInCombat(p)) { homeFail(p, "戰鬥中不能傳送公會家。"); return; }
        p.teleportAsync(dest).thenAccept(ok -> scheduler.entity(p, () -> {
            if (Boolean.TRUE.equals(ok)) {
                p.sendMessage(msg("§6★ §7已傳送到公會家 §8[§c" + g.displayTag() + "§8]§7。"));
                sounds.play(p, "success");
            } else {
                homeFail(p, "公會家傳送失敗，請稍後再試。");
            }
        }));
    }

    private void cancelHome(Player p, String reason) {
        if (pendingHome.remove(p.getUniqueId()) != null) homeFail(p, reason);
    }
    private void homeFail(Player p, String message) {
        p.sendMessage(msg("§c" + message));
        sounds.play(p, "error");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHomeMove(PlayerMoveEvent event) {
        PendingHome pending = pendingHome.get(event.getPlayer().getUniqueId());
        if (pending == null) return;
        Location from = pending.from(), to = event.getTo();
        if (to == null || from.getWorld() != to.getWorld()
                || from.getBlockX() != to.getBlockX()
                || from.getBlockY() != to.getBlockY()
                || from.getBlockZ() != to.getBlockZ()) {
            cancelHome(event.getPlayer(), "移動取消了公會家傳送。");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHomeDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && pendingHome.containsKey(p.getUniqueId()))
            cancelHome(p, "受傷取消了公會家傳送。");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHomeTeleport(PlayerTeleportEvent event) {
        // 讀取中被其他傳送帶走（/spawn、珍珠等）就取消，避免讀完又被拉回公會家
        if (pendingHome.containsKey(event.getPlayer().getUniqueId()))
            cancelHome(event.getPlayer(), "公會家傳送已取消。");
    }

    @EventHandler
    public void onHomeQuit(PlayerQuitEvent event) {
        pendingHome.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHomeDeath(PlayerDeathEvent event) {
        pendingHome.remove(event.getEntity().getUniqueId());
    }

    public void ui(Player p) {
        if (isBedrock(p)) { forms.showMain(p); return; }
        if (getConfig().getBoolean("ui.use-dialog", true)) { dialog.showMain(p); return; }
        p.sendMessage(msg("輸入 §f/guild info §7查看公會資訊。"));
    }

    /** 子畫面路由：基岩表單 / Java Dialog 一致入口。 */
    public void uiScreen(Player p, String screen) {
        if (isBedrock(p)) { forms.showScreen(p, screen); return; }
        if (getConfig().getBoolean("ui.use-dialog", true)) { dialog.showScreen(p, screen); return; }
        p.sendMessage(msg("輸入 §f/guild help §7查看指令。"));
    }

    public static final class GuildExpansion extends PlaceholderExpansion {
        private final GuildRaidPlugin plugin;
        public GuildExpansion(GuildRaidPlugin plugin) { this.plugin = plugin; }
        @Override public String getIdentifier() { return "guildraid"; }
        @Override public String getAuthor() { return "Tsukieru"; }
        @Override public String getVersion() { return plugin.getPluginMeta().getVersion(); }
        @Override public boolean persist() { return true; }
        /** Placeholder 回傳消毒：剝 § 碼、%（防巢狀 placeholder 注入）與換行。 */
        private static String sanitize(String value) {
            if (value == null) return "";
            return value.replaceAll("§.", "").replace("§", "")
                    .replace("%", "").replace('\r', ' ').replace('\n', ' ');
        }
        @Override public String onRequest(OfflinePlayer player, String params) {
            if (player == null || params == null) return "";
            Guild g = plugin.guilds().byPlayer(player.getUniqueId());
            if (g == null) return switch (params.toLowerCase()) {
                case "name" -> ""; case "tag", "prefix" -> ""; case "name_plain" -> ""; case "tag_plain", "prefix_plain" -> ""; case "name_display" -> ""; case "tag_display", "prefix_display" -> ""; case "level" -> "0"; case "kills" -> "0"; case "deaths" -> "0"; case "kd" -> "0.00"; case "members" -> "0"; case "xp" -> "0"; case "bank" -> "0.00"; case "raid_score" -> "0"; case "war_wins" -> "0"; case "war_losses" -> "0"; case "upgrade_cost" -> "-1"; case "home_set" -> "false"; default -> null;
            };
            return switch (params.toLowerCase()) {
                case "name" -> sanitize(g.name()); case "tag", "prefix" -> sanitize(g.tag()); case "name_plain" -> sanitize(g.plainName()); case "tag_plain", "prefix_plain" -> sanitize(g.plainTag()); case "name_display" -> "&8[" + sanitize(g.name()) + "&8] "; case "tag_display", "prefix_display" -> "&8[" + sanitize(g.tag()) + "&8] "; case "level" -> String.valueOf(g.level()); case "kills" -> String.valueOf(g.kills());
                case "deaths" -> String.valueOf(g.deaths()); case "kd" -> String.format("%.2f", g.kd()); case "members" -> String.valueOf(g.members().size()); case "xp" -> String.valueOf(g.xp()); case "bank" -> String.format("%.2f", g.bank()); case "raid_score" -> String.valueOf(g.raidScore()); case "max_members" -> String.valueOf(g.maxMembers()); case "warehouse_pages" -> String.valueOf(g.levelDef().warehousePages()); case "bank_limit" -> g.levelDef().bankUnlimited() ? "-1" : String.format("%.2f", g.levelDef().bankLimit()); case "upgrade_cost" -> g.isMaxLevel() ? "-1" : String.format("%.2f", g.nextUpgradeCost()); case "war_wins" -> String.valueOf(g.warWins()); case "war_losses" -> String.valueOf(g.warLosses()); case "home_set" -> String.valueOf(g.hasHome()); default -> null;
            };
        }
    }
}
