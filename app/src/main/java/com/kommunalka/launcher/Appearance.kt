package com.kommunalka.launcher

import android.app.Activity
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.function.Consumer
import kotlin.math.roundToInt

data class Look(
    val you: Boolean = true, val glass: Boolean = true, val gleam: Float = .75f,
    val blur: Float = 0f, val dark: Boolean = true, val stroke: Float = 1.2f,
    val outline: Float = .85f, val stretch: Float = 1.15f, 
    val stack: Boolean = false,  val shade: Boolean = true,
    val spring: Boolean = true, val bounce: Float = .28f,
    val iconTransparency: Float = .40f,
    val iconRim: Float = .84f,
    val iconBlur: Float = 12f
)

class Appearance private constructor(context: Context) {
    private val p = context.getSharedPreferences("appearance_v1", Context.MODE_PRIVATE)
    private fun b(k: String, d: Boolean = true) = p.getBoolean(k, d)
    private fun f(k: String, d: Float) = p.getFloat(k, d)
    private val state = MutableStateFlow(Look(b("you"), b("glass"), f("gleam", .75f),
        f("blur", 0f), b("dark"), f("stroke", 1.2f), f("outline", .85f), f("stretch", 1.15f),
        b("stack", false), b("shade"), b("spring"), f("bounce", .28f)))
    val flow = state.asStateFlow()
    fun save(v: Look) {
        state.value = v
        with(v) {
            p.edit().putBoolean("you", you).putBoolean("glass", glass).putFloat("gleam", gleam)
                .putFloat("blur", blur).putBoolean("dark", dark).putFloat("stroke", stroke)
                .putFloat("outline", outline).putFloat("stretch", stretch)
                .putFloat("iconTransparency", iconTransparency)
                .putFloat("iconRim", iconRim)
                .putFloat("iconBlur", iconBlur)
                .putBoolean("stack", stack).putBoolean("shade", shade)
                .putBoolean("spring", spring).putFloat("bounce", bounce).apply()
        }
    }
    companion object {
        private var store: Appearance? = null
        @Synchronized fun of(c: Context) = store ?: Appearance(c.applicationContext).also { store = it }
    }
}
val LocalLook = compositionLocalOf { Look() }
val LocalBlurAvailable = compositionLocalOf { false }

@Composable
fun LauncherTheme(activity: Activity, content: @Composable () -> Unit) {
    val v by Appearance.of(activity).flow.collectAsState()
    val fallback = remember { darkColorScheme(primary = Color(0xffb7d9ff), secondary = Color(0xffc7bfff)) }
    val config = LocalConfiguration.current
    val colors = remember(v.you, config) {
        if (v.you) runCatching { dynamicDarkColorScheme(activity) }.getOrDefault(fallback) else fallback
    }
    var available by remember { mutableStateOf(false) }
    DisposableEffect(activity) {
        val listener = Consumer<Boolean> { available = it }
        val wm = activity.windowManager
        runCatching { wm.addCrossWindowBlurEnabledListener(activity.mainExecutor, listener) }
        onDispose { runCatching { wm.removeCrossWindowBlurEnabledListener(listener) } }
    }
    val px = with(LocalDensity.current) { v.blur.dp.toPx().roundToInt() }
    LaunchedEffect(px, available, v.glass) {
        runCatching { activity.window.setBackgroundBlurRadius(if (available && v.glass) px else 0) }
    }
    CompositionLocalProvider(LocalLook provides v, LocalBlurAvailable provides available) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
