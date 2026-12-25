plugins {
    id("pluginbase-conventions")
    `java-test-fixtures`
}

dependencies {
    compileOnly(libs.authlib)
    compileOnly(libs.brigadier)
    compileOnly(libs.adventure.api)
    compileOnly(libs.adventure.text.minimessage)
    compileOnly(libs.adventure.text.serializer.legacy)

    implementation(libs.bundles.lamp)
    implementation(libs.xseries)
    implementation(libs.expiringmap)

    testFixturesApi(libs.paper.api)
    testFixturesApi(libs.mockbukkit)
    testFixturesApi(libs.junit.jupiter)
    testFixturesCompileOnly(libs.jspecify)
}

tasks.shadowJar {
    relocate("revxrsal.commands", "dev.demeng.pluginbase.lib.lamp")
    relocate("com.cryptomorin.xseries", "dev.demeng.pluginbase.lib.xseries")
    relocate("net.jodah.expiringmap", "dev.demeng.pluginbase.lib.expiringmap")

    exclude("com/cryptomorin/xseries/SkullCacheListener*")
    exclude("com/cryptomorin/xseries/NoteBlockMusic*")
}
