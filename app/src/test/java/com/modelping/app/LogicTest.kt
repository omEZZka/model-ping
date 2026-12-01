package com.modelping.app

import com.modelping.app.data.ModelResult
import com.modelping.app.data.endpoint
import com.modelping.app.data.selectBatch
import com.modelping.app.data.sortResults
import org.junit.Assert.assertEquals
import org.junit.Test

class LogicTest {
    @Test
    fun sortsFastestFirstAndFailedLast() {
        val results = listOf(
            ModelResult("slow", 900),
            ModelResult("failed", error = "HTTP 401"),
            ModelResult("fast", 120),
        )
        assertEquals(listOf("fast", "slow", "failed"), sortResults(results).map { it.model })
    }

    @Test
    fun buildsEndpointWithoutDoubleSlashes() {
        assertEquals("https://api.example.com/v1/models", endpoint("https://api.example.com/v1/", "/models"))
    }

    @Test
    fun rotatesBatchesWithoutRepeatingEarly() {
        val models = (0 until 120).map { "model-$it" }
        assertEquals(models.take(50), selectBatch(models, 50, 0))
        assertEquals(models.drop(50).take(50), selectBatch(models, 50, 1))
        assertEquals(models.drop(100) + models.take(10), selectBatch(models, 50, 2))
    }
}
