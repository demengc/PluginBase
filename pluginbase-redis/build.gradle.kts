plugins {
    id("pluginbase-conventions")
}

dependencies {
    compileOnly(project(":pluginbase-core"))

    implementation(libs.jedis)
    implementation(libs.commons.pool2)

    testImplementation(project(":pluginbase-core"))
    testImplementation(testFixtures(project(":pluginbase-core")))
}

tasks.shadowJar {
    dependencies {
        include(dependency("redis.clients:jedis"))
        include(dependency("redis.clients.authentication:redis-authx-core"))
        include(dependency("org.apache.commons:commons-pool2"))
        include(dependency("org.json:json"))
    }

    relocate("redis.clients.jedis", "dev.demeng.pluginbase.redis.lib.jedis")
    relocate("redis.clients.authentication", "dev.demeng.pluginbase.redis.lib.authx")
    relocate("org.apache.commons.pool", "dev.demeng.pluginbase.redis.lib.commonspool")
    relocate("org.json", "dev.demeng.pluginbase.redis.lib.json")
}
