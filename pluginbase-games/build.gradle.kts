plugins {
    id("pluginbase-conventions")
}

dependencies {
    compileOnly(project(":pluginbase-core"))

    testImplementation(project(":pluginbase-core"))
    testImplementation(testFixtures(project(":pluginbase-core")))
}
