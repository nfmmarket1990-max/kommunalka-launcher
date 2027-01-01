package com.kommunalka.launcher

import android.app.Activity
import android.app.KeyguardManager
import android.content.*
import android.hardware.*
import android.os.Build
import android.view.Surface
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.*
import kotlin.math.*
import kotlin.random.Random

private const val ENGINE = "comet_engine"
private const val ACTIVE = "internal"

@Composable
internal fun rememberCometSwitch(): MutableState<Boolean> {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences(ENGINE, Context.MODE_PRIVATE) }
    val holder = remember(prefs) { mutableStateOf(prefs.getBoolean(ACTIVE, true)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == ACTIVE) holder.value = p.getBoolean(key, true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        holder.value = prefs.getBoolean(ACTIVE, true)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return holder
}

internal fun setCometMode(ctx: Context, active: Boolean) {
    ctx.getSharedPreferences(ENGINE, Context.MODE_PRIVATE).edit().putBoolean(ACTIVE, active).apply()
}

internal class Orientation(private val host: Activity, val accept: (Offset) -> Unit) : SensorEventListener {
    private val sm = requireNotNull(host.getSystemService(SensorManager::class.java))
    private val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        ?: sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val matrix = FloatArray(9)
    private var base: Offset? = null
    private var filtered = Offset.Zero
    fun start() {
        base = null
        filtered = Offset.Zero
        sensor?.let { sm.registerListener(this, it, 32000) }
    }
    fun stop() { sm.unregisterListener(this) }
    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
    override fun onSensorChanged(e: SensorEvent) {
        val g = when (e.sensor.type) {
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> Offset(e.values[0], e.values[1]) / 9.81f
            else -> {
                SensorManager.getRotationMatrixFromVector(matrix, e.values)
                Offset(matrix[6], matrix[7])
            }
        }
        val v = when (host.display?.rotation) {
            Surface.ROTATION_90 -> Offset(-g.y, g.x)
            Surface.ROTATION_180 -> -g
            Surface.ROTATION_270 -> Offset(g.y, -g.x)
            else -> g
        }
        val origin = base ?: v.also { base = it }
        val delta = (v - origin) * 2.4f
        val next = Offset(delta.x.coerceIn(-1f, 1f), delta.y.coerceIn(-1f, 1f))
        filtered += (next - filtered) * .17f
        accept(filtered)
    }
}

// A world point has a positive camera depth; smaller z means more motion.
private data class Star(val x: Float, val y: Float, val z: Float, val light: Float)
private val field = Random(173).run {
    List(154) { Star(nextFloat()*1.8f-.4f, nextFloat()*1.6f-.3f, .8f+nextFloat()*3f, nextFloat()) }
}
internal class CometFrame(val primary: Color, val secondary: Color, val page: () -> Float) {
    var viewport by mutableStateOf(IntSize.Zero)
    var origin by mutableStateOf(Offset.Zero)
    var tilt by mutableStateOf(Offset.Zero)
    var zoom by mutableFloatStateOf(1f)
    fun render(ds: DrawScope) = with(ds) {
        val w = viewport.width.toFloat(); val h = viewport.height.toFloat()
        if (w < 1f || h < 1f) return@with
        val u = min(w,h)
        val mid = Offset(w*.5f,h*.5f)
        val eye = Offset((tilt.x*.075f + page()*.155f)*u, -tilt.y*.09f*u)
        val scale = zoom
        fun project(x: Float, y: Float, z: Float) = mid + (Offset(x*w,y*h)-mid-eye/z)*scale
        val night = Color(0xff080b19)
        val sky = lerp(night, primary, .29f)
        drawRect(Brush.linearGradient(listOf(night, sky, night), Offset.Zero, Offset(w*.42f,h)), size = androidx.compose.ui.geometry.Size(w,h))
        fun glow(at: Offset, r: Float, c: Color) {
            drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha=0f)), at, r),r,at)
        }
        glow(project(.83f,.43f,3.8f),u*.88f*scale, secondary.copy(alpha=.52f))
        for (s in field) drawCircle(Color.White.copy(alpha=.16f+s.light*.55f),
            (.65f+s.light)*density/s.z,project(s.x,s.y,s.z))
        val center = project(.61f,.57f,1.22f)
        val r = u*.365f*scale
        glow(center,r*1.52f,primary.copy(alpha=.78f))
        fun orbit(front: Boolean) {
            rotate(-26f+tilt.x*4f,center) {
                for (i in 0..15) {
                    val a = r*(1.28f+i*.042f)
                    val b = a*(.21f+tilt.y*.04f)
                    val c = if (i%5==0) Color.White else secondary
                    drawArc(c.copy(alpha=if(i==5) .76f else .24f), if(front) 0f else 180f, 180f, false,
                        center-Offset(a,b),androidx.compose.ui.geometry.Size(2*a,2*b),style=Stroke(r*(if(i in 6..10) .014f else .004f)))
                }
            }
        }
        orbit(false)
        val light = center - Offset(r*.56f,r*.66f)
        drawCircle(Brush.radialGradient(listOf(lerp(primary,Color.White,.45f),primary,sky,night),light,r*1.65f),r,center)
        drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha=.75f),Color.Transparent),light,center), r,center, style=Stroke(u*.003f))
        orbit(true)
        val moon = project(.19f,.72f,.68f)
        drawCircle(Brush.radialGradient(listOf(secondary,sky,night),moon-Offset(.03f*u,.04f*u),u*.135f*scale),u*.078f*scale,moon)
        drawRect(Color.Black.copy(alpha=.14f),size=androidx.compose.ui.geometry.Size(w,h))
    }
}
internal val LocalComet = staticCompositionLocalOf<CometFrame?> { null }

@Composable
internal fun SuperWallpaper(page: () -> Float, opened: Boolean, motion: Boolean, content: @Composable BoxScope.() -> Unit) {
    OrbitHost(rememberCometSwitch().value, page, opened, motion, content)
}

@Composable
private fun rememberCamera(host: Activity, page: () -> Float, opened: Boolean, motion: Boolean): CometFrame {
    val life = (host as LifecycleOwner).lifecycle
    val scheme = if (LocalLook.current.you) androidx.compose.material3.dynamicDarkColorScheme(host) else MaterialTheme.colorScheme
    val scroll = rememberUpdatedState(page)
    val frame = remember(scheme.primary,scheme.tertiary) { CometFrame(scheme.primary,scheme.tertiary) { scroll.value() } }
    var unlock by remember { mutableIntStateOf(0) }
    DisposableEffect(host, motion, frame) {
        val sensor = Orientation(host) { if ((it-frame.tilt).getDistance()>.007f) frame.tilt = it }
        val guard = requireNotNull(host.getSystemService(KeyguardManager::class.java))
        var pending = guard.isKeyguardLocked
        var active = false
        fun reveal() {
            if (pending && active && !guard.isKeyguardLocked) { pending = false; unlock++ }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == Intent.ACTION_SCREEN_OFF) pending = true else reveal()
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON) }
        if (Build.VERSION.SDK_INT >= 33) host.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else host.registerReceiver(receiver, filter)
        val observer = LifecycleEventObserver { _, event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> { active = true; if (motion) sensor.start(); reveal() }
                Lifecycle.Event.ON_PAUSE -> { active = false; if (guard.isKeyguardLocked) pending = true; sensor.stop() }
                else -> Unit
            }
        }
        if (!motion) frame.tilt = Offset.Zero
        life.addObserver(observer)
        onDispose { life.removeObserver(observer); sensor.stop(); host.unregisterReceiver(receiver) }
    }
    val camera = remember { Animatable(if (motion) 1.17f else 1f) }
    var last by remember { mutableIntStateOf(0) }
    LaunchedEffect(unlock, opened, motion, frame) {
        if (last != unlock && motion) camera.snapTo(1.19f)
        last = unlock
        if (!motion) { camera.snapTo(1f); frame.zoom = 1f }
        else camera.animateTo(if (opened) 1.095f else 1f, spring(.79f, 86f)) { frame.zoom = value }
    }
    return frame
}

// Repaint the same world inside the optical aperture. No capture of the user's screen.
@Composable
internal fun BoxScope.CometLens(radius: Float) {
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.matchParentSize().orbitLens(radius))
}
