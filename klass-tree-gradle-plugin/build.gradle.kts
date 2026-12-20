plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    `java-gradle-plugin`
}

val testPluginClasspath = configurations.create("testPluginClasspath")

dependencies {
    implementation(project(":klass-tree-graph-core"))
    implementation(project(":klass-tree-graph-dot"))
    implementation(project(":klass-tree-analyzer"))

    // The consuming build supplies the Kotlin Gradle plugin API at runtime.
    compileOnly(libs.kotlin.gradle.plugin.api)

    testImplementation(kotlin("test"))
    testImplementation(gradleTestKit())
    testImplementation(libs.junit.jupiter.api)
    add(testPluginClasspath.name, libs.kotlin.gradle.plugin)
}

gradlePlugin {
    plugins {
        create("klassTree") {
            id = "io.github.ninebolt6.klass-tree"
            implementationClass = "io.github.ninebolt6.klasstree.gradle.KlassTreePlugin"
            displayName = "klass-tree"
            description = "Outputs a source-level Kotlin dependency graph for a multi-module Gradle build."
        }
    }
}

kotlin {
    jvmToolchain(25)
}

val ratchetTestClass = "io.github.ninebolt6.klasstree.gradle.KlassTreeRatchetFunctionalTest"
val coreFunctionalTestClasses =
    listOf(
        "io.github.ninebolt6.klasstree.gradle.KlassTreeFunctionalTest",
        "io.github.ninebolt6.klasstree.gradle.KlassTreeClasspathFunctionalTest",
    )
val testShard = providers.gradleProperty("testShard").orNull

fun TestFilter.includeCoreFunctionalTests() {
    coreFunctionalTestClasses.forEach { includeTestsMatching(it) }
}

fun TestFilter.excludeShardedFunctionalTests() {
    excludeTestsMatching(ratchetTestClass)
    coreFunctionalTestClasses.forEach { excludeTestsMatching(it) }
}

tasks.test {
    useJUnitPlatform()
    filter {
        when (testShard) {
            null -> Unit
            "ratchet" -> includeTestsMatching(ratchetTestClass)
            "core-functional" -> includeCoreFunctionalTests()
            "supporting" -> excludeShardedFunctionalTests()
            else -> throw GradleException("Unknown testShard '$testShard'")
        }
    }
}

tasks.pluginUnderTestMetadata {
    pluginClasspath.from(testPluginClasspath)
}
