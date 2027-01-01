package com.kommunalka.launcher

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

const val COLS = 4
const val ROWS = 4
const val PAGE = COLS * ROWS
val dockSlots = (-4..-1).toList()

@androidx.compose.runtime.Immutable
enum class Span(val w: Int, val h: Int) {
    SMALL(1, 1), WIDE(2, 1), LARGE(2, 2);
    override fun toString() = "${w}×${h}"
}
@androidx.compose.runtime.Immutable
data class Entry(val id: String, val label: String)
@androidx.compose.runtime.Immutable
data class Cell(val ids: List<String>, val span: Span = Span.SMALL) {
    val folder get() = ids.size > 1
}
@androidx.compose.runtime.Immutable
data class Home(val apps: Map<String, Entry> = emptyMap(), val grid: Map<Int, Cell> = emptyMap(),
                val revision: Int = 0, val ready: Boolean = false) {
    val pages: Int = (grid.keys.maxOrNull() ?: 0).coerceAtLeast(0) / PAGE + 1
}

// A folder owns its entire rectangle. Only its top-left anchor is persisted.
object Layout {
    fun area(pos: Int, s: Span): List<Int> {
        if (pos < 0) return if (pos in dockSlots && s == Span.SMALL) listOf(pos) else emptyList()
        if (pos % COLS + s.w > COLS || pos % PAGE / COLS + s.h > ROWS) return emptyList()
        return List(s.w * s.h) { pos + it % s.w + it / s.w * COLS }
    }
    fun owner(g: Map<Int, Cell>, pos: Int): Int? {
        if (pos in g) return pos
        if (pos < 0) return null
        val column = pos % COLS
        val row = pos % PAGE / COLS
        if (column > 0 && (g[pos - 1]?.span?.w ?: 0) > 1) return pos - 1
        if (row > 0 && (g[pos - COLS]?.span?.h ?: 0) > 1) return pos - COLS
        if (column > 0 && row > 0 && g[pos - COLS - 1]?.span == Span.LARGE) return pos - COLS - 1
        return null
    }
    private fun fit(pos: Int, s: Span): Int {
        if (pos < 0) return pos
        return pos / PAGE * PAGE + (pos % PAGE / COLS).coerceAtMost(ROWS - s.h) * COLS +
            (pos % COLS).coerceAtMost(COLS - s.w)
    }
    // Reserve the requested location first; relocate only items that overlap.
    fun pack(items: List<Pair<Int, Cell>>): Map<Int, Cell> {
        val occupied = hashSetOf<Int>()
        val result = linkedMapOf<Int, Cell>()
        val pending = mutableListOf<Pair<Int, Cell>>()
        fun place(pos: Int, cell: Cell): Boolean {
            val a = area(pos, cell.span)
            if (a.isEmpty() || a.any { it in occupied }) return false
            occupied.addAll(a)
            result[pos] = cell
            return true
        }
        for ((key, cell) in items) {
            if (key == Int.MIN_VALUE || !place(fit(key, cell.span), cell)) pending.add(key to cell)
        }
        val cursors = mutableMapOf<Span, Int>()
        for ((key, cell) in pending) {
            var pos = if (key >= 0) key / PAGE * PAGE else cursors[cell.span] ?: 0
            while (!place(pos, cell)) pos++
            if (key < 0) cursors[cell.span] = pos + 1
        }
        // Remove entirely empty pages while preserving the positions within each page.
        val pages = result.keys.filter { it >= 0 }.map { it / PAGE }.distinct().sorted().withIndex().associate { it.value to it.index }
        return result.mapKeys { (i, _) -> if (i < 0) i else pages.getValue(i / PAGE) * PAGE + i % PAGE }
    }
    fun reconcile(saved: Map<Int, Cell>, apps: Set<String>, initial: Boolean): Map<Int, Cell> {
        val used = hashSetOf<String>()
        val items = saved.toSortedMap().mapNotNull { (key, c) ->
            val ids = c.ids.filter { it in apps && used.add(it) }
            if (ids.isEmpty()) null else key to Cell(ids, if (ids.size == 1) Span.SMALL else c.span)
        }.toMutableList()
        val missing = apps.filter { it !in used }
        missing.forEachIndexed { n, id ->
            val slot = if (initial && n < 4) dockSlots[n] else Int.MIN_VALUE
            items.add(slot to Cell(listOf(id)))
        }
        return pack(items)
    }
    fun move(g: Map<Int, Cell>, src: Int, pos: Int): Map<Int, Cell> {
        val item = g[src] ?: return g
        val dst = owner(g, pos) ?: pos
        if (dst == src) return g
        val other = g[dst]
        if (dst < 0 && item.folder) return g
        val remaining = (g - src - dst).toList()
        if (dst >= 0 && !item.folder && other != null && (src >= 0 || other.folder)) {
            return pack(listOf(dst to other.copy(ids = other.ids + item.ids)) + remaining)
        }
        val changes = mutableListOf(dst to item)
        if (other != null) changes.add(src to other)
        return pack(changes + remaining)
    }
    fun resize(g: Map<Int, Cell>, key: Int, span: Span): Map<Int, Cell> {
        val folder = g[key] ?: return g
        if (!folder.folder || key < 0) return g
        return pack(listOf(key to folder.copy(span = span)) + (g - key).toList())
    }
    fun extract(g: Map<Int, Cell>, key: Int, id: String): Map<Int, Cell> {
        val folder = g[key] ?: return g
        if (!folder.folder || id !in folder.ids) return g
        val rest = folder.ids - id
        return pack((g - key).toList() + listOf(key to Cell(rest, if (rest.size == 1) Span.SMALL else folder.span),
            Int.MIN_VALUE to Cell(listOf(id))))
    }
}

@androidx.compose.runtime.Stable
class HomeModel(private val app: Application) : AndroidViewModel(app) {
    internal val depot = GlyphDepot()

    private val prefs = app.getSharedPreferences("desktop", 0)
    val state = MutableStateFlow(Home())
    private var loading: Job? = null
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private fun read(): Map<Int, Cell> {
        val legacy = !prefs.contains("pages_v4")
        val raw = prefs.getString(if (legacy) "grid" else "pages_v4", null) ?: return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val items = mutableListOf<Pair<Int, Cell>>()
        for (k in root.keys()) {
            val key = k.toIntOrNull() ?: continue
            if (key !in -4..1000000) continue
            val o = root.optJSONObject(k) ?: continue
            val a = o.optJSONArray("apps") ?: continue
            val ids = List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }
            val pos = if (legacy && key in 35..38) key - 39 else key
            val span = Span.values().firstOrNull { it.name == o.optString("span") } ?: Span.SMALL
            if (ids.isNotEmpty()) {
                if (pos < 0) {
                    items.add(pos to Cell(ids.take(1)))
                    ids.drop(1).forEach { items.add(Int.MIN_VALUE to Cell(listOf(it))) }
                } else items.add(pos to Cell(ids, if (ids.size > 1) span else Span.SMALL))
            }
        }
        return Layout.pack(items)
    }
    private fun save(grid: Map<Int, Cell>, base: Home = state.value) {
        val root = JSONObject()
        for ((key, c) in grid) root.put(key.toString(), JSONObject().put("apps", JSONArray(c.ids)).put("span", c.span.name))
        prefs.edit().putString("pages_v4", root.toString()).apply()
        state.value = base.copy(grid = grid)
    }
    fun refresh() {
        loading?.cancel()
        loading = viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                val pm = app.packageManager
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .filter { it.activityInfo.packageName != app.packageName || it.activityInfo.name == SettingsActivity::class.java.name }
                    .map { info ->
                        val a = info.activityInfo
                        Entry(ComponentName(a.packageName, a.name).flattenToString(),
                            runCatching { info.loadLabel(pm).toString() }.getOrDefault(a.packageName))
                    }.sortedBy { it.label.lowercase() }.associateBy { it.id }
            }
            if (apps.isEmpty()) return@launch
            val old = state.value
            val grid = if (old.ready) old.grid else read()
            val first = !old.ready && !prefs.contains("pages_v4") && grid.isEmpty()
            cache.evictAll()
            save(Layout.reconcile(grid, apps.keys, first), Home(apps = apps, ready = true, revision = old.revision + 1))
        }
    }
    fun move(src: Int, pos: Int) = save(Layout.move(state.value.grid, src, pos))
    fun resize(key: Int, span: Span) = save(Layout.resize(state.value.grid, key, span))
    fun extract(key: Int, id: String) = save(Layout.extract(state.value.grid, key, id))
    suspend fun icon(id: String, revision: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$revision:$id"
        cache.get(key) ?: runCatching {
            val component = requireNotNull(ComponentName.unflattenFromString(id))
            val d = app.packageManager.getActivityIcon(component).mutate()
            val image = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 144, 144)
            d.draw(Canvas(image))
            cache.put(key, image)
            image
        }.getOrNull()
    }
}

// Continuous across the pager's half-page index change, bounded on long desktops.
internal fun cameraTravel(index: Int, fraction: Float): Float {
    val phase = (index.toDouble() + fraction.toDouble()) * 0.72
    return (0.78 * kotlin.math.sin(phase) + 0.36 * kotlin.math.sin(phase * 0.5)).toFloat()
}
