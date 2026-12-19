# Database notes

GuildRaid 2.0.0 only supports SQLite and MySQL-compatible servers.

SQLite is the default and stores the database in the plugin data folder.
MySQL configuration lives in `config.yml` under `database.mysql`.

Paper loads the two JDBC drivers from Maven Central through the `libraries` section in `plugin.yml`, so the drivers are not inside GuildRaid.jar.
