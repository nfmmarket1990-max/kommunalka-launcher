package com.kommunalka.launcher

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LayoutTest {
    private val ids = (0 until 105).map { "app$it" }.toSet()
    private fun checkGrid(g: Map<Int, Cell>, expected: Set<String>) {
        val seen = hashSetOf<Int>()
        val content = g.values.flatMap { it.ids }
        assertEquals(expected, content.toSet())
        assertEquals(expected.size, content.size)
        for ((key, c) in g) {
            val cells = Layout.area(key, c.span)
            assertEquals(c.span.w * c.span.h, cells.size)
            for (p in cells) assertTrue(seen.add(p))
            if (key < 0) assertFalse(c.folder)
            else assertTrue(cells.all { it / PAGE == key / PAGE })
        }
    }
    @Test fun noLimitAndNoDuplicates() {
        val g = Layout.reconcile(emptyMap(), ids, true)
        assertEquals(7, Home(grid = g).pages)
        assertEquals(4, g.keys.count { it < 0 })
        assertEquals(g, Layout.reconcile(g, ids, false))
        checkGrid(g, ids)
    }
    @Test fun rightBottomExpansionAndRemoval() {
        var g = Layout.reconcile(emptyMap(), ids, true)
        g = Layout.move(g, 14, 15)
        g = Layout.resize(g, 15, Span.LARGE)
        assertEquals(Span.LARGE, g.getValue(10).span)
        assertEquals(10, Layout.owner(g, 15))
        checkGrid(g, ids)
        val remove = g.getValue(10).ids.first()
        g = Layout.reconcile(g, ids - remove, false)
        assertFalse(g.getValue(10).folder)
        assertEquals(Span.SMALL, g.getValue(10).span)
        checkGrid(g, ids - remove)
    }
    @Test fun extractAndDockSwap() {
        var g = Layout.reconcile(emptyMap(), ids, true)
        val first = g.getValue(0)
        g = Layout.move(g, 0, -1)
        assertEquals(first, g[-1])
        g = Layout.move(g, 3, 1)
        g = Layout.move(g, 2, 1)
        g = Layout.resize(g, 1, Span.WIDE)
        val id = g.getValue(1).ids.first()
        g = Layout.extract(g, 1, id)
        assertTrue(g.values.any { it.ids == listOf(id) })
        checkGrid(g, ids)
    }
    @Test fun repeatedMovesAndResizes() {
        val random = Random(31)
        var g = Layout.reconcile(emptyMap(), ids, true)
        repeat(400) {
            val key = g.keys.random(random)
            val item = g.getValue(key)
            g = when {
                item.folder && random.nextBoolean() -> Layout.resize(g, key, Span.values().random(random))
                item.folder && random.nextBoolean() -> Layout.extract(g, key, item.ids.last())
                else -> Layout.move(g, key, random.nextInt(-4, 112))
            }
            checkGrid(g, ids)
        }
    }
}
