package io.github.ninebolt6.klasstree.analyzer

import io.github.ninebolt6.klasstree.graph.EdgeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AnalyzerFirLazyResolutionTest {
    @Test
    fun `annotated constructor parameters resolve without lazy phase errors`() {
        val externalFixtureClasses =
            classpathEntries().first {
                it.replace('\\', '/').endsWith("classes/java/test")
            }
        val result =
            analyze(
                module(
                    ":app:main",
                    "Article.kt" to """
                package com.example

                class ArticleId

                data class Article(
                    @fixtures.BsonId
                    val articleId: ArticleId,
                )
                """,
                    extraClasspath = listOf(externalFixtureClasses),
                ),
            )

        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
        assertEquals(0, result.stats.resolution.unresolved)
        assertTrue(result.stats.resolution.resolvedExternal > 0)
        assertNotNull(edge(result.graph, "com.example.Article", "com.example.ArticleId", EdgeKind.TYPE_REFERENCE))
    }
}
