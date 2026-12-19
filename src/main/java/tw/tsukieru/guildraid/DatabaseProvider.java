package tw.tsukieru.guildraid;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public interface DatabaseProvider extends AutoCloseable {
    void connect() throws SQLException;
    Connection getConnection() throws SQLException;
    void createTables() throws SQLException;
    void load(GuildManager manager) throws SQLException;
    void save(GuildManager manager) throws SQLException;
    String type();
    @Override void close();

    static DatabaseProvider create(GuildRaidPlugin plugin, GuildManager manager) {
        String type = plugin.getConfig().getString("database.type", "SQLITE").trim().toUpperCase();
        return switch (type) {
            case "MYSQL", "MARIADB" -> new MySqlDatabase(plugin);
            case "SQLITE" -> new SqliteDatabase(plugin);
            default -> throw new IllegalArgumentException("database.type must be SQLITE or MYSQL, got: " + type);
        };
    }
}
