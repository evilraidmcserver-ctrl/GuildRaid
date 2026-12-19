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
import io.papermc.paper.event.player.AsyncChatEvent;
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
        getLogger().info("GuildRaid " + getDescription().getVersion() + " 已啟用（Paper/Folia 26.2，資料庫：" + storage.type() + "）。");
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
                int aScore = war.firstScore(), bScore = war.secondScore();
                guilds.endWar(war);
                if (a != null) notifyGuild(a, warEndText(b, aScore, bScore), "war");
                if (b != null) notifyGuild(b, warEndText(a, bScore, aScore), "war");
                queueSave();
            }
        }
    }

    private String warEndText(Guild opponent, int mine, int theirs) {
        String vs = "§8[§c" + (opponent == null ? "?" : opponent.tag()) + "§8]";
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

        killerGuild.addKill();
        int oldLevel = killerGuild.level();
        long xp = bonusXp(killerGuild, getConfig().getLong("settings.xp-per-kill", 25));
        killerGuild.addXp(xp);
        sounds.play(killer, "kill");

        War war = guilds.warBetween(killerGuild.id(), victimGuild.id());
        if (war != null) {
            war.score(killerGuild.id(), getConfig().getInt("settings.war-kill-point", 1));
            killerGuild.addXp(bonusXp(killerGuild, getConfig().getLong("settings.xp-per-war-kill", 50)));
            int point = getConfig().getInt("settings.war-kill-point", 1);
            notifyGuild(killerGuild, "§4▲ §f" + killer.getName() + " §7擊殺了 §f" + victim.getName()
                    + " §7（公會戰 §f+" + point + " §7分，比分 §f" + war.scoreOf(killerGuild.id())
                    + " §8- §f" + war.enemyScoreOf(killerGuild.id()) + "§7）", "kill");
            notifyGuild(victimGuild, "§4▲ §f" + victim.getName() + " §7被 §f" + killer.getName()
                    + " §7擊殺（比分 §f" + war.scoreOf(victimGuild.id())
                    + " §8- §f" + war.enemyScoreOf(victimGuild.id()) + "§7）。", "kill");
            if (war.scoreOf(killerGuild.id()) >= getConfig().getInt("settings.war-win-points", 50)) {
                Guild opponent = guilds.get(war.opponent(killerGuild.id()));
                guilds.endWar(war);
                notifyGuild(killerGuild, "§6★ §7公會戰勝利！已擊敗 §8[§c" + (opponent == null ? "?" : opponent.tag()) + "§8]§7。", "war");
                if (opponent != null) notifyGuild(opponent, "§4▲ §7公會戰落敗，§8[§c" + killerGuild.tag() + "§8] §7取得勝利。", "war");
            }
        } else {
            notifyGuild(killerGuild, "§c● §f" + killer.getName() + " §7擊殺了 §f" + victim.getName() + " §7（經驗 §f+" + xp + "§7）", "kill");
        }
        if (killerGuild.level() > oldLevel) {
            sounds.playLevelUp(killer);
            notifyGuild(killerGuild, Theme.levelUpText(this, killerGuild, oldLevel), "level-up");
        }
        queueSave();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Guild g = guilds.byPlayer(p.getUniqueId());
        if (g != null) scheduler.entity(p, () -> p.sendMessage(msg("§6★ §7你在公會 §8[§c" + g.tag() + "§8] §f" + g.name()
                + " §7（Lv." + g.level() + "），輸入 §f/guild §7開啟面板。")));
    }

    public int maxMembers(Guild g) { return g.maxMembers(); }

    /** 套用等級經驗加成（level.yml xp-bonus-percent）。 */
    public long bonusXp(Guild g, long base) {
        int percent = g.levelDef().xpBonusPercent();
        return percent <= 0 ? base : base + base * percent / 100L;
    }

    /** 重新載入 config.yml 與 level.yml，並依新門檻重算所有公會等級。 */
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
    public DialogUI dialog() { return dialog; }
    public PlayerSettings settings(Player p) { return guilds.settings(p.getUniqueId()); }

    public String offlineName(UUID id) {
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name != null ? name : id.toString().substring(0, 8);
    }

    public boolean isBedrock(Player p) {
        return getConfig().getBoolean("ui.use-bedrock-forms", true) && forms.isBedrock(p);
    }

    /** 公會聊天：開啟模式時聊天只送公會成員。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGuildChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (!settings(p).guildChat()) return;
        Guild g = guilds.byPlayer(p.getUniqueId());
        if (g == null) return;
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        sendGuildChat(p, g, text);
    }

    public void sendGuildChat(Player p, Guild g, String text) {
        String line = "§8[§6公會聊天§8] §8[§c" + g.tag() + "§8] §f" + p.getName() + " §8: §f" + text;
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
        if (name != null && !name.isBlank() && !name.equals(g.name())) {
            int min = getConfig().getInt("settings.min-name-length", 3);
            int max = getConfig().getInt("settings.max-name-length", 16);
            if (!name.matches("[A-Za-z0-9_\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff-]+") || name.length() < min || name.length() > max)
                return "公會名稱格式錯誤（" + min + "–" + max + " 字，中文、英文、數字、底線、連字號）。";
            Guild clash = guilds.byName(name);
            if (clash != null && clash != g) return "公會名稱已被使用。";
            g.setName(name);
        }
        if (tag != null && !tag.isBlank() && !tag.equalsIgnoreCase(g.tag())) {
            String upper = tag.toUpperCase();
            int min = getConfig().getInt("settings.min-tag-length", 2);
            int max = getConfig().getInt("settings.max-tag-length", 5);
            if (!upper.matches("[A-Za-z0-9\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]+") || upper.length() < min || upper.length() > max)
                return "公會標籤格式錯誤（" + min + "–" + max + " 字，中文、英文與數字）。";
            Guild clash = guilds.byName(upper);
            if (clash != null && clash != g) return "公會標籤已被使用。";
            g.setTag(upper);
        }
        g.setFriendlyFireProtection(friendlyFireProtection);
        g.setWithdrawRank(withdrawRank);
        g.setVaultRank(vaultRank);
        saveAsync();
        notifyGuild(g, "§7◆ §f" + p.getName() + " §7更新了公會設定。", null);
        return null;
    }

    /** 錢包存入；回傳錯誤訊息，成功回傳 null。 */
    public String bankDeposit(Player p, Guild g, double amount) {
        if (!getConfig().getBoolean("bank.enabled", true)) return "公會錢包目前未啟用。";
        if (economy == null || !economy.available()) return "伺服器經濟系統未啟用。";
        if (!Double.isFinite(amount) || amount <= 0) return "金額必須是大於 0 的數字。";
        double limit = g.levelDef().bankLimit();
        if (limit >= 0 && g.bank() + amount > limit)
            return "公會銀行已達 Lv." + g.level() + " 上限 §6" + money(limit) + "§c（升級可提高上限）。";
        if (!economy.withdraw(p, amount)) return "你的個人餘額不足。";
        g.addBank(amount);
        saveAsync();
        sounds.play(p, "bank");
        return null;
    }

    /** 錢包提領；回傳錯誤訊息，成功回傳 null。 */
    public String bankWithdraw(Player p, Guild g, double amount) {
        if (!getConfig().getBoolean("bank.enabled", true)) return "公會錢包目前未啟用。";
        if (economy == null || !economy.available()) return "伺服器經濟系統未啟用。";
        if (!Double.isFinite(amount) || amount <= 0) return "金額必須是大於 0 的數字。";
        if (!g.canWithdraw(p.getUniqueId())) return "你沒有提領權限（需" + Theme.rankName(g.withdrawRank()) + "以上）。";
        double min = getConfig().getDouble("settings.bank-withdraw-min", 1.0);
        if (amount < min) return "最低提領金額為 §6" + money(min) + "§c。";
        if (g.bank() < amount) return "公會錢包餘額不足（目前 §6" + money(g.bank()) + "§c）。";
        if (!economy.deposit(p, amount)) return "提領失敗，請稍後再試。";
        g.addBank(-amount);
        saveAsync();
        sounds.play(p, "bank");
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
                changed = guilds.removeMember(g, targetId);
                notice = "§4▲ §7你已被踢出公會 §8[§c" + g.tag() + "§8]§7。";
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
                notice = "§6★ §7你已成為公會 §8[§c" + g.tag() + "§8] §7的會長。";
            }
            default -> { return "未知操作。"; }
        }
        if (!changed) return "操作失敗。";
        saveAsync();
        sounds.play(actor, "success");
        if (online != null) scheduler.entity(online, () -> online.sendMessage(msg(notice)));
        if (action.equals("transfer")) notifyGuild(g, "§6★ §7會長已轉讓給 §f" + targetName + "§7。", null);
        return null;
    }

    /** 解散公會（會長限定由呼叫端檢查）；通知成員並關閉倉庫。 */
    public void disbandGuild(Guild g) {
        notifyGuild(g, "§4▲ §7公會 §8[§c" + g.tag() + "§8] §f" + g.name() + " §7已被解散。", null);
        vaultGui.closeAll(g.id());
        guilds.remove(g);
        saveAsync();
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
                case "deaths" -> String.valueOf(g.deaths()); case "kd" -> String.format("%.2f", g.kd()); case "members" -> String.valueOf(g.members().size()); case "xp" -> String.valueOf(g.xp()); case "bank" -> String.format("%.2f", g.bank()); case "raid_score" -> String.valueOf(g.raidScore()); case "max_members" -> String.valueOf(g.maxMembers()); case "warehouse_pages" -> String.valueOf(g.levelDef().warehousePages()); case "bank_limit" -> g.levelDef().bankUnlimited() ? "-1" : String.format("%.2f", g.levelDef().bankLimit()); case "xp_to_next" -> String.valueOf(g.xpToNextLevel()); case "war_wins" -> String.valueOf(g.warWins()); case "war_losses" -> String.valueOf(g.warLosses()); default -> null;
            };
        }
    }
}
