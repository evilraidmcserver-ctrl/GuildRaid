package tw.tsukieru.guildraid;

import java.sql.*;
import java.util.*;

final class SqlDatabaseCodec {
    private SqlDatabaseCodec() {}

    static void load(Connection c, GuildManager manager) throws SQLException {
        manager.clear();
        Map<UUID, Guild> guilds = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id,name,tag,leader,xp,level,kills,deaths,war_wins,war_losses,bank FROM guilds"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                UUID id = UUID.fromString(rs.getString(1));
                Guild g = new Guild(id, rs.getString(2), rs.getString(3), UUID.fromString(rs.getString(4)));
                g.setXp(rs.getLong(5)); g.setLevel(rs.getInt(6)); g.setKills(rs.getLong(7)); g.setDeaths(rs.getLong(8)); g.setWarWins(rs.getLong(9)); g.setWarLosses(rs.getLong(10)); g.setBank(rs.getDouble(11));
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
    }

    static void save(Connection c, GuildManager manager) throws SQLException {
        boolean oldAutoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        try (Statement clear = c.createStatement()) {
            clear.executeUpdate("DELETE FROM guild_relations");
            clear.executeUpdate("DELETE FROM guild_members");
            clear.executeUpdate("DELETE FROM guild_wars");
            clear.executeUpdate("DELETE FROM guilds");
        }
        try (PreparedStatement g = c.prepareStatement("INSERT INTO guilds(id,name,tag,leader,xp,level,kills,deaths,war_wins,war_losses,bank) VALUES (?,?,?,?,?,?,?,?,?,?,?)");
             PreparedStatement m = c.prepareStatement("INSERT INTO guild_members(guild_id,player_id,rank_name) VALUES (?,?,?)");
             PreparedStatement r = c.prepareStatement("INSERT INTO guild_relations(guild_id,target_id,relation) VALUES (?,?,?)");
             PreparedStatement w = c.prepareStatement("INSERT INTO guild_wars(id,first_guild,second_guild,started_at,ends_at,first_score,second_score,active) VALUES (?,?,?,?,?,?,?,?)")) {
            for (Guild x : manager.all()) {
                g.setString(1, x.id().toString()); g.setString(2, x.name()); g.setString(3, x.tag()); g.setString(4, x.leader().toString());
                g.setLong(5, x.xp()); g.setInt(6, x.level()); g.setLong(7, x.kills()); g.setLong(8, x.deaths()); g.setLong(9, x.warWins()); g.setLong(10, x.warLosses()); g.setDouble(11, x.bank()); g.addBatch();
                for (var e : x.members().entrySet()) { m.setString(1,x.id().toString()); m.setString(2,e.getKey().toString()); m.setString(3,e.getValue().name()); m.addBatch(); }
                for (UUID id : x.allies()) { r.setString(1,x.id().toString()); r.setString(2,id.toString()); r.setString(3,"ALLY"); r.addBatch(); }
                for (UUID id : x.enemies()) { r.setString(1,x.id().toString()); r.setString(2,id.toString()); r.setString(3,"ENEMY"); r.addBatch(); }
                for (UUID id : x.wars()) { r.setString(1,x.id().toString()); r.setString(2,id.toString()); r.setString(3,"WAR"); r.addBatch(); }
            }
            for (War x : manager.activeWars()) {
                w.setString(1,x.id().toString()); w.setString(2,x.first().toString()); w.setString(3,x.second().toString()); w.setLong(4,x.startedAt()); w.setLong(5,x.endsAt()); w.setInt(6,x.firstScore()); w.setInt(7,x.secondScore()); w.setBoolean(8,x.active()); w.addBatch();
            }
            g.executeBatch(); m.executeBatch(); r.executeBatch(); w.executeBatch();
            c.commit();
        } catch (SQLException e) {
            c.rollback(); throw e;
        } finally {
            c.setAutoCommit(oldAutoCommit);
        }
    }
}
