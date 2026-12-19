package tw.tsukieru.guildraid;

import java.sql.*;
import java.util.*;
import org.bukkit.inventory.ItemStack;

final class SqlDatabaseCodec {
    private SqlDatabaseCodec() {}

    static void load(Connection c, GuildManager manager) throws SQLException {
        manager.clear();
        Map<UUID, Guild> guilds = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id,name,tag,leader,xp,level,kills,deaths,war_wins,war_losses,bank,friendly_fire_protection,withdraw_rank,vault_rank FROM guilds"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                UUID id = UUID.fromString(rs.getString(1));
                Guild g = new Guild(id, rs.getString(2), rs.getString(3), UUID.fromString(rs.getString(4)));
                g.setXp(rs.getLong(5)); g.setLevel(rs.getInt(6)); g.setKills(rs.getLong(7)); g.setDeaths(rs.getLong(8)); g.setWarWins(rs.getLong(9)); g.setWarLosses(rs.getLong(10)); g.setBank(rs.getDouble(11));
                g.setFriendlyFireProtection(rs.getBoolean(12));
                try { g.setWithdrawRank(Guild.Rank.valueOf(rs.getString(13))); } catch (Exception ignored) {}
                try { g.setVaultRank(Guild.Rank.valueOf(rs.getString(14))); } catch (Exception ignored) {}
                guilds.put(id, g);
                manager.putLoaded(g);
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT guild_id,player_id,rank_name FROM guild_members"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Guild g = guilds.get(UUID.fromString(rs.getString(1)));
                if (g == null) continue;
                UUID player = UUID.fromString(rs.getString(2));
                try { g.members().put(player, Guild.Rank.valueOf(rs.getString(3))); manager.linkLoadedPlayer(player, g.id()); } catch (IllegalArgumentException ignored) {}
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT guild_id,target_id,relation FROM guild_relations"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Guild g = guilds.get(UUID.fromString(rs.getString(1)));
                if (g == null) continue;
                UUID target = UUID.fromString(rs.getString(2));
                switch (rs.getString(3)) {
                    case "ALLY" -> g.allies().add(target);
                    case "ENEMY" -> g.enemies().add(target);
                    case "WAR" -> g.wars().add(target);
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT id,first_guild,second_guild,started_at,ends_at,first_score,second_score,active FROM guild_wars"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                War w = new War(UUID.fromString(rs.getString(1)), UUID.fromString(rs.getString(2)), UUID.fromString(rs.getString(3)), rs.getLong(4), rs.getLong(5));
                w.setFirstScore(rs.getInt(6)); w.setSecondScore(rs.getInt(7)); w.setActive(rs.getBoolean(8));
                manager.putLoadedWar(w);
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT guild_id,slot,item FROM guild_vault"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Guild g = guilds.get(UUID.fromString(rs.getString(1)));
                if (g == null) continue;
                int slot = rs.getInt(2);
                if (slot < 0) continue;
                if (slot >= g.vaultItems().length) g.ensureVaultSize(slot + 1);
                try { g.vaultItems()[slot] = ItemStack.deserializeBytes(Base64.getDecoder().decode(rs.getString(3))); }
                catch (Exception ignored) {}
            }
        } catch (SQLException ignored) { /* 舊資料庫尚無此表時略過 */ }
        try (PreparedStatement ps = c.prepareStatement("SELECT player_id,guild_chat,accept_invites,notifications FROM player_settings"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                PlayerSettings ps2 = new PlayerSettings(UUID.fromString(rs.getString(1)));
                ps2.setGuildChat(rs.getBoolean(2)); ps2.setAcceptInvites(rs.getBoolean(3)); ps2.setNotifications(rs.getBoolean(4));
                manager.putLoadedSettings(ps2);
            }
        } catch (SQLException ignored) { }
    }

    static void save(Connection c, GuildManager manager) throws SQLException {
        boolean oldAutoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        try (Statement clear = c.createStatement()) {
            clear.executeUpdate("DELETE FROM guild_vault");
            clear.executeUpdate("DELETE FROM player_settings");
            clear.executeUpdate("DELETE FROM guild_relations");
            clear.executeUpdate("DELETE FROM guild_members");
            clear.executeUpdate("DELETE FROM guild_wars");
            clear.executeUpdate("DELETE FROM guilds");
        }
        try (PreparedStatement g = c.prepareStatement("INSERT INTO guilds(id,name,tag,leader,xp,level,kills,deaths,war_wins,war_losses,bank,friendly_fire_protection,withdraw_rank,vault_rank) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)");
             PreparedStatement m = c.prepareStatement("INSERT INTO guild_members(guild_id,player_id,rank_name) VALUES (?,?,?)");
             PreparedStatement r = c.prepareStatement("INSERT INTO guild_relations(guild_id,target_id,relation) VALUES (?,?,?)");
             PreparedStatement v = c.prepareStatement("INSERT INTO guild_vault(guild_id,slot,item) VALUES (?,?,?)");
             PreparedStatement pset = c.prepareStatement("INSERT INTO player_settings(player_id,guild_chat,accept_invites,notifications) VALUES (?,?,?,?)");
             PreparedStatement w = c.prepareStatement("INSERT INTO guild_wars(id,first_guild,second_guild,started_at,ends_at,first_score,second_score,active) VALUES (?,?,?,?,?,?,?,?)")) {
            for (Guild x : manager.all()) {
                g.setString(1, x.id().toString()); g.setString(2, x.name()); g.setString(3, x.tag()); g.setString(4, x.leader().toString());
                g.setLong(5, x.xp()); g.setInt(6, x.level()); g.setLong(7, x.kills()); g.setLong(8, x.deaths()); g.setLong(9, x.warWins()); g.setLong(10, x.warLosses()); g.setDouble(11, x.bank()); g.setBoolean(12, x.friendlyFireProtection()); g.setString(13, x.withdrawRank().name()); g.setString(14, x.vaultRank().name()); g.addBatch();
                ItemStack[] items = x.vaultItems();
                for (int slot = 0; slot < items.length; slot++) {
                    if (items[slot] == null || items[slot].getType().isAir()) continue;
                    v.setString(1, x.id().toString()); v.setInt(2, slot);
                    v.setString(3, Base64.getEncoder().encodeToString(items[slot].serializeAsBytes())); v.addBatch();
                }
                for (var e : x.members().entrySet()) { m.setString(1,x.id().toString()); m.setString(2,e.getKey().toString()); m.setString(3,e.getValue().name()); m.addBatch(); }
                for (UUID id : x.allies()) { r.setString(1,x.id().toString()); r.setString(2,id.toString()); r.setString(3,"ALLY"); r.addBatch(); }
                for (UUID id : x.enemies()) { r.setString(1,x.id().toString()); r.setString(2,id.toString()); r.setString(3,"ENEMY"); r.addBatch(); }
                for (UUID id : x.wars()) { r.setString(1,x.id().toString()); r.setString(2,id.toString()); r.setString(3,"WAR"); r.addBatch(); }
            }
            for (War x : manager.activeWars()) {
                w.setString(1,x.id().toString()); w.setString(2,x.first().toString()); w.setString(3,x.second().toString()); w.setLong(4,x.startedAt()); w.setLong(5,x.endsAt()); w.setInt(6,x.firstScore()); w.setInt(7,x.secondScore()); w.setBoolean(8,x.active()); w.addBatch();
            }
            for (PlayerSettings ps2 : manager.allSettings()) {
                pset.setString(1, ps2.playerId().toString()); pset.setBoolean(2, ps2.guildChat());
                pset.setBoolean(3, ps2.acceptInvites()); pset.setBoolean(4, ps2.notifications()); pset.addBatch();
            }
            g.executeBatch(); m.executeBatch(); r.executeBatch(); w.executeBatch(); v.executeBatch(); pset.executeBatch();
            c.commit();
        } catch (SQLException e) {
            c.rollback(); throw e;
        } finally {
            c.setAutoCommit(oldAutoCommit);
        }
    }
}
