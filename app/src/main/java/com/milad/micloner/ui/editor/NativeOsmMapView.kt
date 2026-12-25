package com.milad.micloner.ui.editor

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/** Standard Web Mercator (EPSG:3857) projection math for 256-unit OSM slippy tiles. */
object OsmProjection {
    const val MIN_ZOOM = 2
    const val MAX_ZOOM = 18
    const val MAX_LAT = 85.0511287

    fun clampLat(lat: Double): Double = lat.coerceIn(-MAX_LAT, MAX_LAT)

    fun wrapLng(lng: Double): Double {
        var x = (lng + 180.0) % 360.0
        if (x < 0.0) x += 360.0
        return x - 180.0
    }

    fun tilesPerAxis(zoom: Int): Int = 1 shl zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)

    /** Returns fractional tile coordinates (tx, ty) in [0, 2^zoom]. */
    fun latLngToTile(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
        val n = 2.0.pow(zoom.coerceIn(MIN_ZOOM, MAX_ZOOM))
        val clampedLat = clampLat(lat)
        val wrappedLng = wrapLng(lng)
        val latRad = clampedLat * PI / 180.0
        val tx = (wrappedLng + 180.0) / 360.0 * n
        val ty = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
        return tx to ty
    }

    /** Inverse of [latLngToTile]. Wraps x around the antimeridian and clamps y to valid bounds. */
    fun tileToLatLng(tx: Double, ty: Double, zoom: Int): Pair<Double, Double> {
        val n = 2.0.pow(zoom.coerceIn(MIN_ZOOM, MAX_ZOOM))
        val lng = wrapLng(tx / n * 360.0 - 180.0)
        val clampedY = ty.coerceIn(0.0, n)
        val lat = atan(sinh(PI * (1.0 - 2.0 * clampedY / n))) * 180.0 / PI
        return clampLat(lat) to lng
    }
}

private data class TileBitmapResult(val bitmap: ImageBitmap, val usedCartoFallback: Boolean, val byteSize: Int)

private object OsmTileLoader {
    private const val MAX_MEM_BYTES = 8 * 1024 * 1024 // 8 MB in-memory tile cap
    private const val MAX_DISK_BYTES = 12L * 1024L * 1024L
    private const val MAX_TILE_BYTES = 512 * 1024 // 512 KB cap rejects captive portals / huge payloads
    private const val MAX_TILE_DIM = 512 // Standard OSM/CARTO tiles are 256x256 (or 512x512 @2x)

    private val memCache = object : LruCache<String, TileBitmapResult>(MAX_MEM_BYTES) {
        override fun sizeOf(key: String, value: TileBitmapResult): Int = value.byteSize
    }
    private val fetchPermits = Semaphore(8)
    private val diskLock = Any()
    private val writesSincePrune = AtomicInteger(0)

    private fun cacheDir(context: Context): File = File(context.cacheDir, "osm_tiles").apply { mkdirs() }

    private fun tileKey(z: Int, x: Int, y: Int): String = "$z/$x/$y"

    fun getMemory(z: Int, x: Int, y: Int): TileBitmapResult? = synchronized(memCache) {
        memCache.get(tileKey(z, x, y))
    }

    private fun putMemory(z: Int, x: Int, y: Int, value: TileBitmapResult) {
        synchronized(memCache) {
            memCache.put(tileKey(z, x, y), value)
        }
    }

    private fun diskFile(context: Context, provider: String, z: Int, x: Int, y: Int): File =
        File(cacheDir(context), "${provider}_${z}_${x}_${y}.png")

    private fun writeDiskAtomic(dir: File, target: File, bytes: ByteArray) {
        runCatching {
            val tmp = File(dir, "${target.name}.${Thread.currentThread().id}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            if (writesSincePrune.incrementAndGet() >= 16) {
                writesSincePrune.set(0)
                pruneDiskCacheLocked(dir)
            }
        }
    }

    private fun pruneDiskCacheLocked(dir: File) {
        synchronized(diskLock) {
            val files = dir.listFiles() ?: return
            var total = files.sumOf { it.length() }
            if (total <= MAX_DISK_BYTES) return
            for (f in files.sortedBy { it.lastModified() }) {
                if (total <= MAX_DISK_BYTES / 2) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }

    private fun downloadBytes(urlStr: String, userAgent: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_500
                readTimeout = 6_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "$userAgent (https://github.com/Miladc38/MiCloner)")
                setRequestProperty("Accept", "image/png,image/*;q=0.9,*/*;q=0.1")
            }
            if (conn.responseCode !in 200..299) return null
            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.isNotEmpty() && !contentType.startsWith("image/")) return null
            val contentLen = conn.contentLengthLong
            if (contentLen > MAX_TILE_BYTES) return null

            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream(if (contentLen in 1..MAX_TILE_BYTES) contentLen.toInt() else 16_384)
                val buf = ByteArray(8_192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_TILE_BYTES) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeTileBounded(bytes: ByteArray): Pair<ImageBitmap, Int>? = runCatching {
        if (bytes.isEmpty() || bytes.size > MAX_TILE_BYTES) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..MAX_TILE_DIM || bounds.outHeight !in 1..MAX_TILE_DIM) return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val byteSize = bmp.allocationByteCount.coerceAtLeast(1)
        bmp.asImageBitmap() to byteSize
    }.getOrNull()

    suspend fun load(
        context: Context,
        z: Int,
        x: Int,
        y: Int,
        userAgent: String,
    ): TileBitmapResult? {
        getMemory(z, x, y)?.let { return it }
        currentCoroutineContext().ensureActive()
        return fetchPermits.withPermit {
            currentCoroutineContext().ensureActive()
            getMemory(z, x, y)?.let { return@withPermit it }
            withContext(Dispatchers.IO) {
                val dir = cacheDir(context)
                for ((provider, isCarto) in listOf("osm" to false, "carto" to true)) {
                    currentCoroutineContext().ensureActive()
                    val f = diskFile(context, provider, z, x, y)
                    if (f.isFile && f.length() in 1..MAX_TILE_BYTES.toLong()) {
                        val decoded = runCatching { decodeTileBounded(f.readBytes()) }.getOrNull()
                        if (decoded != null) {
                            f.setLastModified(System.currentTimeMillis())
                            val res = TileBitmapResult(decoded.first, isCarto, decoded.second)
                            putMemory(z, x, y, res)
                            return@withContext res
                        } else {
                            f.delete()
                        }
                    } else if (f.isFile) {
                        f.delete()
                    }
                }

                val urls = listOf(
                    Triple("osm", "https://tile.openstreetmap.org/$z/$x/$y.png", false),
                    Triple("carto", "https://a.basemaps.cartocdn.com/rastertiles/voyager/$z/$x/$y.png", true),
                )
                for ((provider, url, isCarto) in urls) {
                    currentCoroutineContext().ensureActive()
                    val bytes = downloadBytes(url, userAgent) ?: continue
                    currentCoroutineContext().ensureActive()
                    val decoded = decodeTileBounded(bytes) ?: continue
                    writeDiskAtomic(dir, diskFile(context, provider, z, x, y), bytes)
                    val res = TileBitmapResult(decoded.first, isCarto, decoded.second)
                    putMemory(z, x, y, res)
                    return@withContext res
                }
                null
            }
        }
    }
}

private data class VisibleTile(val z: Int, val x: Int, val y: Int, val drawX: Int, val drawY: Int) {
    val key: String get() = "$z/$x/$y"
}

/**
 * Pure Jetpack Compose interactive OpenStreetMap tile viewer (adapted from Mi-Parallel).
 * Zero WebView, zero third-party map SDK assets, automatic OSM -> CARTO fallback,
 * bounded memory LRU + atomic disk cache, pan/tap/pinch/zoom support.
 */
@Composable
fun NativeOsmMapView(
    selectedLat: Double,
    selectedLng: Double,
    cameraLat: Double,
    cameraLng: Double,
    cameraZoom: Int,
    cameraSeq: Int,
    retryKey: Int,
    userAgent: String,
    modifier: Modifier = Modifier,
    onPick: (Double, Double) -> Unit,
    onAllTilesFailed: () -> Unit,
    onAnyTileLoaded: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val tilePx = with(density) { 256.dp.toPx() }

    var centerLat by remember { mutableStateOf(OsmProjection.clampLat(cameraLat)) }
    var centerLng by remember { mutableStateOf(OsmProjection.wrapLng(cameraLng)) }
    var zoom by remember { mutableIntStateOf(cameraZoom.coerceIn(OsmProjection.MIN_ZOOM, OsmProjection.MAX_ZOOM)) }
    var pinchScale by remember { mutableStateOf(1f) }

    LaunchedEffect(cameraSeq) {
        if (cameraSeq > 0) {
            centerLat = OsmProjection.clampLat(cameraLat)
            centerLng = OsmProjection.wrapLng(cameraLng)
            zoom = cameraZoom.coerceIn(OsmProjection.MIN_ZOOM, OsmProjection.MAX_ZOOM)
            pinchScale = 1f
        }
    }

    val tileBitmaps = remember { mutableStateMapOf<String, ImageBitmap>() }
    val failedKeys = remember { HashSet<String>() }
    var lastRetryKey by remember { mutableIntStateOf(retryKey) }
    var usedCarto by remember { mutableStateOf(false) }
    var loadedCount by remember { mutableIntStateOf(0) }
    var loadingVisible by remember { mutableStateOf(false) }

    val latestOnPick by rememberUpdatedState(onPick)
    val latestOnAllTilesFailed by rememberUpdatedState(onAllTilesFailed)
    val latestOnAnyTileLoaded by rememberUpdatedState(onAnyTileLoaded)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier = modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFFE8ECF5)),
        ) {
            val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            val (centerTx, centerTy) = OsmProjection.latLngToTile(centerLat, centerLng, zoom)
            val axisCount = OsmProjection.tilesPerAxis(zoom)

            val minTx = floor(centerTx - widthPx / 2f / tilePx).toInt()
            val maxTx = ceil(centerTx + widthPx / 2f / tilePx).toInt()
            val minTy = floor(centerTy - heightPx / 2f / tilePx).toInt().coerceIn(0, axisCount - 1)
            val maxTy = ceil(centerTy + heightPx / 2f / tilePx).toInt().coerceIn(0, axisCount - 1)

            val visibleTiles = remember(zoom, minTx, maxTx, minTy, maxTy, centerTx, centerTy, widthPx, heightPx, tilePx) {
                buildList {
                    for (ty in minTy..maxTy) {
                        for (rawTx in minTx..maxTx) {
                            val wx = ((rawTx % axisCount) + axisCount) % axisCount
                            val drawX = (widthPx / 2f + (rawTx - centerTx) * tilePx).roundToInt()
                            val drawY = (heightPx / 2f + (ty - centerTy) * tilePx).roundToInt()
                            add(VisibleTile(zoom, wx, ty, drawX, drawY))
                        }
                    }
                }
            }

            val visibleKeySignature = remember(visibleTiles, retryKey) {
                visibleTiles.asSequence().map { it.key }.distinct().joinToString(",") + "#$retryKey"
            }

            LaunchedEffect(visibleKeySignature) {
                if (retryKey != lastRetryKey) {
                    lastRetryKey = retryKey
                    failedKeys.clear()
                }
                val visibleKeySet = visibleTiles.mapTo(HashSet(visibleTiles.size)) { it.key }
                if (tileBitmaps.size > 64) {
                    tileBitmaps.keys.filter { it !in visibleKeySet }.forEach { tileBitmaps.remove(it) }
                }
                if (failedKeys.size > 64) {
                    failedKeys.retainAll(visibleKeySet)
                }

                val uniqueVisible = visibleTiles.distinctBy { it.key }
                val missing = ArrayList<VisibleTile>()
                var cachedHits = 0
                for (t in uniqueVisible) {
                    val cached = OsmTileLoader.getMemory(t.z, t.x, t.y)
                    if (cached != null) {
                        if (!tileBitmaps.containsKey(t.key)) {
                            tileBitmaps[t.key] = cached.bitmap
                        }
                        if (cached.usedCartoFallback) usedCarto = true
                        cachedHits++
                    } else if (!tileBitmaps.containsKey(t.key) && t.key !in failedKeys) {
                        missing.add(t)
                    }
                }
                if (cachedHits > 0 && loadedCount == 0) {
                    loadedCount += cachedHits
                    latestOnAnyTileLoaded()
                }
                if (missing.isEmpty()) {
                    loadingVisible = false
                    return@LaunchedEffect
                }
                loadingVisible = uniqueVisible.none { tileBitmaps.containsKey(it.key) }
                val results = coroutineScope {
                    missing.map { t ->
                        async { t to OsmTileLoader.load(context, t.z, t.x, t.y, userAgent) }
                    }.awaitAll()
                }
                var newlyLoaded = 0
                var newlyFailed = 0
                for ((t, res) in results) {
                    if (res != null) {
                        tileBitmaps[t.key] = res.bitmap
                        failedKeys.remove(t.key)
                        if (res.usedCartoFallback) usedCarto = true
                        newlyLoaded++
                    } else {
                        failedKeys.add(t.key)
                        newlyFailed++
                    }
                }
                loadingVisible = false
                if (newlyLoaded > 0) {
                    loadedCount += newlyLoaded
                    latestOnAnyTileLoaded()
                } else if (loadedCount == 0 && newlyFailed > 0 && failedKeys.size >= minOf(3, uniqueVisible.size)) {
                    latestOnAllTilesFailed()
                }
            }

            val tileSizeInt = IntSize(tilePx.roundToInt() + 1, tilePx.roundToInt() + 1)

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(widthPx, heightPx, tilePx) {
                        detectTapGestures { offset ->
                            val (curTx, curTy) = OsmProjection.latLngToTile(centerLat, centerLng, zoom)
                            val tx = curTx + (offset.x - widthPx / 2f) / tilePx
                            val ty = curTy + (offset.y - heightPx / 2f) / tilePx
                            val (pLat, pLng) = OsmProjection.tileToLatLng(tx, ty, zoom)
                            latestOnPick(pLat, pLng)
                        }
                    }
                    .pointerInput(tilePx) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            if (pan != Offset.Zero) {
                                val (curTx, curTy) = OsmProjection.latLngToTile(centerLat, centerLng, zoom)
                                val nextTx = curTx - pan.x / tilePx
                                val nextTy = curTy - pan.y / tilePx
                                val (nextLat, nextLng) = OsmProjection.tileToLatLng(nextTx, nextTy, zoom)
                                centerLat = nextLat
                                centerLng = nextLng
                            }
                            if (gestureZoom != 1f) {
                                val nextScale = (pinchScale * gestureZoom).coerceIn(0.55f, 1.85f)
                                if (nextScale >= 1.55f && zoom < OsmProjection.MAX_ZOOM) {
                                    zoom = (zoom + 1).coerceAtMost(OsmProjection.MAX_ZOOM)
                                    pinchScale = 1f
                                } else if (nextScale <= 0.65f && zoom > OsmProjection.MIN_ZOOM) {
                                    zoom = (zoom - 1).coerceAtLeast(OsmProjection.MIN_ZOOM)
                                    pinchScale = 1f
                                } else {
                                    pinchScale = when {
                                        zoom >= OsmProjection.MAX_ZOOM && nextScale > 1f -> 1f
                                        zoom <= OsmProjection.MIN_ZOOM && nextScale < 1f -> 1f
                                        else -> nextScale
                                    }
                                }
                            } else {
                                pinchScale = 1f
                            }
                        }
                    },
            ) {
                val gridColor = Color(0xFFD5DCEB)
                val step = tilePx / 4f
                if (step > 8f) {
                    val startX = ((widthPx / 2f - (centerTx % 1.0) * tilePx) % step).toFloat()
                    var gx = startX - step
                    while (gx < size.width) {
                        drawLine(gridColor, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                        gx += step
                    }
                    val startY = ((heightPx / 2f - (centerTy % 1.0) * tilePx) % step).toFloat()
                    var gy = startY - step
                    while (gy < size.height) {
                        drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                        gy += step
                    }
                }

                for (t in visibleTiles) {
                    val bmp = tileBitmaps[t.key] ?: continue
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(t.drawX, t.drawY),
                        dstSize = tileSizeInt,
                    )
                }

                val (pinTxRaw, pinTy) = OsmProjection.latLngToTile(selectedLat, selectedLng, zoom)
                var deltaTx = pinTxRaw - centerTx
                val half = axisCount / 2.0
                if (deltaTx > half) deltaTx -= axisCount
                if (deltaTx < -half) deltaTx += axisCount
                val pinX = (widthPx / 2f + deltaTx * tilePx).toFloat()
                val pinY = (heightPx / 2f + (pinTy - centerTy) * tilePx).toFloat()

                if (pinX in -40f..(size.width + 40f) && pinY in -60f..(size.height + 60f)) {
                    val scale = 1.dp.toPx()
                    drawOval(
                        color = Color(0x33000000),
                        topLeft = Offset(pinX - 8f * scale, pinY - 3f * scale),
                        size = androidx.compose.ui.geometry.Size(16f * scale, 6f * scale),
                    )
                    val path = Path().apply {
                        val r = 13f * scale
                        val cy = pinY - 24f * scale
                        moveTo(pinX, pinY)
                        cubicTo(
                            pinX - r * 0.25f, pinY - 7f * scale,
                            pinX - r, cy + r * 0.65f,
                            pinX - r, cy,
                        )
                        cubicTo(
                            pinX - r, cy - r * 1.15f,
                            pinX + r, cy - r * 1.15f,
                            pinX + r, cy,
                        )
                        cubicTo(
                            pinX + r, cy + r * 0.65f,
                            pinX + r * 0.25f, pinY - 7f * scale,
                            pinX, pinY,
                        )
                        close()
                    }
                    drawPath(path, color = Color(0xFF3A54B4))
                    drawPath(path, color = Color.White, style = Stroke(width = 2.2f * scale))
                    drawCircle(
                        color = Color.White,
                        radius = 5f * scale,
                        center = Offset(pinX, pinY - 24f * scale),
                    )
                }
            }

            if (loadingVisible) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.92f),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF3A54B4),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "OpenStreetMap…",
                            fontSize = 11.sp,
                            color = Color(0xFF2B334D),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ZoomCircleButton("+", enabled = zoom < OsmProjection.MAX_ZOOM) {
                    zoom = (zoom + 1).coerceAtMost(OsmProjection.MAX_ZOOM)
                    pinchScale = 1f
                }
                ZoomCircleButton("−", enabled = zoom > OsmProjection.MIN_ZOOM) {
                    zoom = (zoom - 1).coerceAtLeast(OsmProjection.MIN_ZOOM)
                    pinchScale = 1f
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clip(RoundedCornerShape(topStart = 8.dp))
                    .background(Color.White.copy(alpha = 0.8f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = if (usedCarto) "© OpenStreetMap · CARTO" else "© OpenStreetMap",
                    fontSize = 10.sp,
                    color = Color(0xFF464E66),
                )
            }
        }
    }
}

@Composable
private fun ZoomCircleButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = Color.White.copy(alpha = if (enabled) 0.94f else 0.6f),
        shadowElevation = 3.dp,
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF2B334D).copy(alpha = if (enabled) 1f else 0.4f),
            )
        }
    }
}
