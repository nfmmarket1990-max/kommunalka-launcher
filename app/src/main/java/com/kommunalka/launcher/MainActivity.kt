@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.kommunalka.launcher

import android.content.*
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[HomeModel::class.java] }
    private var homePress by mutableIntStateOf(0)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            model.refresh()
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        setContent { LauncherTheme(this) { Desktop(model, homePress) } }
    }
    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
        model.refresh()
    }
    override fun onStop() {
        unregisterReceiver(receiver)
        super.onStop()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePress++
    }
}

internal fun Context.openSafely(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure {
        Toast.makeText(this, "Не удалось открыть приложение", Toast.LENGTH_SHORT).show()
    }
}
private fun Context.launchApp(id: String) {
    ComponentName.unflattenFromString(id)?.let { openSafely(Intent.makeMainActivity(it)) }
}
private fun Context.hub() = openSafely(Intent(this, SettingsActivity::class.java))
private enum class Panel { NONE, FIND, SHADE, FOLDER }

// All coordinates are local to the same inset-safe root, including the floating drag image.
@androidx.compose.runtime.Immutable
private data class Geometry(val width: Float, val header: Float, val row: Float,
                            val dockY: Float, val dockHeight: Float, val inset: Float, val footer: Float) {
    val col get() = width / COLS
    fun slot(p: Offset, page: Int): Int? {
        if (p.x < 0f || p.x >= width) return null
        val x = (p.x / col).toInt().coerceIn(0, COLS - 1)
        return when {
            p.y >= header && p.y < header + row * ROWS -> page * PAGE + ((p.y - header) / row).toInt() * COLS + x
            p.y >= dockY && p.y < dockY + dockHeight -> dockSlots[x]
            else -> null
        }
    }
    fun direct(p: Offset, anchor: Int, c: Cell): String? {
        if (!c.folder) return c.ids.first()
        val x = p.x - anchor % COLS * col - inset
        val y = p.y - header - (anchor % PAGE / COLS) * row - inset
        val w = col * c.span.w - 2 * inset
        val h = row * c.span.h - 2 * inset
        if (x < 0 || x >= w || y < 0 || y >= h) return null
        val n = when (c.span) {
            Span.SMALL -> return null
            Span.WIDE -> (4 * x / w).toInt().takeIf { it < 3 } ?: return null
            Span.LARGE -> {
                if (y >= h - footer) return null
                (if (y < (h - footer) / 2) 0 else 2) + (if (x < w / 2) 0 else 1)
            }
        }
        return c.ids.getOrNull(n)
    }
}

// Read in the initial pass: the pager keeps horizontal motion until long-press capture.
private fun Modifier.homeGestures(onTap: (Offset) -> Unit, onHold: (Offset) -> Boolean,
    onDrag: (Offset) -> Unit, onRelease: (Offset, Boolean) -> Unit,
    onVertical: (Boolean) -> Unit, onAbort: () -> Unit): Modifier = pointerInput(Unit) {
    try {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val start = down.position
            val slop = viewConfiguration.touchSlop
            var end = start
            var lifted = false
            var multi = false
            val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id }
                    if (c == null || e.changes.size > 1 || c.isConsumed) { multi = true; break }
                    end = c.position
                    if (!c.pressed) { lifted = true; break }
                    if ((end - start).getDistance() > slop) {
                        if (abs(end.y - start.y) > abs(end.x - start.x)) c.consume()
                        break
                    }
                }
                true
            }
            if (multi) return@awaitEachGesture
            if (lifted) {
                if ((end - start).getDistance() <= slop) onTap(start)
                return@awaitEachGesture
            }
            val held = moved == null
            if (held && !onHold(start)) return@awaitEachGesture
            if (!held && abs(end.x - start.x) >= abs(end.y - start.y)) return@awaitEachGesture
            var dragging = false
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id }
                if (c == null || e.changes.size > 1) { onAbort(); break }
                end = c.position
                c.consume()
                if (held && (end - start).getDistance() > slop) {
                    dragging = true
                    onDrag(end)
                }
                if (!c.pressed) {
                    if (held) onRelease(end, dragging)
                    else if (abs(end.y - start.y) > slop * 3 && abs(end.y - start.y) > abs(end.x - start.x)) {
                        onVertical(end.y < start.y)
                    }
                    break
                }
            }
        }
    } finally { onAbort() }
}

@Composable
private fun Desktop(model: HomeModel, homePress: Int) {
    val home by model.state.collectAsState()
    val ctx = LocalContext.current
    val look = LocalLook.current
    val currentLook by rememberUpdatedState(look)
    val haptic = LocalHapticFeedback.current
    var panel by remember { mutableStateOf(Panel.NONE) }
    var folder by remember { mutableIntStateOf(0) }
    var source by remember { mutableStateOf<Int?>(null) }
    var moving by remember { mutableStateOf(false) }
    var point by remember { mutableStateOf(Offset.Zero) }
    WarmGlyphs(home, model)
    val pager = rememberPagerState(pageCount = { home.pages + if (moving) 1 else 0 })
    val settledIndex = androidx.compose.runtime.remember(pager) { androidx.compose.runtime.derivedStateOf { pager.currentPage } }
    val scope = rememberCoroutineScope()
    fun cancel() { source = null; moving = false }
    fun openFolder(key: Int) { folder = key; panel = Panel.FOLDER }
    fun dismiss() { panel = Panel.NONE }
    LaunchedEffect(homePress) {
        if (homePress > 0) {
            cancel()
            if (panel != Panel.NONE) dismiss() else pager.animateScrollToPage(0)
        }
    }
    LaunchedEffect(home.grid) {
        cancel()
        if (home.grid[folder]?.folder != true && panel == Panel.FOLDER) dismiss()
    }
    BackHandler {
        when {
            source != null -> cancel()
            panel != Panel.NONE -> dismiss()
            pager.currentPage > 0 -> scope.launch { pager.animateScrollToPage(0) }
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        SuperWallpaper(
        page = { cameraTravel(pager.currentPage, pager.currentPageOffsetFraction) },
        opened = panel == Panel.FOLDER,
        motion = LocalLook.current.spring
    ) {
            BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding().padding(horizontal = 10.dp)) {
                val density = LocalDensity.current
                val head = minOf(maxHeight * .245f, 174.dp)
                val dockH = minOf(88.dp, maxHeight * .145f)
                val dots = minOf(28.dp, maxHeight * .055f)
                val row = (maxHeight - head - dots - dockH) / ROWS
                val col = maxWidth / COLS
                val dockY = maxHeight - dockH
                val gap = minOf(5.dp, row * .07f)
                val geometry = with(density) { Geometry(maxWidth.toPx(), head.toPx(), row.toPx(), dockY.toPx(),
                    dockH.toPx(), gap.toPx(), 24.dp.toPx()) }
                val geo by rememberUpdatedState(geometry)
                val direction = when {
                    !moving -> 0
                    point.x < geometry.width * .075f -> -1
                    point.x > geometry.width * .925f -> 1
                    else -> 0
                }
                LaunchedEffect(direction, pager.settledPage, moving) {
                    if (direction != 0) {
                        delay(520)
                        val next = pager.currentPage + direction
                        if (next in 0 until pager.pageCount) pager.animateScrollToPage(next)
                    }
                }
                val hit = if (moving) geometry.slot(point, pager.currentPage) else null
                val target = hit?.let { Layout.owner(home.grid, it) ?: it }
                val gestures = Modifier.homeGestures(
                    onTap = { p ->
                        if (panel == Panel.NONE && !pager.isScrollInProgress) {
                            val pos = geo.slot(p, pager.currentPage)
                            val key = pos?.let { Layout.owner(home.grid, it) }
                            val c = key?.let { home.grid[it] }
                            if (key != null && c != null) {
                                val id = geo.direct(p, key, c)
                                if (id == null) openFolder(key) else ctx.launchApp(id)
                            }
                        }
                    },
                    onHold = { p ->
                        if (panel != Panel.NONE || pager.isScrollInProgress) false else {
                            val key = geo.slot(p, pager.currentPage)?.let { Layout.owner(home.grid, it) }
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (key == null) ctx.hub() else { source = key; point = p }
                            key != null
                        }
                    },
                    onDrag = { p -> if (source != null) { moving = true; point = p } },
                    onRelease = { p, dragged ->
                        val src = source
                        if (src != null) {
                            if (dragged) geo.slot(p, pager.currentPage)?.let { model.move(src, it) }
                            else if (home.grid[src]?.folder == true) openFolder(src)
                        }
                        cancel()
                    },
                    onVertical = { up ->
                        if (up) panel = Panel.FIND else if (currentLook.shade) panel = Panel.SHADE
                    }, onAbort = { cancel() })
                Box(Modifier.fillMaxSize().then(gestures)) {
                    Box(Modifier.fillMaxWidth().height(head), contentAlignment = Alignment.Center) {
                        FaceClock(Modifier.graphicsLayer { scaleX = 1.065f; scaleY = 1.04f }, size = with(density) { minOf(head * .45f, 76.dp).toSp() })
                    }
                    HorizontalPager(state = pager, key = { it }, beyondViewportPageCount = 1, modifier = Modifier.offset(y = head).fillMaxWidth().height(row * ROWS),
                        userScrollEnabled = source == null && panel == Panel.NONE) { page ->
                        Box(Modifier.fillMaxSize()) {
                            if (hit != null && hit >= 0 && hit / PAGE == page && Layout.owner(home.grid, hit) == null) {
                                Box(Modifier.offset(col * (hit % COLS), row * (hit % PAGE / COLS))
                                    .size(col, row).padding(gap).background(Color.White.copy(alpha = .16f), CircleShape))
                            }
                            home.grid.filterKeys { it >= 0 && it / PAGE == page }.forEach { (slot, c) ->
                                key(c.ids.first()) {
                                    val x by animateDpAsState(col * (slot % COLS), look.motion(), label = "Grid X")
                                    val y by animateDpAsState(row * (slot % PAGE / COLS), look.motion(), label = "Grid Y")
                                    val w by animateDpAsState(col * c.span.w, look.motion(), label = "Folder width")
                                    val h by animateDpAsState(row * c.span.h, look.motion(), label = "Folder height")
                                    val scale by animateFloatAsState(when (slot) {
                                        source -> if (moving) .82f else 1.06f
                                        target -> 1.07f
                                        else -> 1f
                                    }, look.motion(), label = "Drag focus")
                                    val label = if (c.folder) "Папка, приложений: ${c.ids.size}" else home.apps[c.ids.first()]?.label.orEmpty()
                                    val tile = Modifier.offset(x, y).size(w, h).padding(gap).graphicsLayer {
                                        scaleX = scale; scaleY = scale
                                        alpha = if (source == slot && moving) .32f else 1f
                                    }.semantics(mergeDescendants = true) {
                                        contentDescription = label
                                        onClick { if (c.folder) openFolder(slot) else ctx.launchApp(c.ids.first()); true }
                                    }
                                    if (c.folder && c.span != Span.SMALL) FolderTile(c, home, model, tile)
                                    else Column(tile, horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center) {
                                        val captions = row >= 76.dp
                                        val side = minOf(62.dp, col * .77f, row * if (captions) .62f else .78f)
                                        if (c.folder) FolderTile(c, home, model, Modifier.size(side))
                                        else AppIcon(c.ids.first(), home, model, Modifier.size(side))
                                        if (captions) Caption(if (c.folder) "Папка" else label)
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.offset(y = dockY - dots).fillMaxWidth().height(dots),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        val count = pager.pageCount
                        if (count > 9) Caption("${pager.currentPage + 1} / $count")
                        else repeat(count) { i ->
                            Box(Modifier.padding(3.dp).size(if (i == settledIndex.value) 7.dp else 5.dp)
                                .background(Color.White.copy(alpha = if (i == settledIndex.value) .98f else .4f), CircleShape))
                        }
                    }
                    Glass(Modifier.offset(y = dockY).fillMaxWidth().height(dockH).padding(bottom = 3.dp), 34.dp) {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            dockSlots.forEach { slot ->
                                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    val id = home.grid[slot]?.ids?.firstOrNull()
                                    if (id != null) AppIcon(id, home, model, Modifier.size(minOf(60.dp, col * .74f, dockH * .7f))
                                        .graphicsLayer { alpha = if (source == slot && moving) .3f else 1f }
                                        .semantics { onClick { ctx.launchApp(id); true } })
                                    if (target == slot) Box(Modifier.size(dockH * .76f).border(1.dp, Color.White, CircleShape))
                                }
                            }
                        }
                    }
                    val ghost = source?.let { home.grid[it] }
                    if (moving && ghost != null) {
                        val half = with(density) { 34.dp.toPx() }
                        val m = Modifier.offset { IntOffset((point.x - half).roundToInt(), (point.y - half).roundToInt()) }.size(68.dp)
                        if (ghost.folder) FolderTile(ghost.copy(span = Span.SMALL), home, model, m)
                        else AppIcon(ghost.ids.first(), home, model, m)
                    }
                }
            }
            if (panel != Panel.NONE) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .32f)).clickable { dismiss() })
                Box(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(16.dp),
                    contentAlignment = if (panel == Panel.FOLDER) Alignment.Center else Alignment.TopCenter) {
                    Glass(Modifier.widthIn(max = 540.dp).fillMaxWidth().clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null) {}, 32.dp, panel = true) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(when (panel) {
                                    Panel.FIND -> "Поиск"
                                    Panel.FOLDER -> "Папка"
                                    else -> "Быстрые действия"
                                }, Modifier.weight(1f), fontFamily = Barlow, fontSize = 23.sp, color = Color.White)
                                TextButton(onClick = { dismiss() }) { Text("Закрыть") }
                            }
                            when (panel) {
                                Panel.FIND -> Search(home, model) { dismiss(); ctx.launchApp(it) }
                                Panel.SHADE -> Column(Modifier.verticalScroll(rememberScrollState())) {
                                    FaceClock(Modifier.padding(vertical = 12.dp), 38.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton({ ctx.openSafely(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) },
                                            Modifier.weight(1f)) { Text("Интернет") }
                                        FilledTonalButton({ ctx.openSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                                            Modifier.weight(1f)) { Text("Bluetooth") }
                                    }
                                    TextButton({ ctx.openSafely(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }) { Text("Экран и яркость") }
                                    TextButton({ ctx.openSafely(Intent(Settings.ACTION_SETTINGS)) }) { Text("Системные настройки") }
                                    TextButton({ dismiss(); ctx.hub() }) { Text("Настройки лаунчера") }
                                }
                                Panel.FOLDER -> home.grid[folder]?.let { c ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Span.values().forEach { s ->
                                            FilterChip(c.span == s, { model.resize(folder, s); dismiss() },
                                                label = { Text(s.toString()) })
                                        }
                                    }
                                    Caption("Удерживайте значок, чтобы извлечь его из папки")
                                    LazyVerticalGrid(GridCells.Fixed(3), Modifier.heightIn(max = 380.dp),
                                        contentPadding = PaddingValues(vertical = 10.dp)) {
                                        items(c.ids, key = { it }) { id ->
                                            Column(Modifier.combinedClickable(onClick = { dismiss(); ctx.launchApp(id) },
                                                onLongClick = { model.extract(folder, id); dismiss() }).padding(6.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally) {
                                                AppIcon(id, home, model, Modifier.size(52.dp))
                                                Caption(home.apps[id]?.label.orEmpty())
                                            }
                                        }
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Search(home: Home, model: HomeModel, launch: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus),
        placeholder = { Text("Название приложения") }, singleLine = true)
    val q = query.trim()
    if (q.isEmpty()) return
    val found = home.apps.values.filter { it.label.contains(q, ignoreCase = true) }
    if (found.isEmpty()) Text("Ничего не найдено", Modifier.padding(12.dp))
    LazyColumn(Modifier.heightIn(max = 440.dp)) {
        items(found, key = { it.id }) { a ->
            Row(Modifier.fillMaxWidth().clickable { launch(a.id) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AppIcon(a.id, home, model, Modifier.size(42.dp))
                Text(a.label, Modifier.padding(start = 14.dp), maxLines = 1, color = Color.White)
            }
        }
    }
}

// Shared by page cells, the dock, drag overlay, search and all folder sizes.
@androidx.compose.runtime.Composable
fun AppIcon(id: String, home: Home, model: HomeModel, modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val revision = home.revision
    val label = home.apps[id]?.label.orEmpty()
    androidx.compose.runtime.key(id, revision) {
        val initial = androidx.compose.runtime.remember(model,id,revision) { model.depot.peek(id,revision) }
        val glyph = androidx.compose.runtime.produceState<android.graphics.Bitmap?>(initial, model,id,revision) {
            value = model.depot.get(context,model,id,revision)
        }
        IconArt(glyph.value, label, modifier)
    }
}
