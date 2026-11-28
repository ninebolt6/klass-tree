package io.github.ninebolt6.klasstree.analyzer

import io.github.ninebolt6.klasstree.graph.EdgeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AnalyzerFirLazyResolutionTest {
    @Test
    fun `annotated constructor parameters resolve without lazy phase errors`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Article.kt" to """
                package com.example

                class ArticleId

                data class Article(
                    @java.lang.Deprecated
                    val articleId: ArticleId,
                )
                """,
                ),
            )

        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
        assertEquals(0, result.stats.resolution.unresolved)
        assertTrue(result.stats.resolution.resolvedExternal > 0)
        assertNotNull(edge(result.graph, "com.example.Article", "com.example.ArticleId", EdgeKind.TYPE_REFERENCE))
    }

    @Test
    fun `annotated constructor parameter types respect module dependencies`() {
        val result =
            analyze(
                module(":first:main", "ArticleId.kt" to "package com.example\nclass ArticleId"),
                module(":second:main", "ArticleId.kt" to "package com.example\nclass ArticleId"),
                module(
                    ":app:main",
                    "Article.kt" to """
                package com.example

                data class Article(
                    @java.lang.Deprecated
                    val articleId: ArticleId,
                )
                """,
                    dependencies = listOf(":first:main"),
                ),
            )

        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
        val article = result.graph.nodes.single { it.module == "app" && it.name == "Article" }
        val firstArticleId = result.graph.nodes.single { it.module == "first" && it.name == "ArticleId" }
        val secondArticleId = result.graph.nodes.single { it.module == "second" && it.name == "ArticleId" }
        val targets =
            result.graph.edges
                .filter { it.from == article.id && it.kind == EdgeKind.TYPE_REFERENCE }
                .map { it.to }
        assertEquals(listOf(firstArticleId.id), targets)
        assertTrue(secondArticleId.id !in targets)
    }
}
