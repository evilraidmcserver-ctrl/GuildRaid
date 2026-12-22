package tw.tsukieru.guildraid;

import java.sql.*;
import java.util.*;
import java.util.logging.Logger;
import org.bukkit.inventory.ItemStack;

final class SqlDatabaseCodec {
    private static final Logger LOG = Logger.getLogger("GuildRaid");
    private SqlDatabaseCodec() {}

    /**
     * 載入：逐列 try/catch 隔離壞列（壞 UUID/空名稱/壞物品等只跳過該列並記錄），
     * 不因單一壞列整體失敗；但連線/查詢層級的 SQLException 仍往上拋，
     * 讓 GuildStorage.loadedSuccessfully 維持 false、禁止存檔覆寫。
     */
    static void load(Connection c, GuildManager manager) throws SQLException {
        manager.clear();
        Map<UUID, Guild> guilds = new HashMap<>();
        int quarantined = 0;
        try (PreparedStatement ps = c.prepareStatement("SELECT id,name,tag,leader,xp,level,kills,deaths,war_wins,war_losses,bank,friendly_fire_protection,withdraw_rank,vault_rank,home_world,home_x,home_y,home_z,home_yaw,home_pitch FROM guilds"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    String name = rs.getString(2), tag = rs.getString(3);
                    if (name == null || name.isBlank() || tag == null || tag.isBlank())
                        throw new IllegalArgumentException("guild name/tag is blank");
                    UUID id = UUID.fromString(rs.getString(1));
                    Guild g = new Guild(id, name, tag, UUID.fromString(rs.getString(4)));
                    g.setXp(rs.getLong(5)); g.setLevel(rs.getInt(6)); g.setKills(rs.getLong(7)); g.setDeaths(rs.getLong(8)); g.setWarWins(rs.getLong(9)); g.setWarLosses(rs.getLong(10)); g.setBank(rs.getDouble(11));
                    g.setFriendlyFireProtection(rs.getBoolean(12));
                    try { g.setWithdrawRank(Guild.Rank.valueOf(rs.getString(13))); } catch (Exception ignored) {}
                    try { g.setVaultRank(Guild.Rank.valueOf(rs.getString(14))); } catch (Exception ignored) {}
                    try {
                        String hw = rs.getString(15);
                        double hx = rs.getDouble(16), hy = rs.getDouble(17), hz = rs.getDouble(18);
                        float hyaw = rs.getFloat(19), hpitch = rs.getFloat(20);
                        if (hw != null && !hw.isBlank() && Double.isFinite(hx) && Double.isFinite(hy)
                                && Double.isFinite(hz) && Float.isFinite(hyaw) && Float.isFinite(hpitch))
                            g.setHome(new Guild.GuildHome(hw, hx, hy, hz, hyaw, hpitch));
                    } catch (Exception ignored) { /* 家點欄位損壞只略過家點，不隔離整個公會 */ }
                    if (guilds.putIfAbsent(id, g) != null) throw new IllegalArgumentException("duplicate guild id");
                    manager.putLoaded(g);
                } catch (Exception e) {
                    quarantined++;
                    LOG.warning("GuildRaid 載入隔離壞公會列：" + e.getMessage());
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT guild_id,player_id,rank_name FROM guild_members"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    Guild g = guilds.get(UUID.fromString(rs.getString(1)));
                    if (g == null) { quarantined++; continue; }
                    UUID player = UUID.fromString(rs.getString(2));
                    Guild.Rank rank = Guild.Rank.valueOf(rs.getString(3));
                    // 玩家已屬於其他公會時隔離此列，避免一人兩會
                    Guild existing = manager.byPlayer(player);
                    if (existing != null && existing != g) { quarantined++; continue; }
                    g.members().put(player, rank); manager.linkLoadedPlayer(player, g.id());
                } catch (Exception e) { quarantined++; LOG.warning("GuildRaid 載入隔離壞成員列：" + e.getMessage()); }
            }
        }
        // 確保每位會長都在成員表且為 LEADER（成員列損壞時修復）
        for (Guild g : guilds.values()) {
            g.members().put(g.leader(), Guild.Rank.LEADER);
            if (manager.byPlayer(g.leader()) == null) manager.linkLoadedPlayer(g.leader(), g.id());
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT guild_id,target_id,relation FROM guild_relations"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    Guild g = guilds.get(UUID.fromString(rs.getString(1)));
                    if (g == null) { quarantined++; continue; }
                    UUID target = UUID.fromString(rs.getString(2));
                    String relation = rs.getString(3);
                    if (relation == null) { quarantined++; continue; }
                    switch (relation) {
                        case "ALLY" -> g.allies().add(target);
                        case "ENEMY" -> g.enemies().add(target);
                        case "WAR" -> g.wars().add(target);
                        default -> quarantined++;
                    }
                } catch (Exception e) { quarantined++; LOG.warning("GuildRaid 載入隔離壞關係列：" + e.getMessage()); }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT id,first_guild,second_guild,started_at,ends_at,first_score,second_score,active FROM guild_wars"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    War w = new War(UUID.fromString(rs.getString(1)), UUID.fromString(rs.getString(2)), UUID.fromString(rs.getString(3)), rs.getLong(4), rs.getLong(5));
                    if (!guilds.containsKey(w.first()) || !guilds.containsKey(w.second())) { quarantined++; continue; }
                    w.setFirstScore(rs.getInt(6)); w.setSecondScore(rs.getInt(7)); w.setActive(rs.getBoolean(8));
                    manager.putLoadedWar(w);
                } catch (Exception e) { quarantined++; LOG.warning("GuildRaid 載入隔離壞戰爭列：" + e.getMessage()); }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT guild_id,slot,item FROM guild_vault"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    Guild g = guilds.get(UUID.fromString(rs.getString(1)));
                    if (g == null) { quarantined++; continue; }
                    int slot = rs.getInt(2);
                    if (slot < 0 || slot > 45 * 64) { quarantined++; continue; } // 異常 slot 隔離，防超大陣列
                    String encoded = rs.getString(3);
                    if (encoded == null || encoded.length() > MAX_VAULT_ITEM_BASE64) { quarantined++; continue; } // 過大序列化隔離，防載入爆記憶體
                    ItemStack item = ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));
                    if (slot >= g.vaultItems().length) g.ensureVaultSize(slot + 1);
                    g.vaultItems()[slot] = item;
                } catch (Exception e) { quarantined++; LOG.warning("GuildRaid 載入隔離壞倉庫列：" + e.getMessage()); }
            }
        } catch (SQLException e) {
            // 舊資料庫尚無此表時略過；createTables 已建表，正常不應發生
            LOG.warning("GuildRaid 倉庫表載入略過：" + e.getMessage());
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT player_id,guild_chat,accept_invites,notifications FROM player_settings"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try {
                    PlayerSettings ps2 = new PlayerSettings(UUID.fromString(rs.getString(1)));
                    ps2.setGuildChat(rs.getBoolean(2)); ps2.setAcceptInvites(rs.getBoolean(3)); ps2.setNotifications(rs.getBoolean(4));
                    manager.putLoadedSettings(ps2);
                } catch (Exception e) { quarantined++; LOG.warning("GuildRaid 載入隔離壞個人設定列：" + e.getMessage()); }
            }
        } catch (SQLException e) {
            LOG.warning("GuildRaid 個人設定表載入略過：" + e.getMessage());
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT pair_key,ended_at FROM guild_war_cooldowns"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                try { manager.putLoadedWarCooldown(rs.getString(1), rs.getLong(2)); }
                catch (Exception e) { quarantined++; }
            }
        } catch (SQLException e) {
            LOG.warning("GuildRaid 宣戰冷卻表載入略過：" + e.getMessage());
        }
        if (quarantined > 0)
            LOG.warning("GuildRaid 載入完成，但隔離了 " + quarantined + " 列損壞資料（其餘資料正常載入）。");
    }

    /** 單一倉庫物品 Base64 上限（約 786KB 原始 NBT）：超過視為毒丸格，隔離該格不拖垮整表。 */
    static final int MAX_VAULT_ITEM_BASE64 = 1_048_576;
    /** 已告警的隔離 key（guildId:...），同一毒丸只告警一次，修好後清除，避免每次存檔洗版。 */
    private static final Set<String> WARNED_QUARANTINE = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static void warnQuarantineOnce(String key, String message) {
        if (WARNED_QUARANTINE.add(key)) LOG.severe(message);
    }

    private record VaultRow(int slot, String encoded) {}
    private record PreparedGuild(Guild guild, List<VaultRow> vaultRows, List<Integer> quarantinedSlots) {}

    /** 入庫前驗證公會列是否符合欄位長度/有限值；回傳問題描述，null = 可入庫。 */
    private static String guildRowProblem(Guild x) {
        if (x.name() == null || x.name().isBlank() || x.name().length() > Guild.MAX_STORED_NAME)
            return "name 長度異常（" + (x.name() == null ? "null" : x.name().length()) + " > " + Guild.MAX_STORED_NAME + "）";
        if (x.tag() == null || x.tag().isBlank() || x.tag().length() > Guild.MAX_STORED_TAG)
            return "tag 長度異常（" + (x.tag() == null ? "null" : x.tag().length()) + " > " + Guild.MAX_STORED_TAG + "）";
        if (!Double.isFinite(x.bank())) return "bank 非有限值";
        Guild.GuildHome home = x.home();
        if (home != null && (home.world() == null || home.world().length() > 128
                || !Double.isFinite(home.x()) || !Double.isFinite(home.y()) || !Double.isFinite(home.z())
                || !Float.isFinite(home.yaw()) || !Float.isFinite(home.pitch())))
            return "home 欄位異常";
        return null;
    }

    /**
     * 存檔：manager 應為深複製快照（見 GuildStorage）。
     *
     * 毒丸隔離設計（取代舊版 DELETE 全表 + 整批 batch，單列失敗全表回滾卡死）：
     * 1. 交易前先逐公會驗證欄位長度並序列化倉庫物品（大小上限
     *    {@link #MAX_VAULT_ITEM_BASE64}）；公會列異常 -> 隔離整個公會，
     *    物品異常/過大 -> 只隔離該格，皆告警一次。
     * 2. 只刪除快照中已不存在的公會（解散）；被隔離公會的 DB 舊列不動，
     *    其餘公會照常存檔，不被毒丸拖垮；毒丸修好（改名/縮短前綴）後自動恢復存檔。
     * 3. 每個公會（列+成員+關係+倉庫）一個 savepoint：未預期的 SQL 失敗
     *    只回滾該公會到 DB 舊狀態並告警，其餘公會與整體交易照常 commit。
     *    被隔離的倉庫格會保留 DB 中該格舊物品（若有），不因存檔被刪。
     * 4. 連線/commit 層級失敗仍整體 rollback 並拋出，不留下刪一半的資料。
     */
    static void save(Connection c, GuildManager manager) throws SQLException {
        // ---- 交易前預處理：驗證 + 序列化（不碰 DB） ----
        List<UUID> snapshotIds = new ArrayList<>();
        List<PreparedGuild> prepared = new ArrayList<>();
        for (Guild x : manager.all()) {
            snapshotIds.add(x.id());
            String problem = guildRowProblem(x);
            if (problem != null) {
                warnQuarantineOnce(x.id() + ":row",
                        "GuildRaid 存檔隔離毒丸公會 " + x.id() + "（" + Guild.stripColors(x.name())
                                + "）：" + problem + "。該公會本次不寫入（DB 舊資料保留），其餘公會照常存檔；"
                                + "請修正名稱/前綴後將自動恢復。");
                continue;
            }
            List<VaultRow> rows = new ArrayList<>();
            List<Integer> quarantinedSlots = new ArrayList<>();
            ItemStack[] items = x.vaultItems();
            for (int slot = 0; slot < items.length; slot++) {
                if (items[slot] == null || items[slot].getType().isAir()) continue;
                try {
                    String encoded = Base64.getEncoder().encodeToString(items[slot].serializeAsBytes());
                    if (encoded.length() > MAX_VAULT_ITEM_BASE64) {
                        quarantinedSlots.add(slot);
                        warnQuarantineOnce(x.id() + ":vault:" + slot,
                                "GuildRaid 存檔隔離過大倉庫物品：公會 " + x.id() + " 格 " + slot
                                        + " 序列化 " + encoded.length() + " 字元超過上限 "
                                        + MAX_VAULT_ITEM_BASE64 + "，該格本次不寫入（DB 舊物品保留），其餘照常存檔。");
                        continue;
                    }
                    rows.add(new VaultRow(slot, encoded));
                } catch (Throwable e) {
                    quarantinedSlots.add(slot);
                    warnQuarantineOnce(x.id() + ":vault:" + slot,
                            "GuildRaid 存檔隔離無法序列化倉庫物品：公會 " + x.id() + " 格 " + slot
                                    + "（" + e + "），該格本次不寫入（DB 舊物品保留），其餘照常存檔。");
                }
            }
            prepared.add(new PreparedGuild(x, rows, quarantinedSlots));
        }

        boolean oldAutoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        try {
            // 只刪快照中已不存在的公會（解散）；隔離中的公會在 snapshotIds 內，DB 舊列保留
            deleteNotIn(c, "guild_vault", "guild_id", snapshotIds);
            deleteNotIn(c, "guild_relations", "guild_id", snapshotIds);
            deleteNotIn(c, "guild_members", "guild_id", snapshotIds);
            deleteNotIn(c, "guilds", "id", snapshotIds);
            try (Statement clear = c.createStatement()) {
                clear.executeUpdate("DELETE FROM player_settings");
                clear.executeUpdate("DELETE FROM guild_war_cooldowns");
                clear.executeUpdate("DELETE FROM guild_wars");
            }
            for (PreparedGuild pg : prepared) saveGuild(c, pg);
            for (War x : manager.activeWars()) {
                saveRow(c, "war:" + x.id(), () -> {
                    try (PreparedStatement w = c.prepareStatement("INSERT INTO guild_wars(id,first_guild,second_guild,started_at,ends_at,first_score,second_score,active) VALUES (?,?,?,?,?,?,?,?)")) {
                        w.setString(1, x.id().toString()); w.setString(2, x.first().toString()); w.setString(3, x.second().toString());
                        w.setLong(4, x.startedAt()); w.setLong(5, x.endsAt()); w.setInt(6, x.firstScore());
                        w.setInt(7, x.secondScore()); w.setBoolean(8, x.active()); w.executeUpdate();
                    }
                });
            }
            for (PlayerSettings ps2 : manager.allSettings()) {
                saveRow(c, "settings:" + ps2.playerId(), () -> {
                    try (PreparedStatement pset = c.prepareStatement("INSERT INTO player_settings(player_id,guild_chat,accept_invites,notifications) VALUES (?,?,?,?)")) {
                        pset.setString(1, ps2.playerId().toString()); pset.setBoolean(2, ps2.guildChat());
                        pset.setBoolean(3, ps2.acceptInvites()); pset.setBoolean(4, ps2.notifications());
                        pset.executeUpdate();
                    }
                });
            }
            for (var e : manager.warCooldowns().entrySet()) {
                if (e.getKey() == null || e.getKey().length() > 73) {
                    warnQuarantineOnce("cooldown:" + e.getKey(),
                            "GuildRaid 存檔隔離異常宣戰冷卻列（pair_key 長度異常），其餘照常存檔。");
                    continue;
                }
                saveRow(c, "cooldown:" + e.getKey(), () -> {
                    try (PreparedStatement cd = c.prepareStatement("INSERT INTO guild_war_cooldowns(pair_key,ended_at) VALUES (?,?)")) {
                        cd.setString(1, e.getKey()); cd.setLong(2, e.getValue()); cd.executeUpdate();
                    }
                });
            }
            c.commit();
        } catch (Throwable e) {
            try { c.rollback(); } catch (Throwable rollbackError) { e.addSuppressed(rollbackError); }
            if (e instanceof SQLException sql) throw sql;
            if (e instanceof Error err) throw err;
            throw new SQLException("GuildRaid save failed, transaction rolled back", e);
        } finally {
            try { c.setAutoCommit(oldAutoCommit); } catch (Throwable ignored) {}
        }
    }

    private interface SqlRowWriter { void write() throws SQLException; }

    /** 單列 savepoint：失敗只回滾該列並告警，不拖垮整體交易。 */
    private static void saveRow(Connection c, String key, SqlRowWriter writer) throws SQLException {
        Savepoint sp = c.setSavepoint();
        try {
            writer.write();
            c.releaseSavepoint(sp);
        } catch (SQLException | RuntimeException e) {
            try { c.rollback(sp); } catch (SQLException rollbackError) { e.addSuppressed(rollbackError); }
            warnQuarantineOnce(key, "GuildRaid 存檔隔離失敗列 " + key + "：" + e + "，其餘資料照常存檔。");
        }
    }

    /** 單一公會 savepoint 存檔：失敗回滾到該公會 DB 舊狀態，其餘公會不受影響。 */
    private static void saveGuild(Connection c, PreparedGuild pg) throws SQLException {
        Guild x = pg.guild();
        Savepoint sp = c.setSavepoint();
        try {
            // 被隔離倉庫格：先讀出 DB 舊物品，刪後原樣寫回保留
            List<VaultRow> preserved = new ArrayList<>();
            if (!pg.quarantinedSlots().isEmpty()) {
                String marks = String.join(",", Collections.nCopies(pg.quarantinedSlots().size(), "?"));
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT slot,item FROM guild_vault WHERE guild_id=? AND slot IN (" + marks + ")")) {
                    ps.setString(1, x.id().toString());
                    for (int i = 0; i < pg.quarantinedSlots().size(); i++)
                        ps.setInt(i + 2, pg.quarantinedSlots().get(i));
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) preserved.add(new VaultRow(rs.getInt(1), rs.getString(2)));
                    }
                }
            }
            deleteWhereGuild(c, "guild_vault", x.id());
            deleteWhereGuild(c, "guild_relations", x.id());
            deleteWhereGuild(c, "guild_members", x.id());
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM guilds WHERE id=?")) {
                ps.setString(1, x.id().toString()); ps.executeUpdate();
            }
            try (PreparedStatement g = c.prepareStatement("INSERT INTO guilds(id,name,tag,leader,xp,level,kills,deaths,war_wins,war_losses,bank,friendly_fire_protection,withdraw_rank,vault_rank,home_world,home_x,home_y,home_z,home_yaw,home_pitch) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                g.setString(1, x.id().toString()); g.setString(2, x.name()); g.setString(3, x.tag()); g.setString(4, x.leader().toString());
                g.setLong(5, x.xp()); g.setInt(6, x.level()); g.setLong(7, x.kills()); g.setLong(8, x.deaths());
                g.setLong(9, x.warWins()); g.setLong(10, x.warLosses()); g.setDouble(11, x.bank());
                g.setBoolean(12, x.friendlyFireProtection()); g.setString(13, x.withdrawRank().name()); g.setString(14, x.vaultRank().name());
                Guild.GuildHome home = x.home();
                if (home == null) {
                    for (int i = 15; i <= 20; i++) g.setObject(i, null);
                } else {
                    g.setString(15, home.world()); g.setDouble(16, home.x()); g.setDouble(17, home.y());
                    g.setDouble(18, home.z()); g.setFloat(19, home.yaw()); g.setFloat(20, home.pitch());
                }
                g.executeUpdate();
            }
            try (PreparedStatement m = c.prepareStatement("INSERT INTO guild_members(guild_id,player_id,rank_name) VALUES (?,?,?)")) {
                for (var e : x.members().entrySet()) {
                    m.setString(1, x.id().toString()); m.setString(2, e.getKey().toString());
                    m.setString(3, e.getValue().name()); m.addBatch();
                }
                m.executeBatch();
            }
            try (PreparedStatement r = c.prepareStatement("INSERT INTO guild_relations(guild_id,target_id,relation) VALUES (?,?,?)")) {
                for (UUID id : x.allies()) { r.setString(1, x.id().toString()); r.setString(2, id.toString()); r.setString(3, "ALLY"); r.addBatch(); }
                for (UUID id : x.enemies()) { r.setString(1, x.id().toString()); r.setString(2, id.toString()); r.setString(3, "ENEMY"); r.addBatch(); }
                for (UUID id : x.wars()) { r.setString(1, x.id().toString()); r.setString(2, id.toString()); r.setString(3, "WAR"); r.addBatch(); }
                r.executeBatch();
            }
            try (PreparedStatement v = c.prepareStatement("INSERT INTO guild_vault(guild_id,slot,item) VALUES (?,?,?)")) {
                for (VaultRow row : pg.vaultRows()) {
                    v.setString(1, x.id().toString()); v.setInt(2, row.slot()); v.setString(3, row.encoded()); v.addBatch();
                }
                for (VaultRow row : preserved) {
                    v.setString(1, x.id().toString()); v.setInt(2, row.slot()); v.setString(3, row.encoded()); v.addBatch();
                }
                v.executeBatch();
            }
            c.releaseSavepoint(sp);
            // 存檔成功：清除此公會先前隔離告警（毒丸已修好時下次異常會再告警）
            WARNED_QUARANTINE.removeIf(k -> k.startsWith(x.id() + ":row") || k.startsWith(x.id() + ":save:")
                    || (k.startsWith(x.id() + ":vault:")
                        && pg.quarantinedSlots().stream().noneMatch(s -> k.equals(x.id() + ":vault:" + s))));
        } catch (SQLException | RuntimeException e) {
            try { c.rollback(sp); } catch (SQLException rollbackError) { e.addSuppressed(rollbackError); }
            warnQuarantineOnce(x.id() + ":save:" + e.getClass().getSimpleName() + ":" + e.getMessage(),
                    "GuildRaid 存檔隔離失敗公會 " + x.id() + "（" + Guild.stripColors(x.name()) + "）："
                            + e + "。該公會保留 DB 舊資料，其餘公會照常存檔。");
        }
    }

    private static void deleteWhereGuild(Connection c, String table, UUID guildId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + table + " WHERE guild_id=?")) {
            ps.setString(1, guildId.toString()); ps.executeUpdate();
        }
    }

    /** 刪除欄位值不在 ids 內的列（解散公會清理）；ids 空 = 全刪。 */
    private static void deleteNotIn(Connection c, String table, String column, List<UUID> ids) throws SQLException {
        if (ids.isEmpty()) {
            try (Statement s = c.createStatement()) { s.executeUpdate("DELETE FROM " + table); }
            return;
        }
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        try (PreparedStatement ps = c.prepareStatement(
                "DELETE FROM " + table + " WHERE " + column + " NOT IN (" + marks + ")")) {
            for (int i = 0; i < ids.size(); i++) ps.setString(i + 1, ids.get(i).toString());
            ps.executeUpdate();
        }
    }
}
