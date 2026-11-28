package io.github.ninebolt6.klasstree.analyzer

import io.github.ninebolt6.klasstree.graph.EdgeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AnalyzerAnnotationResolutionTest {
    @Test
    fun `nested type-use annotations resolve through the annotation class`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                @Target(AnnotationTarget.TYPE)
                annotation class Marker(val value: Int)
                class Box<T>

                class Use<T> {
                    val marked: Box<@Marker(1) T>? = null
                    fun variance(): Box<@UnsafeVariance T>? = null
                }
                """,
                ),
            )

        assertNotNull(edge(result.graph, "com.example.Use", "com.example.Marker", EdgeKind.ANNOTATION))
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `kotlin internal compiler annotations resolve through symbol lookup`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                @file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
                package com.example

                import kotlin.internal.LowPriorityInOverloadResolution

                class Use {
                    @LowPriorityInOverloadResolution
                    fun f(x: String) = x
                }
                """,
                ),
            )

        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `opted in experimental annotations resolve despite missing compiler arguments`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                @RequiresOptIn
                annotation class ExperimentalApi

                @ExperimentalApi
                annotation class ExperimentalMarker

                @ExperimentalMarker
                class Annotated
                """,
                ),
            )

        assertNotNull(
            edge(result.graph, "com.example.Annotated", "com.example.ExperimentalMarker", EdgeKind.ANNOTATION),
        )
        assertEquals(0, result.stats.resolution.unresolved)
    }

    @Test
    fun `wrongly qualified kotlin internal annotations stay unresolved`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                @file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
                package com.example

                import kotlin.internal.LowPriorityInOverloadResolution

                class Use {
                    @missing.LowPriorityInOverloadResolution
                    fun f(x: String) = x
                }
                """,
                ),
            )

        assertEquals(1, result.stats.resolution.unresolved)
    }

    @Test
    fun `type arguments inside annotation class literals produce type references`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                annotation class Marker(val value: kotlin.reflect.KClass<*>)
                class Arg

                @Marker(Array<Arg>::class)
                class Annotated
                """,
                ),
            )

        assertNotNull(edge(result.graph, "com.example.Annotated", "com.example.Arg", EdgeKind.TYPE_REFERENCE))
    }

    @Test
    fun `annotation typealias with invalid arguments stays unresolved`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                annotation class Marker(val value: Int)
                typealias Alias = Marker

                @Alias("bad")
                class Annotated
                """,
                ),
            )

        assertNull(edge(result.graph, "com.example.Annotated", "com.example.Marker", EdgeKind.ANNOTATION))
        assertEquals(1, result.stats.resolution.unresolved)
    }
}
