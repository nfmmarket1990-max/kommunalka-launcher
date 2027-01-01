package com.kommunalka.launcher

import androidx.compose.ui.draw.blur

import android.graphics.Bitmap
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Barlow = FontFamily(Font(R.font.barlow_semibold))
val labelShadow = Shadow(Color.Black.copy(alpha = .85f), Offset(0f, 2f), 5f)

fun <T> Look.motion(): AnimationSpec<T> = if (spring) {
    androidx.compose.animation.core.spring(dampingRatio = (1f - bounce).coerceIn(.48f, 1f), stiffness = 370f)
} else tween(durationMillis = 165)

// The Android compositor controls the wallpaper blur. Rim lighting is drawn locally.
@Composable
fun Glass(modifier: Modifier = Modifier, radius: Dp = 28.dp, panel: Boolean = false,
          content: @Composable BoxScope.() -> Unit) {
    val optics = LocalLook.current
    Box(modifier.smokeEdge(radius), propagateMinConstraints = true) {
        if (optics.glass && LocalComet.current != null) {
            Box(Modifier.matchParentSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(radius))) {
                CometLens(optics.blur.toFloat())
            }
        }

        val v = LocalLook.current
        val accent = MaterialTheme.colorScheme.primary
        val shape = RoundedCornerShape(radius)
        val base = Color(0xff12151c).copy(alpha = when {
            !v.glass -> .97f
            panel -> .85f
            LocalBlurAvailable.current && v.blur > 0f -> .30f
            else -> .48f
        })
        val light = if (v.glass) v.gleam.coerceIn(0f, 1f) else 0f
        Box(Modifier.clip(shape).background(base).drawWithCache {
            val w = size.width
            val h = size.height
            val end = Offset(w.coerceAtLeast(1f), h.coerceAtLeast(1f))
            val wash = Brush.linearGradient(listOf(accent.copy(alpha = .18f), Color.Transparent,
                accent.copy(alpha = .09f)), Offset.Zero, end)
            val halo = Brush.radialGradient(listOf(Color.Transparent, Color.Transparent,
                Color.White.copy(alpha = .12f * light)), Offset(w * .54f, h * .65f),
                (maxOf(w, h) * .68f).coerceAtLeast(1f))
            val glint = Brush.linearGradient(0f to Color.White.copy(alpha = light),
                .28f to Color.White.copy(alpha = .12f), .55f to Color.Transparent,
                .82f to Color.White.copy(alpha = .38f * light), 1f to Color.White.copy(alpha = light),
                start = Offset.Zero, end = end)
            val outline = shape.createOutline(size, layoutDirection, this)
            val stroke = Stroke(width = 2.6.dp.toPx())
            onDrawWithContent {
                drawRect(wash)
                if (light > 0f) drawRect(halo)
                drawContent()
                if (light > 0f) drawOutline(outline, brush = glint, style = stroke)
            }
        }, content = content)
    }
}

@Composable
fun FaceClock(modifier: Modifier = Modifier, size: TextUnit = 66.sp) {
    val v = LocalLook.current
    var time by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = Date()
            delay(60000L - time.time % 60000L)
        }
    }
    val scale by animateFloatAsState(v.stretch, v.motion(), label = "Clock height")
    Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(time),
        modifier.graphicsLayer { scaleY = scale }, color = Color.White, fontFamily = Barlow,
        fontSize = size, maxLines = 1, style = MaterialTheme.typography.displaySmall.copy(shadow = labelShadow))
}

@Composable
fun Caption(text: String) {
    Text(text, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelMedium.copy(shadow = labelShadow))
}

@Composable
fun FolderTile(c: Cell, home: Home, model: HomeModel, modifier: Modifier) {
    val v = LocalLook.current
    Glass(modifier, if (c.span == Span.LARGE) 30.dp else 21.dp) {
        when (c.span) {
            Span.SMALL -> if (v.stack) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    c.ids.take(3).asReversed().forEachIndexed { index, id ->
                        AppIcon(id, home, model, Modifier.fillMaxSize(.55f).graphicsLayer {
                            rotationZ = -12f + index * 10f
                            translationX = (index - .85f) * size.width * .23f
                        })
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(5.dp)) {
                    repeat(2) { row ->
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            repeat(2) { col ->
                                Box(Modifier.weight(1f).fillMaxHeight().padding(2.dp), contentAlignment = Alignment.Center) {
                                    c.ids.getOrNull(row * 2 + col)?.let { id ->
                                        AppIcon(id, home, model, Modifier.aspectRatio(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Span.WIDE -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                repeat(4) { n ->
                    Box(Modifier.weight(1f).fillMaxHeight().padding(3.dp), contentAlignment = Alignment.Center) {
                        if (n == 3) Text("•••", color = Color.White, maxLines = 1, fontSize = 13.sp)
                        else c.ids.getOrNull(n)?.let { AppIcon(it, home, model, Modifier.aspectRatio(1f)) }
                    }
                }
            }
            Span.LARGE -> Column(Modifier.fillMaxSize()) {
                repeat(2) { row ->
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        repeat(2) { col ->
                            Box(Modifier.weight(1f).fillMaxHeight().padding(7.dp), contentAlignment = Alignment.Center) {
                                c.ids.getOrNull(row * 2 + col)?.let { id ->
                                    AppIcon(id, home, model, Modifier.sizeIn(maxWidth = 58.dp, maxHeight = 58.dp).aspectRatio(1f))
                                }
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                    Text("Открыть  ·  ${c.ids.size}", color = Color.White, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

// Only the wallpaper pass receives the blur. Neither the rim nor the glyph is filtered.
@Composable
fun IconArt(bitmap: Bitmap?, title: String, modifier: Modifier) {
    val look = LocalLook.current
    val opacity = 1f - look.iconTransparency.coerceIn(0f, 1f)
    val specular = look.iconRim.coerceIn(0f, 1f)
    val radius = look.iconBlur.coerceIn(0f, 22f)
    val shape = remember { RoundedCornerShape(28) }
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    val silver = remember { ColorFilter.tint(Color(0xFFF5F8FF)) }
    val shadow = remember { ColorFilter.tint(Color.Black) }
    Box(modifier.smokeEdge(18.dp).clip(shape), contentAlignment = Alignment.Center) {
        if (LocalComet.current != null) CometLens(radius)
        Box(Modifier.matchParentSize().background(Color(0xFF0C0E14).copy(alpha = opacity))
            .drawWithCache {
                val w = size.width
                val h = size.height
                val side = size.minDimension.coerceAtLeast(1f)
                val line = (side * .016f).coerceIn(.75f, 1.25.dp.toPx().coerceAtLeast(.75f))
                val half = line / 2f
                val corner = (side * .28f - half).coerceAtLeast(0f)
                val glow = Brush.radialGradient(
                    0f to Color.White.copy(alpha = .21f * specular),
                    .52f to Color(0xFFCCDFFF).copy(alpha = .065f * specular),
                    1f to Color.Transparent,
                    center = Offset(w * .32f, -h * .16f), radius = side * .76f)
                val edge = Brush.linearGradient(
                    0f to Color.White.copy(alpha = specular),
                    .22f to Color.White.copy(alpha = .86f * specular),
                    .52f to Color(0xFFE0EEFF).copy(alpha = .31f * specular),
                    .8f to Color.White.copy(alpha = .09f * specular),
                    1f to Color(0xFFB4CCFF).copy(alpha = .18f * specular),
                    start = Offset.Zero, end = Offset(w.coerceAtLeast(1f), h.coerceAtLeast(1f)))
                val inner = Brush.verticalGradient(listOf(
                    Color.White.copy(alpha = .18f * specular), Color.Transparent),
                    endY = side * .35f)
                onDrawBehind {
                    if (w > line && h > line && specular > 0f) {
                        drawRect(glow)
                        drawRoundRect(inner, Offset(line, line),
                            Size((w - 2*line).coerceAtLeast(0f), (h - 2*line).coerceAtLeast(0f)),
                            androidx.compose.ui.geometry.CornerRadius((corner - half).coerceAtLeast(0f)),
                            style = Stroke(line * 1.8f))
                        drawRoundRect(edge, Offset(half, half), Size(w - line, h - line),
                            androidx.compose.ui.geometry.CornerRadius(corner), style = Stroke(line))
                    }
                }
            })
        if (image == null) {
            Text(title.take(1), fontFamily = Barlow, color = Color.White.copy(alpha = .92f), maxLines = 1)
        } else {
            val glyph = Modifier.fillMaxSize(.70f)
            Image(image, null, glyph.offset(y = 1.3.dp)
                .blur(1.7.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded),
                alpha = .44f, colorFilter = shadow)
            Image(image, title, glyph, alpha = .92f, colorFilter = silver)
        }
    }
}

// A bounded cache contains only alpha artwork, never wallpaper pixels or Activity references.
internal object SilverGlyphs {
    private data class Key(val id: String, val revision: String, val generation: Int)
    private val cache = object : android.util.LruCache<Key, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun load(context: android.content.Context, id: String, revision: String, original: Bitmap): Bitmap? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val key = Key(id, revision, original.generationId)
            cache.get(key) ?: make(context, id, original)?.also { cache.put(key, it) }
        }

    private fun make(context: android.content.Context, id: String, original: Bitmap): Bitmap? {
        val component = android.content.ComponentName.unflattenFromString(id)
        val adaptive = try {
            val pm = context.packageManager
            val drawable = if (component != null) pm.getActivityIcon(component) else pm.getApplicationIcon(id)
            drawable as? android.graphics.drawable.AdaptiveIconDrawable
        } catch (_: Exception) { null }
        if (adaptive != null) {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                adaptive.monochrome?.let { renderLayer(it)?.let { mask -> return mask } }
            }
            renderLayer(adaptive.foreground)?.let { return it }
        }
        val readable = if (original.config == Bitmap.Config.HARDWARE)
            original.copy(Bitmap.Config.ARGB_8888, false) ?: return null else original
        return extract(Bitmap.createScaledBitmap(readable, 144, 144, true), false)
    }

    private fun renderLayer(layer: android.graphics.drawable.Drawable?): Bitmap? {
        if (layer == null) return null
        val tile = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        val old = android.graphics.Rect(layer.bounds)
        val inset = (144 * android.graphics.drawable.AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
        try {
            layer.setBounds(-inset, -inset, 144 + inset, 144 + inset)
            layer.draw(android.graphics.Canvas(tile))
        } catch (_: RuntimeException) { return null }
        finally { layer.bounds = old }
        return extract(tile, true)
    }

    // Flat legacy artwork needs a contrast mask: tinting the opaque bitmap yields a white square.
    private fun extract(src: Bitmap, layer: Boolean): Bitmap? {
        val w = src.width
        val h = src.height
        val p = IntArray(w*h)
        src.getPixels(p, 0, w, 0, 0, w, h)
        val bins = IntArray(4096)
        var solid = 0
        var ring = 0
        var filled = 0
        fun bin(c: Int) = ((c ushr 12) and 0xf00) or ((c ushr 8) and 0xf0) or ((c ushr 4) and 15)
        for (i in p.indices) {
            val x = (i % w + .5f) / w - .5f
            val y = (i / w + .5f) / h - .5f
            val d = x*x + y*y
            val opaque = (p[i] ushr 24) > 160
            if (opaque) solid++
            if (d in .14f.. .215f) {
                ring++
                if (opaque) { bins[bin(p[i])]++; filled++ }
            }
        }
        if (solid == 0) return null
        val flattened = solid > p.size * .73f || filled > ring * .88f
        if (flattened && layer) return null
        val bg = bins.indices.maxByOrNull { bins[it] } ?: 0
        val r = (bg shr 8) * 16 + 8
        val g = ((bg shr 4) and 15) * 16 + 8
        val b = (bg and 15) * 16 + 8
        var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
        var count = 0
        for (i in p.indices) {
            val c = p[i]
            val x = i % w; val y = i / w
            var alpha = c ushr 24
            if (flattened) {
                val delta = maxOf(kotlin.math.abs(((c ushr 16) and 255) - r),
                    kotlin.math.abs(((c ushr 8) and 255) - g), kotlin.math.abs((c and 255) - b))
                alpha = alpha * (delta - 12).coerceIn(0, 85) / 85
            }
            p[i] = (alpha shl 24) or 0x00ffffff
            if (alpha > 24) {
                count++
                x0 = minOf(x0, x); x1 = maxOf(x1, x)
                y0 = minOf(y0, y); y1 = maxOf(y1, y)
            }
        }
        if (count < 12 || count > p.size * .88f) return null
        return Bitmap.createBitmap(p, y0*w+x0, w, x1-x0+1, y1-y0+1, Bitmap.Config.ARGB_8888)
    }
}
