package com.kommunalka.launcher

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.random.Random

private val grain by lazy {
    val rng=Random(601)
    val pixels=IntArray(64*64) { (rng.nextInt(2,10) shl 24) or (if(rng.nextBoolean()) 0xffffff else 0) }
    android.graphics.Bitmap.createBitmap(pixels,64,64,android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}
internal fun Modifier.smokeEdge(corner: Dp): Modifier = this.graphicsLayer {}.drawWithCache {
    val r=corner.toPx().coerceIn(0f,size.minDimension*.5f)
    val l=.94.dp.toPx().coerceAtMost(size.minDimension*.25f)
    val inset=Offset(l,l);val inner=Size(size.width-2*l,size.height-2*l)
    val edge=Brush.linearGradient(0f to Color(0xbbffffff),.23f to Color(0x20ffffff),.47f to Color(0x06ffffff),.79f to Color(0x52dceaff),1f to Color(0x16ffffff),end=Offset(size.width,size.height))
    val sheen=Brush.verticalGradient(0f to Color(0x19ffffff),.21f to Color.Transparent,.78f to Color.Transparent,1f to Color(0x17050810))
    val noise=ShaderBrush(ImageShader(grain,TileMode.Repeated,TileMode.Repeated))
    val outline=Stroke(l);val radius=CornerRadius((r-l).coerceAtLeast(0f))
    onDrawWithContent {
        drawContent()
        if (l>0f) {
            drawRoundRect(sheen,inset,inner,radius)
            drawRoundRect(noise,inset,inner,radius,alpha=.64f)
            drawRoundRect(edge,inset,inner,radius,style=outline)
        }
    }
}
