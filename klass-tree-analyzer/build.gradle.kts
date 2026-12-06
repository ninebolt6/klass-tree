plugins {
    kotlin("jvm")
}

dependencies {
    implementation(project(":klass-tree-graph-core"))

    // Analysis API runtime dependencies must remain isolated from the Gradle plugin classpath.
    compileOnly(libs.kotlin.analysis.api)
    compileOnly(libs.kotlin.analysis.api.implementation)

    testImplementation(libs.kotlin.analysis.api)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter.api)
}

kotlin {
    jvmToolchain(25)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
}
