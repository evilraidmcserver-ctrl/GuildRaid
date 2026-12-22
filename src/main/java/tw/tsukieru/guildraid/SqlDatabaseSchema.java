package tw.tsukieru.guildraid;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Logger;

final class SqlDatabaseSchema {
    private static final Logger LOG = Logger.getLogger("GuildRaid");
    private SqlDatabaseSchema() {}

    private static boolean isMysql(Connection c) throws SQLException {
        String product = c.getMetaData().getDatabaseProductName().toLowerCase();
        return product.contains("mysql") || product.contains("mariadb");
    }

    static void create(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guilds (id VARCHAR(36) PRIMARY KEY, name VARCHAR(64) NOT NULL, tag VARCHAR(32) NOT NULL, leader VARCHAR(36) NOT NULL, xp BIGINT NOT NULL, level INT NOT NULL, kills BIGINT NOT NULL, deaths BIGINT NOT NULL, war_wins BIGINT NOT NULL, war_losses BIGINT NOT NULL, bank DOUBLE NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_members (guild_id VARCHAR(36) NOT NULL, player_id VARCHAR(36) NOT NULL, rank_name VARCHAR(16) NOT NULL, PRIMARY KEY (guild_id, player_id), FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_relations (guild_id VARCHAR(36) NOT NULL, target_id VARCHAR(36) NOT NULL, relation VARCHAR(16) NOT NULL, PRIMARY KEY (guild_id, target_id, relation), FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_wars (id VARCHAR(36) PRIMARY KEY, first_guild VARCHAR(36) NOT NULL, second_guild VARCHAR(36) NOT NULL, started_at BIGINT NOT NULL, ends_at BIGINT NOT NULL, first_score INT NOT NULL, second_score INT NOT NULL, active BOOLEAN NOT NULL)");
            addColumnIfMissing(c, "guilds", "war_wins", "BIGINT NOT NULL DEFAULT 0");
            addColumnIfMissing(c, "guilds", "war_losses", "BIGINT NOT NULL DEFAULT 0");
            addColumnIfMissing(c, "guilds", "friendly_fire_protection", "BOOLEAN NOT NULL DEFAULT TRUE");
            addColumnIfMissing(c, "guilds", "withdraw_rank", "VARCHAR(16) NOT NULL DEFAULT 'OFFICER'");
            addColumnIfMissing(c, "guilds", "vault_rank", "VARCHAR(16) NOT NULL DEFAULT 'MEMBER'");
            // 公會家點：可為 NULL = 尚未設定
            addColumnIfMissing(c, "guilds", "home_world", "VARCHAR(128)");
            addColumnIfMissing(c, "guilds", "home_x", "DOUBLE");
            addColumnIfMissing(c, "guilds", "home_y", "DOUBLE");
            addColumnIfMissing(c, "guilds", "home_z", "DOUBLE");
            addColumnIfMissing(c, "guilds", "home_yaw", "FLOAT");
            addColumnIfMissing(c, "guilds", "home_pitch", "FLOAT");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_vault (guild_id VARCHAR(36) NOT NULL, slot INT NOT NULL, item MEDIUMTEXT NOT NULL, PRIMARY KEY (guild_id, slot), FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS guild_war_cooldowns (pair_key VARCHAR(73) PRIMARY KEY, ended_at BIGINT NOT NULL)");
            // 毒丸修復：前綴含色碼可達 21 字元（可見 5 + 8 色碼），舊表 tag VARCHAR(16)
            // 在 MySQL strict mode 會讓整批存檔交易失敗；既有表加寬到 32（name 同理保底 64）。
            widenColumnIfNeeded(c, "guilds", "tag", 32, "VARCHAR(32) NOT NULL");
            widenColumnIfNeeded(c, "guilds", "name", 64, "VARCHAR(64) NOT NULL");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS player_settings (player_id VARCHAR(36) PRIMARY KEY, guild_chat BOOLEAN NOT NULL DEFAULT FALSE, accept_invites BOOLEAN NOT NULL DEFAULT TRUE, notifications BOOLEAN NOT NULL DEFAULT TRUE)");
        }
    }

    private static void addColumnIfMissing(Connection c, String table, String column, String definition) throws SQLException {
        try (var ps = isMysql(c)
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

    /**
     * MySQL/MariaDB 既有表欄位加寬 migration（SQLite 不強制 VARCHAR 長度，無需處理）。
     * 查 information_schema 目前長度，不足才 ALTER；失敗直接拋出讓啟用中止，
     * 避免帶著會毒丸存檔的舊 schema 繼續跑（資料未被覆寫，可人工 ALTER 後重啟）。
     */
    private static void widenColumnIfNeeded(Connection c, String table, String column,
                                            int minLength, String definition) throws SQLException {
        if (!isMysql(c)) return;
        Long current = null;
        try (var ps = c.prepareStatement(
                "SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.columns "
                + "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?")) {
            ps.setString(1, table); ps.setString(2, column);
            try (var rs = ps.executeQuery()) {
                if (rs.next()) {
                    long v = rs.getLong(1);
                    if (!rs.wasNull()) current = v;
                }
            }
        }
        if (current == null || current >= minLength) return;
        try (Statement s = c.createStatement()) {
            s.executeUpdate("ALTER TABLE " + table + " MODIFY COLUMN " + column + " " + definition);
        }
        LOG.info("GuildRaid 資料庫 migration：" + table + "." + column
                + " 已由 VARCHAR(" + current + ") 加寬為 VARCHAR(" + minLength + ")。");
    }
}
