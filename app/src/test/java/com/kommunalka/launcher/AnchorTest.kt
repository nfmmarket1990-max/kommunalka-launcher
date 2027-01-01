package com.kommunalka.launcher
import org.junit.Test
import org.junit.Assert.assertEquals

class AnchorTest {
    @Test fun allShapesAndBoundaries() {
        for (span in Span.values()) for (anchor in -4 until PAGE*3) {
            val area = Layout.area(anchor,span)
            if (area.isEmpty()) continue
            val grid = mapOf(anchor to Cell(listOf("one","two"),span))
            for (hit in -4..PAGE*3) {
                val expected: Int? = if (hit in area) anchor else null
                assertEquals(expected, Layout.owner(grid,hit))
            }
        }
    }
}
