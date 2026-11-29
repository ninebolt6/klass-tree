package io.github.ninebolt6.klasstree.gradle

import java.io.File

// Gradle classloaders include compiler jars that conflict with the standalone analyzer.
internal object PluginClasspath {
    fun resolve(): List<File> {
        val loader = KlassTreePlugin::class.java.classLoader
        val representativeClasses =
            listOfNotNull(
                io.github.ninebolt6.klasstree.graph.AnalysisSpec::class.java,
                kotlinx.serialization.json.Json::class.java,
                kotlinx.serialization.KSerializer::class.java,
                runCatching {
                    Class.forName("io.github.ninebolt6.klasstree.analyzer.AnalyzerMainKt", false, loader)
                }.getOrNull(),
            )
        val files =
            representativeClasses
                .mapNotNull { type ->
                    type.protectionDomain
                        ?.codeSource
                        ?.location
                        ?.let { location ->
                            try {
                                File(location.toURI())
                            } catch (_: Exception) {
                                null
                            }
                        }
                }.distinct()

        return files
            .filter { it.exists() }
            .sortedBy { it.absolutePath }
    }
}
