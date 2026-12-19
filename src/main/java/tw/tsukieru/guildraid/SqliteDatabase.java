package tw.tsukieru.guildraid;

import java.io.File;
import java.sql.*;

public final class SqliteDatabase implements DatabaseProvider {
    private final GuildRaidPlugin plugin;
    private Connection connection;

    public SqliteDatabase(GuildRaidPlugin plugin) { this.plugin = plugin; }

    @Override public void connect() throws SQLException {
        plugin.getDataFolder().mkdirs();
        File file = new File(plugin.getDataFolder(), "guildraid.db");
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC driver is not available. Check plugin libraries.", e);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        connection.setAutoCommit(true);
    }

    @Override public Connection getConnection() throws SQLException {
        if (connection == null || connection.isClosed()) connect();
        return connection;
    }

    @Override public void createTables() throws SQLException { SqlDatabaseSchema.create(getConnection()); }
    @Override public void load(GuildManager manager) throws SQLException { SqlDatabaseCodec.load(getConnection(), manager); }
    @Override public void save(GuildManager manager) throws SQLException { SqlDatabaseCodec.save(getConnection(), manager); }
    @Override public String type() { return "SQLite"; }
    @Override public void close() { if (connection != null) try { connection.close(); } catch (SQLException ignored) {} }
}
