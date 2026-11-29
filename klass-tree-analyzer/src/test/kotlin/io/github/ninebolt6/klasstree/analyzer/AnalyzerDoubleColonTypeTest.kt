package io.github.ninebolt6.klasstree.analyzer

import io.github.ninebolt6.klasstree.graph.EdgeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AnalyzerDoubleColonTypeTest {
    @Test
    fun `generic double colon receivers produce type references`() {
        val source =
            """
                package com.example

                import kotlin.reflect.KClass

                class Op<T> {
                    fun and(other: Op<T>): Op<T> = this
                }

                class Arg
                class Box<T> {
                    fun take(other: Box<T>): Box<T> = this
                }

                val parsed: Set<KClass<*>> = emptySet()

                class Use {
                    val names = parsed.map(KClass<*>::simpleName)
                    fun combine(xs: List<Op<Boolean>>) =
                        xs.reduce(Op<Boolean>::and)
                    fun combineQualified(xs: List<Op<Boolean>>) =
                        xs.reduce(com.example.Op<Boolean>::and)
                    fun combineNested(xs: List<Box<List<Arg>>>) =
                        xs.reduce(com.example.Box<List<Arg>>::take)
                }

            """
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to source,
                ),
            )

        val typeReference =
            assertNotNull(edge(result.graph, "com.example.Use", "com.example.Op", EdgeKind.TYPE_REFERENCE))
        val lines = source.trimIndent().lines()
        val directLine = lines.indexOfFirst { it.contains("xs.reduce(Op<Boolean>::and") } + 1
        val qualifiedLine = lines.indexOfFirst { it.contains("xs.reduce(com.example.Op<Boolean>::and") } + 1
        assertEquals(1, typeReference.callSites.count { it.line == directLine })
        assertEquals(1, typeReference.callSites.count { it.line == qualifiedLine })
        val boxReference =
            assertNotNull(edge(result.graph, "com.example.Use", "com.example.Box", EdgeKind.TYPE_REFERENCE))
        val nestedLine = lines.indexOfFirst { it.contains("xs.reduce(com.example.Box<List<Arg>>::take") } + 1
        assertEquals(1, boxReference.callSites.count { it.line == nestedLine })
        assertNotNull(edge(result.graph, "com.example.Use", "com.example.Op", EdgeKind.CALLABLE_REFERENCE))
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `generic outer nested class receivers produce type references`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                class Outer<T> {
                    inner class Inner {
                        fun method() = 1
                    }
                }

                class Use {
                    val reference = Outer<String>.Inner::method
                }
                """,
                ),
            )

        assertNotNull(edge(result.graph, "com.example.Use", "com.example.Outer.Inner", EdgeKind.TYPE_REFERENCE))
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `nested generic receiver qualifiers count one source resolution`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                class Arg
                class Outer<T> {
                    inner class Middle<U> {
                        inner class Inner {
                            fun take() = 1
                        }
                    }
                }

                class Use {
                    val reference = Outer<Arg>.Middle<Arg>.Inner::take
                }
                """,
                ),
            )

        assertNotNull(edge(result.graph, "com.example.Use", "com.example.Outer.Middle.Inner", EdgeKind.TYPE_REFERENCE))
        assertEquals(result.graph.edges.sumOf { it.callSites.size }, result.stats.resolution.resolvedSource)
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `static fields in generic double colon receivers are not type references`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Holder.java" to """
                package com.example;

                public class Holder<T> {
                    public static final int VALUE = 1;
                }
                """,
                    "Model.kt" to """
                package com.example

                class Use {
                    val reference = Holder<String>.VALUE::class
                }
                """,
                ),
            )

        assertNotNull(edge(result.graph, "com.example.Use", "com.example.Holder", EdgeKind.PROPERTY_ACCESS))
        assertNull(edge(result.graph, "com.example.Use", "com.example.Holder", EdgeKind.TYPE_REFERENCE))
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `generic invocation receivers of double colon keep constructor calls`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                class Arg
                class Box<T>
                typealias Alias<T> = Box<T>

                class Use {
                    val direct = Box<Arg>()::class
                    val aliased = Alias<Arg>()::class
                }
                """,
                ),
            )

        val constructors =
            assertNotNull(edge(result.graph, "com.example.Use", "com.example.Box", EdgeKind.CONSTRUCTOR_CALL))
        assertEquals(2, constructors.callSites.size)
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `trailing lambda invocation receivers of double colon keep constructor calls`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                class Box<T>(val block: () -> T)

                class Use {
                    val instance = Box<String> { "s" }::class
                }
                """,
                ),
            )

        assertNotNull(edge(result.graph, "com.example.Use", "com.example.Box", EdgeKind.CONSTRUCTOR_CALL))
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }

    @Test
    fun `external generic double colon receivers count as external rather than skipped`() {
        fun resolutionFor(receiver: String) =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                class Use {
                    val value = $receiver::class
                }
                """,
                ),
            ).stats.resolution

        val external = resolutionFor("Array<Byte>")
        val missing = resolutionFor("Missing<Byte>")
        assertEquals(0, external.unresolved)
        assertEquals(1, missing.unresolved)
        assertEquals(1, external.resolvedExternal - missing.resolvedExternal)
    }
}
