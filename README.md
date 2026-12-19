# GuildRaid 2.0.0

A polished Guild / War system for anarchy-style Minecraft raid servers.

## UI
- Java Edition: native Paper 26.2 Dialog dashboard.
- Bedrock Edition: Floodgate/Cumulus SimpleForm dashboard.
- Sound feedback for open/click/success/error/invite/kill/war/level-up/leave.

## Gameplay
- Guild create / invite / accept / leave / kick / promote / demote / transfer.
- Guild level + XP + member cap scaling.
- Raid Score ranking.
- Guild K/D + War W/L + win rate.
- Guild Bank using Vault economy.
- Ally / Enemy diplomacy.
- Guild War with kill points and configurable score target/time limit.
- Automatic war resolution on timeout or score cap.
- Friendly-fire protection.
- PlaceholderAPI placeholders.

## Database
Only two database modes are supported:
- SQLite
- MySQL / MariaDB through MySQL Connector/J

Drivers are declared with Paper's `libraries` support and are NOT shaded into the plugin JAR.

## Build
Requires Java 25 and Gradle. `./gradlew build` produces `build/libs/GuildRaid-2.0.0.jar`.

The supplied environment did not contain Java 25/Gradle, so the final JAR was not falsely represented as locally compiled here.
