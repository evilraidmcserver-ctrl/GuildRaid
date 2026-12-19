plugins {
    java
}

group = "tw.tsukieru"
version = "2.3.0"
description = "Guild system built for anarchy / raid Minecraft servers"

repositories {
    maven { name = "papermc"; url = uri("https://repo.papermc.io/repository/maven-public/") }
    maven { name = "opencollab"; url = uri("https://repo.opencollab.dev/main/") }
    maven { name = "placeholderapi"; url = uri("https://repo.extendedclip.com/content/repositories/placeholderapi/") }
    maven { name = "jitpack"; url = uri("https://jitpack.io") }
    mavenCentral()
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.2.build.+")
    compileOnly("org.geysermc.geyser:api:2.10.0-SNAPSHOT")
    compileOnly("org.geysermc.floodgate:api:2.2.5-SNAPSHOT")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1")
    compileOnly("me.clip:placeholderapi:2.11.6")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

// SQLite/MySQL drivers are declared as Paper plugin libraries in plugin.yml.
// They are intentionally NOT shaded into GuildRaid.jar.
