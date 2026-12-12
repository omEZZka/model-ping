package com.modelping.app

import com.modelping.app.data.StressTest
import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    @Test
    fun stressTestHasThreeMarkers() {
        val t = StressTest.create(5000)
        assertEquals(3, t.markers.size)
        assertTrue(t.prompt.contains(t.markers[0]))
        assertTrue(t.prompt.contains(t.markers[1]))
        assertTrue(t.prompt.contains(t.markers[2]))
    }

    @Test
    fun markersPassWhenAllPresent() {
        val t = StressTest.create(5000)
        val text = t.markers[0] + "\n" + "слово ".repeat(300) + "\n" + t.markers[1] + "\n" + "слово ".repeat(300) + "\n" + t.markers[2]
        val check = t.check(text, 5000, "stop")
        assertTrue(check.markersOk)
        assertEquals(3, check.found)
        assertTrue(check.finished)
        assertTrue(check.tokensOk)
    }

    @Test
    fun markersFailWhenMissing() {
        val t = StressTest.create(5000)
        val text = t.markers[0] + "\n" + "слово ".repeat(600)
        val check = t.check(text, 2000, "length")
        assertFalse(check.markersOk)
        assertFalse(check.tokensOk)
        assertFalse(check.finished)
    }
}
