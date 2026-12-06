plugins {
    kotlin("jvm")
}

dependencies {
    api(project(":klass-tree-graph-core"))

    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(25)
}

tasks.test {
    useJUnitPlatform()
}
