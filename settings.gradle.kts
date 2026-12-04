plugins {
    id("com.gradleup.nmcp.settings") version "1.6.2"
}

rootProject.name = "pluginbase"

nmcpSettings {
    centralPortal {
        username = providers.gradleProperty("centralPortalUsername")
        password = providers.gradleProperty("centralPortalPassword")
        publishingType = "AUTOMATIC"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
        maven("https://s01.oss.sonatype.org/content/repositories/snapshots/")
        maven("https://repo.codemc.org/repository/maven-public")
        maven("https://libraries.minecraft.net/")
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}

include(
    "pluginbase-core",
    "pluginbase-sql",
    "pluginbase-mongo",
    "pluginbase-games",
    "pluginbase-redis"
)
