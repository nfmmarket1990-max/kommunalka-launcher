package com.kommunalka.launcher

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
internal class GlyphDepot {
    private val worker = Dispatchers.IO.limitedParallelism(2)
    private val locks = Array(32) { Mutex() }
    private val ram = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory()/10L)
        .coerceIn(6L shl 20, 40L shl 20).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private fun hot(id: String, revision: Int) = "$revision:$id"
    fun peek(id: String, revision: Int): Bitmap? = ram.get(hot(id, revision))
    private fun folder(c: Context) = File(c.cacheDir, "silver-v6")
    @Suppress("DEPRECATION")
    private fun file(c: Context, id: String): File? {
        val pkg = ComponentName.unflattenFromString(id)?.packageName ?: id.substringBefore('/')
        val time = runCatching { c.packageManager.getPackageInfo(pkg, 0).lastUpdateTime }.getOrNull() ?: return null
        val config = c.resources.configuration
        val raw = "$id:$time:${config.densityDpi}:${config.uiMode}:${config.locales.toLanguageTags()}:${android.os.Build.FINGERPRINT}"
        val key = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(folder(c), "$key.png")
    }
    suspend fun get(c: Context, model: HomeModel, id: String, rev: Int): Bitmap? {
        peek(id,rev)?.let { return it }
        return withContext(worker) {
            locks[id.hashCode() and 31].withLock {
                peek(id,rev)?.let { return@withLock it }
                try {
                    val path = file(c,id)
                    val cached = path?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }
                    val result = cached ?: run {
                        val source = model.icon(id,rev) ?: return@withLock null
                        SilverGlyphs.load(c,id,rev.toString(),source)
                    } ?: return@withLock null
                    ensureActive()
                    result.prepareToDraw()
                    ram.put(hot(id,rev),result)
                    if (path != null) runCatching {
                        if (cached == null) {
                            folder(c).mkdirs()
                            val temp = File.createTempFile("glyph", ".part",folder(c))
                            try {
                                if (temp.outputStream().buffered().use { result.compress(Bitmap.CompressFormat.PNG,100,it) }) temp.renameTo(path)
                            } finally { temp.delete() }
                        } else if (System.currentTimeMillis()-path.lastModified()>TimeUnit.DAYS.toMillis(1)) path.setLastModified(System.currentTimeMillis())
                    }
                    result
                } catch (e: CancellationException) { throw e }
                  catch (e: Exception) { android.util.Log.w("GlyphDepot", "Icon unavailable: $id",e); null }
            }
        }
    }
    suspend fun warm(c: Context, model: HomeModel, home: Home) = withContext(worker) {
        val ids = (home.grid.toSortedMap().values.flatMap { it.ids } + home.apps.keys).distinct()
        coroutineScope {
            repeat(2) { lane -> launch {
                for (i in lane until ids.size step 2) { ensureActive(); get(c,model,ids[i],home.revision); yield() }
            } }
        }
        var used = 0L
        folder(c).listFiles()?.sortedByDescending { it.lastModified() }?.forEach {
            if (it.extension == "png") { used += it.length(); if (used > 56L*1024*1024) it.delete() }
            else if (System.currentTimeMillis()-it.lastModified()>86400000L) it.delete()
        }
    }
}

@Composable
internal fun WarmGlyphs(home: Home, model: HomeModel) {
    val ctx = LocalContext.current.applicationContext
    LaunchedEffect(model,home.ready,home.revision,home.apps) {
        if (home.ready) model.depot.warm(ctx,model,home)
    }
}
