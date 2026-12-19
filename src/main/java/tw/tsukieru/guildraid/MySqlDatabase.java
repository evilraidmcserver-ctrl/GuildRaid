package tw.tsukieru.guildraid;

import java.sql.*;

public final class MySqlDatabase implements DatabaseProvider {
    private final GuildRaidPlugin plugin;
    private Connection connection;

    public MySqlDatabase(GuildRaidPlugin plugin) { this.plugin = plugin; }

    @Override public void connect() throws SQLException {
        String host = plugin.getConfig().getString("database.mysql.host", "127.0.0.1");
        int port = plugin.getConfig().getInt("database.mysql.port", 3306);
        String db = plugin.getConfig().getString("database.mysql.database", "guildraid");
        String user = plugin.getConfig().getString("database.mysql.username", "root");
        String pass = plugin.getConfig().getString("database.mysql.password", "");
        boolean ssl = plugin.getConfig().getBoolean("database.mysql.ssl", false);
        String url = "jdbc:mysql://" + host + ":" + port + "/" + db
            + "?useSSL=" + ssl + "&serverTimezone=UTC&characterEncoding=utf8mb4";
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("MySQL JDBC driver is not available. Check plugin libraries.", e);
        }
        connection = DriverManager.getConnection(url, user, pass);
        connection.setAutoCommit(true);
    }

    @Override public Connection getConnection() throws SQLException {
        if (connection == null || connection.isClosed()) connect();
        return connection;
    }

    @Override public void createTables() throws SQLException { SqlDatabaseSchema.create(getConnection()); }
    @Override public void load(GuildManager manager) throws SQLException { SqlDatabaseCodec.load(getConnection(), manager); }
    @Override public void save(GuildManager manager) throws SQLException { SqlDatabaseCodec.save(getConnection(), manager); }
    @Override public String type() { return "MySQL/MariaDB"; }
    @Override public void close() { if (connection != null) try { connection.close(); } catch (SQLException ignored) {} }
}
