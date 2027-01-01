package com.kommunalka.launcher
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

import android.app.Activity
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Color as AColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.BitmapShader
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.math.*
import kotlin.random.Random

private class OrbitSet(val planes: List<ImageBitmap>, val frost: Bitmap)
private val LocalOrbit = staticCompositionLocalOf<OrbitSet?> { null }
private fun offlineScene(a: Int,b: Int): OrbitSet {
    val w = 864; val h = 1728
    val random = Random(26061)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    fun alpha(color: Int,n: Int) = (color and 0xffffff) or (n shl 24)
    fun ACanvas.glow(x: Float,y: Float,r: Float,c: Int,n: Int) {
        paint.style = Paint.Style.FILL; paint.color = AColor.WHITE
        paint.shader = RadialGradient(x,y,r,intArrayOf(alpha(c,n),alpha(c,n/3),alpha(c,0)),floatArrayOf(0f,.52f,1f),Shader.TileMode.CLAMP)
        drawCircle(x,y,r,paint); paint.shader=null
    }
    val planes = List(3) { depth ->
        val bmp = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val cv = ACanvas(bmp)
        if (depth == 0) {
            cv.drawColor(0xff070910.toInt()); cv.glow(680f,550f,810f,a,118);cv.glow(120f,1240f,640f,b,84)
        }
        repeat(if (depth==0) 580 else 64) {
            paint.color = alpha(AColor.WHITE,random.nextInt(35,145))
            cv.drawCircle(random.nextFloat()*w,random.nextFloat()*h,.45f+random.nextFloat()*(.65f+.45f*depth),paint)
        }
        if (depth == 1) {
            cv.glow(602f,718f,495f,a,170)
            paint.color = AColor.WHITE
            paint.shader = RadialGradient(400f,1160f,645f,intArrayOf(0xff050712.toInt(),0xff101523.toInt(),alpha(a,245),AColor.WHITE),floatArrayOf(0f,.77f,.972f,1f),Shader.TileMode.CLAMP)
            cv.drawCircle(448f,1050f,455f,paint); paint.shader=null
        }
        if (depth == 2) {
            cv.save();cv.rotate(-26f,442f,936f);paint.style=Paint.Style.STROKE
            repeat(92) { n ->
                val d=n*1.35f;paint.color=alpha(if(n%4==0) b else a,if(n==43) 204 else random.nextInt(4,27))
                paint.strokeWidth=if(n==43) 2.4f else .85f
                cv.drawArc(RectF(-190f-d,780f-d,1110f+d,1055f+d),0f,180f,false,paint)
            }
            cv.restore(); cv.glow(649f,1020f,116f,b,122)
        }
        bmp.prepareToDraw();bmp
    }
    val low=Bitmap.createBitmap(96,192,Bitmap.Config.ARGB_8888)
    val cv=ACanvas(low);paint.style=Paint.Style.FILL;paint.color=AColor.WHITE;paint.shader=null
    planes.forEach { cv.drawBitmap(it,null,RectF(0f,0f,96f,192f),paint) }
    low.prepareToDraw()
    return OrbitSet(planes.map { it.asImageBitmap() },low)
}

internal fun Context.fastMode() = getSharedPreferences("orbit-rate",Context.MODE_PRIVATE).getBoolean("fast",true)
internal fun Activity.applyOrbitRate() {
    val hz = display?.supportedModes?.map { it.refreshRate }?.filter { it <= 121f }?.maxOrNull() ?: 0f
    val attr=window.attributes
    val target=if (fastMode() && hz>=89f) hz else 0f
    if (attr.preferredRefreshRate!=target) { attr.preferredRefreshRate=target;window.attributes=attr }
}

@Composable
internal fun OrbitHost(enabled: Boolean,page: () -> Float,opened: Boolean,motion: Boolean,content: @Composable BoxScope.() -> Unit) {
    val context=LocalContext.current
    val host=remember(context) { generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val nowPage=rememberUpdatedState(page)
    val colors=dynamicDarkColorScheme(context)
    val a=colors.primary.toArgb(); val b=colors.tertiary.toArgb()
    val scene by produceState<OrbitSet?>(null,enabled,a,b) {
        value=if(enabled) withContext(Dispatchers.Default) { offlineScene(a,b) } else null
    }
    val goal=remember { mutableStateOf(Offset.Zero) };val eye=remember { mutableStateOf(Offset.Zero) }
    val zoom=remember { Animatable(0f) };val scope=rememberCoroutineScope()
    val active=enabled && motion
    val focus=animateFloatAsState(if(opened && active) .058f else 0f,spring(.83f,335f),label="folder lens")
    DisposableEffect(host,lifecycle,active) {
        val sensor=if(active && host!=null) Orientation(host) { goal.value=it } else null
        var reveal: Job?=null
        fun enter() {
            if (!active) return
            reveal?.cancel();reveal=scope.launch { zoom.snapTo(.115f);zoom.animateTo(0f,spring(.88f,148f)) }
        }
        val receiver=object : BroadcastReceiver() {
            override fun onReceive(c: Context,i: Intent) { if(i.action==Intent.ACTION_USER_PRESENT) enter() }
        }
        if(active) context.registerReceiver(receiver,IntentFilter(Intent.ACTION_USER_PRESENT))
        val observer=LifecycleEventObserver { _,event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> {host?.applyOrbitRate();sensor?.start();enter()}
                Lifecycle.Event.ON_PAUSE -> {sensor?.stop();reveal?.cancel()}
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer);sensor?.stop();reveal?.cancel();if(active) context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(lifecycle,active) {
        goal.value=Offset.Zero;eye.value=Offset.Zero
        if(active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                snapshotFlow { goal.value }.first { (it-eye.value).getDistance()>.002f }
                var last=withFrameNanos { it }
                while(isActive && (goal.value-eye.value).getDistance()>.001f) {
                    withFrameNanos { n ->
                        val dt=((n-last)/1e9f).coerceIn(0f,.05f);last=n
                        eye.value=eye.value+(goal.value-eye.value)*(1f-exp(-dt*15f))
                    }
                }
            }
        }
    }
    val set=if(enabled) scene else null
    Box(Modifier.fillMaxSize()) {
        set?.planes?.forEachIndexed { index,image ->
            key(index) {
                Image(image,null,Modifier.matchParentSize().graphicsLayer {
                    val z=(index+1)/3f
                    val s=1.17f+focus.value*z+if(active) zoom.value else 0f
                    scaleX=s;scaleY=s
                    val dx=if(active) tanh(nowPage.value()*.42f) else 0f
                    translationX=size.width*z*(eye.value.x.coerceIn(-1f,1f)*.037f-dx*.04f)
                    translationY=size.height*z*eye.value.y.coerceIn(-1f,1f)*.043f
                },contentScale=ContentScale.Crop)
            }
        }
        CompositionLocalProvider(LocalOrbit provides set) { content() }
    }
}

// The low-frequency scene is sampled inside each lens, never copied from a foreign window.
internal fun Modifier.orbitLens(corner: Float): Modifier = composed {
    val scene=LocalOrbit.current ?: return@composed this
    val origin=remember { mutableStateOf(Offset.Zero) }
    val extent=remember { mutableStateOf(Offset(1f,1f)) }
    onGloballyPositioned { p ->
        var root=p
        while(true) { root=root.parentLayoutCoordinates ?: break }
        extent.value=Offset(root.size.width.toFloat(),root.size.height.toFloat())
        origin.value=p.positionInRoot()
    }.drawWithCache {
        val shader=BitmapShader(scene.frost,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha=148;this.shader=shader }
        val matrix=Matrix();val w=size.width;val h=size.height
        val radius=corner.coerceIn(0f,min(w,h)*.5f)
        val prism=if(Build.VERSION.SDK_INT>=33) Prism33.make(shader,w,h) else null
        onDrawBehind {
            val pos=origin.value;val root=extent.value
            val scale=max(root.x/96f,root.y/192f)*1.17f
            val x=(root.x-96f*scale)*.5f-pos.x;val y=(root.y-192f*scale)*.5f-pos.y
            if(Build.VERSION.SDK_INT>=33 && prism!=null) {
                Prism33.bind(prism,x,y,scale);paint.shader=prism
            } else {
                matrix.setScale(scale*1.10f,scale*1.10f);matrix.postTranslate(x*1.10f-w*.05f,y*1.10f-h*.05f)
                shader.setLocalMatrix(matrix)
            }
            drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f,0f,w,h,radius,radius,paint) }
        }
    }
}

@androidx.annotation.RequiresApi(33)
private object Prism33 {
    private const val source="""
        uniform shader frost;
        uniform float2 bounds;
        uniform float3 placement;
        half4 main(float2 p) {
            float2 c = bounds * 0.5;
            float2 uv = (p-c)/max(c,float2(1.0));
            float edge = smoothstep(0.52,1.0,max(abs(uv.x),abs(uv.y)));
            float2 q = p - uv * (0.036 + 0.105 * edge) * min(c.x,c.y);
            return frost.eval((q-placement.xy)/placement.z);
        }
    """
    fun make(input: Shader,w: Float,h: Float): Shader? = runCatching {
        android.graphics.RuntimeShader(source).apply {
            setInputShader("frost",input);setFloatUniform("bounds",w,h)
        }
    }.getOrNull()
    fun bind(shader: Shader,x: Float,y: Float,s: Float) {
        (shader as android.graphics.RuntimeShader).setFloatUniform("placement",x,y,s)
    }
}
