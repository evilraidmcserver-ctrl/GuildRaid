package tw.tsukieru.guildraid;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

final class SqlDatabaseSchema {
    private SqlDatabaseSchema() {}

    static void create(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guilds (id VARCHAR(36) PRIMARY KEY, name VARCHAR(64) NOT NULL, tag VARCHAR(16) NOT NULL, leader VARCHAR(36) NOT NULL, xp BIGINT NOT NULL, level INT NOT NULL, kills BIGINT NOT NULL, deaths BIGINT NOT NULL, war_wins BIGINT NOT NULL, war_losses BIGINT NOT NULL, bank DOUBLE NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_members (guild_id VARCHAR(36) NOT NULL, player_id VARCHAR(36) NOT NULL, rank_name VARCHAR(16) NOT NULL, PRIMARY KEY (guild_id, player_id), FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_relations (guild_id VARCHAR(36) NOT NULL, target_id VARCHAR(36) NOT NULL, relation VARCHAR(16) NOT NULL, PRIMARY KEY (guild_id, target_id, relation), FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_wars (id VARCHAR(36) PRIMARY KEY, first_guild VARCHAR(36) NOT NULL, second_guild VARCHAR(36) NOT NULL, started_at BIGINT NOT NULL, ends_at BIGINT NOT NULL, first_score INT NOT NULL, second_score INT NOT NULL, active BOOLEAN NOT NULL)");
            addColumnIfMissing(c, "guilds", "war_wins", "BIGINT NOT NULL DEFAULT 0");
            addColumnIfMissing(c, "guilds", "war_losses", "BIGINT NOT NULL DEFAULT 0");
            addColumnIfMissing(c, "guilds", "friendly_fire_protection", "BOOLEAN NOT NULL DEFAULT TRUE");
            addColumnIfMissing(c, "guilds", "withdraw_rank", "VARCHAR(16) NOT NULL DEFAULT 'OFFICER'");
            addColumnIfMissing(c, "guilds", "vault_rank", "VARCHAR(16) NOT NULL DEFAULT 'MEMBER'");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_vault (guild_id VARCHAR(36) NOT NULL, slot INT NOT NULL, item MEDIUMTEXT NOT NULL, PRIMARY KEY (guild_id, slot), FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS player_settings (player_id VARCHAR(36) PRIMARY KEY, guild_chat BOOLEAN NOT NULL DEFAULT FALSE, accept_invites BOOLEAN NOT NULL DEFAULT TRUE, notifications BOOLEAN NOT NULL DEFAULT TRUE)");
        }
    }

    private static void addColumnIfMissing(Connection c, String table, String column, String definition) throws SQLException {
        try (var ps = c.getMetaData().getDatabaseProductName().toLowerCase().contains("mysql")
                ? c.prepareStatement("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?")
                : c.prepareStatement("SELECT COUNT(*) FROM pragma_table_info(?) WHERE name = ?")) {
            ps.setString(1, table); ps.setString(2, column);
            try (var rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) == 0) {
                    try (var s = c.createStatement()) { s.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition); }
                }
            }
        }
    }
}
