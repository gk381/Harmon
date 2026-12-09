package com.nimaa.hidara.ui.player

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the player stands on, made once per cover from a small copy of it.
 *
 * [mesh] is the cover's own colours carried on below it: the cover is averaged
 * into an 8 × 8 grid, its bottom row kept as the first row (so the colour under
 * the cover is the colour it ended on, with no seam), and the rest flipped and
 * shuffled sideways so nothing recognisable lines up with the picture above.
 * Blurred small and drawn stretched, the graphics hardware smooths it for free.
 *
 * [blurred] is the whole cover blurred, for under the lyrics and the queue.
 */
class ArtworkLook(val mesh: ImageBitmap, val blurred: ImageBitmap, val top: Color)

private val looks = LruCache<String, ArtworkLook>(24)

@Composable
fun rememberArtworkLook(url: String?): ArtworkLook? {
    val context = LocalContext.current
    val look by produceState(url?.let { looks.get(it) }, url) {
        if (url == null) { value = null; return@produceState }
        looks.get(url)?.let { value = it; return@produceState }
        val bitmap = withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build()
            try { (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        } ?: return@produceState
        value = withContext(Dispatchers.Default) { lookOf(bitmap) }.also { looks.put(url, it) }
    }
    return look
}

private fun lookOf(source: Bitmap): ArtworkLook {
    val grid = Bitmap.createScaledBitmap(source, 8, 8, true)
    val cells = IntArray(64)
    grid.getPixels(cells, 0, 8, 0, 0, 8, 8)
    // Ten rows: the cover's bottom row twice (so it survives the blur as the top edge), then the rest shuffled
    val rows = 10
    val mesh = IntArray(rows * 8)
    for (r in 0 until rows) for (c in 0 until 8) {
        mesh[r * 8 + c] = when (r) {
            0, 1 -> cells[7 * 8 + c]
            else -> cells[(9 - r) * 8 + (c + r * 3) % 8]
        }
    }
    val meshBitmap = Bitmap.createBitmap(mesh.map { darken(it, 0.8f) }.toIntArray(), 8, rows, Bitmap.Config.ARGB_8888)
    val meshSoft = blur(Bitmap.createScaledBitmap(meshBitmap, 32, 40, true), 3, 3)

    val small = Bitmap.createScaledBitmap(source, 36, 36, true)
    val dimmed = IntArray(36 * 36)
    small.getPixels(dimmed, 0, 36, 0, 0, 36, 36)
    val blurred = blur(Bitmap.createBitmap(dimmed.map { darken(it, 0.62f) }.toIntArray(), 36, 36, Bitmap.Config.ARGB_8888), 4, 3)

    val first = Color(darken(cells[7 * 8 + 4], 0.78f))
    return ArtworkLook(meshSoft.asImageBitmap(), blurred.asImageBitmap(), first)
}

private fun darken(argb: Int, by: Float): Int {
    val r = ((argb shr 16) and 0xFF) * by
    val g = ((argb shr 8) and 0xFF) * by
    val b = (argb and 0xFF) * by
    return (0xFF shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
}

/** A box blur, [passes] times over, on a small bitmap. */
private fun blur(bitmap: Bitmap, radius: Int, passes: Int): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    var px = IntArray(w * h)
    bitmap.getPixels(px, 0, w, 0, 0, w, h)
    var tmp = IntArray(w * h)
    repeat(passes) {
        boxPass(px, tmp, w, h, radius, horizontal = true)
        boxPass(tmp, px, w, h, radius, horizontal = false)
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
    val outer = if (horizontal) h else w
    val inner = if (horizontal) w else h
    for (o in 0 until outer) {
        for (i in 0 until inner) {
            var r = 0
            var g = 0
            var b = 0
            var n = 0
            for (k in -radius..radius) {
                val j = (i + k).coerceIn(0, inner - 1)
                val p = if (horizontal) src[o * w + j] else src[j * w + o]
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
                n++
            }
            val v = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            if (horizontal) dst[o * w + i] = v else dst[i * w + o] = v
        }
    }
}

/**
 * The cover's colours below [seam] (pixels from the top): the mesh stretched over
 * everything under it, its first row held above it, so the colour runs on from
 * where the cover stops. Crossfades when the song changes.
 */
@Composable
fun MeshBehind(look: ArtworkLook?, seam: () -> Float, modifier: Modifier = Modifier) {
    Crossfade(look, animationSpec = tween(600), label = "mesh", modifier = modifier) { shown ->
        Canvas(Modifier.fillMaxSize()) {
            if (shown == null) {
                drawRect(Color(0xFF111113))
                return@Canvas
            }
            val s = seam().coerceIn(0f, size.height)
            // Above the seam: the mesh's first row, held
            if (s > 0f) drawImage(
                shown.mesh,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(shown.mesh.width, 1),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.toInt(), s.toInt() + 2),
                filterQuality = FilterQuality.Low,
            )
            drawImage(
                shown.mesh,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(shown.mesh.width, shown.mesh.height),
                dstOffset = IntOffset(0, s.toInt()),
                dstSize = IntSize(size.width.toInt(), (size.height - s).toInt().coerceAtLeast(1)),
                filterQuality = FilterQuality.Low,
            )
        }
    }
}

/** The whole cover, blurred and darkened, filling the screen (cropped to it). Crossfades on change. */
@Composable
fun BlurredCover(look: ArtworkLook?, modifier: Modifier = Modifier) {
    Crossfade(look, animationSpec = tween(600), label = "blurred", modifier = modifier) { shown ->
        Canvas(Modifier.fillMaxSize()) {
            if (shown == null) {
                drawRect(Color(0xFF111113))
                return@Canvas
            }
            val image = shown.blurred
            // Crop to fill: the cover is square, the screen is tall
            val scale = maxOf(size.width / image.width, size.height / image.height)
            val w = image.width * scale
            val h = image.height * scale
            drawImage(
                image,
                dstOffset = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                dstSize = IntSize(w.toInt(), h.toInt()),
                filterQuality = FilterQuality.Low,
            )
            drawRect(Color.Black.copy(alpha = 0.18f), topLeft = Offset.Zero, size = size)
        }
    }
}
