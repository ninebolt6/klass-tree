package io.github.ninebolt6.klasstree.gradle

// Maven Central rate-limits shared CI IPs. Test fixtures try Google's mirror first and
// keep mavenCentral() as a fallback for artifacts that have not reached the mirror yet.
const val MAVEN_CENTRAL_MIRROR_REPOSITORY =
    "maven(\"https://maven-central.storage-download.googleapis.com/maven2/\")"
