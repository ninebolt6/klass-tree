package io.github.ninebolt6.klasstree.analyzer

import kotlin.test.Test
import kotlin.test.assertEquals

class AnalyzerJavaResolutionStatsTest {
    @Test
    fun `unresolvable java property references count as unresolved`() {
        val result =
            analyze(
                module(
                    ":app:main",
                    "Main.java" to """
                    package com.example;
                    public class Main {
                        int value = missing;
                    }
                """,
                ),
            )

        assertEquals(1, result.stats.resolution.unresolved)
    }
}
