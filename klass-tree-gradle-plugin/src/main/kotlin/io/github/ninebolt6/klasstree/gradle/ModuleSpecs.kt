package io.github.ninebolt6.klasstree.gradle

import io.github.ninebolt6.klasstree.graph.ModuleSpec

internal object ModuleSpecs {
    fun build(candidates: List<AnalysisModuleCandidate>): List<ModuleSpec> {
        val sortedCandidates = candidates.sortedBy { it.moduleId }
        val includedIds = sortedCandidates.map { it.moduleId }.toSet()
        val uniqueModuleNames =
            sortedCandidates
                .groupBy { it.moduleName }
                .flatMap { (moduleName, group) ->
                    group.mapIndexed { index, candidate ->
                        val suffix = if (index == 0) "" else "_${index + 1}"
                        candidate.moduleId to moduleName + suffix
                    }
                }.toMap()

        return sortedCandidates.map { candidate ->
            val dependencyIds =
                buildSet {
                    addAll(candidate.associatedModuleIds)
                    addAll(candidate.projectDependencyPaths.map { moduleId(it, "main") })
                    if (candidate.sourceSetName != "main") {
                        add(moduleId(candidate.projectPath, "main"))
                    }
                }
            val uniqueModuleName = uniqueModuleNames.getValue(candidate.moduleId)

            ModuleSpec(
                id = candidate.moduleId,
                projectPath = candidate.projectPath,
                sourceSetName = candidate.sourceSetName,
                moduleName = uniqueModuleName,
                sourceRoots = candidate.sourceRoots,
                classpath = candidate.classpath,
                dependencies =
                    dependencyIds
                        .filter { it != candidate.moduleId && it in includedIds }
                        .sorted(),
            )
        }
    }
}

internal fun moduleId(
    projectPath: String,
    sourceSetName: String,
): String = (if (projectPath == ":") ":" else "$projectPath:") + sourceSetName
