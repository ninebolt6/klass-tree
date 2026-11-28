package io.github.ninebolt6.klasstree.analyzer

import io.github.ninebolt6.klasstree.graph.EdgeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class AnalyzerOperatorTest {
    @Test
    fun `collects supertype constructor arguments and ignores non-callable operators`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Model.kt" to """
                package com.example

                class Helper {
                    fun h() = 1
                }

                object Counter {
                    var value = 0
                }

                open class Base(val n: Int)

                class Mid : Base(Helper().h())

                class Uses(val m: Mid) {
                    fun a() = m is Mid
                    fun b(x: Mid?) = x ?: m
                    fun c(x: Mid?) = x as Mid
                    fun d(a: Boolean, b: Boolean) = a && b
                    fun e(x: Mid?) = x!!.toString()
                    fun f(x: Mid) = x === m
                    fun g(x: Mid) = x !== m
                    fun assign() {
                        Counter.value = 1
                    }
                }
                """,
                ),
            )

        assertNotNull(edge(result.graph, "com.example.Mid", "com.example.Helper", EdgeKind.CONSTRUCTOR_CALL))
        assertNotNull(edge(result.graph, "com.example.Mid", "com.example.Helper", EdgeKind.FUNCTION_CALL))
        assertNotNull(edge(result.graph, "com.example.Mid", "com.example.Base", EdgeKind.INHERITANCE))
        assertNotNull(edge(result.graph, "com.example.Uses", "com.example.Counter", EdgeKind.PROPERTY_ACCESS))
        assertEquals(0, result.stats.resolution.unresolved)
        assertEquals(emptyList(), result.stats.resolution.analysisErrors)
    }
}
