package io.github.ninebolt6.klasstree.analyzer

import io.github.ninebolt6.klasstree.graph.EdgeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class AnalyzerKotlinResolutionStatsTest {
    @Test
    fun `invoking receiver-typed function property records property access without unresolved`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                class Holder(val cb: () -> Unit, val f: Holder.() -> Int)
                """,
                    "Uses.kt" to """
                package com.example

                class Uses {
                    fun use(h: Holder) {
                        h.cb()
                        h.f()
                    }
                }
                """,
                ),
            )

        val edge =
            assertNotNull(edge(result.graph, "com.example.Uses", "com.example.Holder", EdgeKind.PROPERTY_ACCESS))
        assertEquals(2, edge.callSites.size)
        assertEquals(
            result.graph.edges.sumOf { it.callSites.size } + result.stats.resolution.selfEdgesSkipped,
            result.stats.resolution.resolvedSource,
        )
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `unresolvable kotlin call still counts as unresolved`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Uses.kt" to """
                package com.example

                class Holder(val cb: () -> Unit, val value: Int)
                class Uses {
                    fun use(h: Holder) {
                        missing()
                        h.cb(1)
                        h.value()
                    }
                }
                """,
                ),
            )

        assertEquals(3, result.stats.resolution.unresolved)
    }

    @Test
    fun `unresolvable kotlin property references count as unresolved`() {
        val bare =
            analyze(
                module(
                    ":app:main",
                    "Uses.kt" to """
                package com.example

                class Uses {
                    val value = missing
                }
                """,
                ),
            )
        assertEquals(1, bare.stats.resolution.unresolved)

        val qualified =
            analyze(
                module(
                    ":app:main",
                    "Uses.kt" to """
                package com.example

                class Holder
                class Uses {
                    fun use(h: Holder) = h.missing
                }
                """,
                ),
            )
        assertEquals(1, qualified.stats.resolution.unresolved)

        val safeQualified =
            analyze(
                module(
                    ":app:main",
                    "Uses.kt" to """
                package com.example

                class Holder
                class Uses {
                    fun use(h: Holder?) = h?.missing
                }
                """,
                ),
            )
        assertEquals(1, safeQualified.stats.resolution.unresolved)

        val packageQualified =
            analyze(
                module(
                    ":app:main",
                    "Uses.kt" to """
                package com.example

                class Uses {
                    val value = com.example.missing
                }
                """,
                ),
            )
        assertEquals(1, packageQualified.stats.resolution.unresolved)
    }

    @Test
    fun `valid locals parameters and property accesses do not count as unresolved`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example.model

                class Holder(var prop: Int)
                """,
                    "Uses.kt" to """
                package com.example.use

                import com.example.model.Holder

                class Uses {
                    fun use(param: Int, h: Holder, nh: Holder?, items: List<Int>, pair: Pair<Int, Int>) {
                        val local = param
                        var mutableLocal = local
                        mutableLocal = 2
                        mutableLocal += 1
                        mutableLocal++
                        val mapped = items.map { it + 1 }.map { x -> x * 2 }
                        for (item in mapped) {
                            println(item)
                        }
                        val (first, second) = pair
                        try {
                            val sum = first + second + h.prop + (nh?.prop ?: 0)
                            h.prop = sum
                            h.prop += 1
                        } catch (e: RuntimeException) {
                            println(e)
                        }
                        val bound = h.prop::toString
                        val templated = "${'$'}local ${'$'}{h.prop} ${'$'}bound"
                        with(h) {
                            println(prop)
                            println(templated)
                        }
                    }
                }
                """,
                ),
            )

        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `valid package qualifiers and class literals do not count as unresolved`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example.model

                val topProp: Int = 1

                enum class Color { RED }

                class Outer {
                    class Inner {
                        fun method() = 1
                    }

                    companion object {
                        const val TAG = "outer"
                    }
                }
                """,
                    "Uses.kt" to """
                package com.example.use

                import com.example.model.Color
                import com.example.model.Outer

                class Uses {
                    fun use() {
                        val top = com.example.model.topProp
                        val empty = kotlin.collections.emptyList<Int>()
                        val color = Color.RED
                        val tag = Outer.TAG
                        val companionTag = Outer.Companion.TAG
                        val klass1 = Outer::class
                        val klass2 = com.example.model.Outer::class
                        val klass3 = Outer.Inner::class
                        val ref = Outer.Inner::method
                        java.lang.System.out.println(
                            listOf(top, empty, color, tag, companionTag, klass1, klass2, klass3, ref),
                        )
                    }
                }
                """,
                ),
            )

        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
        assertNotNull(edge(result.graph, "com.example.use.Uses", "com.example.model.Outer", EdgeKind.TYPE_REFERENCE))
        assertNotNull(
            edge(result.graph, "com.example.use.Uses", "com.example.model.Outer.Inner", EdgeKind.CALLABLE_REFERENCE),
        )
    }
}
