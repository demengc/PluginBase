plugins {
    id("pluginbase-conventions")
    `java-test-fixtures`
}

dependencies {
    compileOnly(libs.adventure.api)
    compileOnly(libs.adventure.text.minimessage)
    compileOnly(libs.adventure.text.serializer.legacy)

    implementation(project(":pluginbase-time"))
    implementation(libs.bundles.lamp)

    testFixturesApi(libs.paper.api)
    testFixturesApi(libs.mockbukkit)
    testFixturesApi(libs.junit.jupiter)
    testFixturesCompileOnly(libs.jspecify)
}

tasks.shadowJar {
    relocate("revxrsal.commands", "dev.demeng.pluginbase.lib.lamp")
}

publishing.publications.named<MavenPublication>("shadow") {
    artifact(tasks.named("testFixturesJar"))
}
