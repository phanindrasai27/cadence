package dev.cadence.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cadence.core.Exercise
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The movement frames, straight out of the bundled library.
 *
 * Two frames per exercise, the start and the end of the movement, which is the
 * whole point of shipping pictures: you can see what to do without reading.
 * Decoded once and kept in a small cache, because a session screen scrolls
 * through them faster than the disk can answer.
 */
object Art {
    private val cache = object : LruCache<String, Bitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    /** A frame already decoded, so a screen can draw it on its first frame. */
    fun cached(path: String): Bitmap? = cache.get(path)

    /**
     * How full the frame cache is, in the kilobytes it is measured in. Read by the screenshot
     * harness: a warm-up that fills this cache evicts the frames a screen is about to draw, and
     * the only way to know that happened is to read the number rather than assume the call.
     */
    fun sizeKb(): Int = cache.size()

    /** The cap the cache was built with, in the same kilobytes. */
    const val CAP_KB: Int = 32 * 1024

    /**
     * Small copies for rows. A 56dp box was holding a full-size drawing, which is both
     * wasteful and, in practice, self-defeating: 48 of them do not fit the frame cache, so
     * the ones decoded first are evicted before they are drawn and the list shows holes.
     * These are decoded at the size they are shown, in their own small cache.
     */
    private val thumbs = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private fun thumbKey(path: String, maxPx: Int) = "$path@$maxPx"

    /**
     * A thumbnail already available, or one derived on the spot from a frame that is already
     * decoded. Deriving is a scale of an existing bitmap, cheap enough to do synchronously,
     * and it means a screen that already has the full drawing never shows a hole waiting for
     * a second decode of the same file.
     */
    fun cachedThumb(path: String, maxPx: Int): Bitmap? {
        thumbs.get(thumbKey(path, maxPx))?.let { return it }
        val full = cache.get(path)
        if (full == null) return null
        val longest = maxOf(full.width, full.height)
        if (longest <= 0) return null
        val scale = maxPx.toFloat() / longest
        val scaled = runCatching {
            Bitmap.createScaledBitmap(
                full,
                (full.width * scale).toInt().coerceAtLeast(1),
                (full.height * scale).toInt().coerceAtLeast(1),
                true
            )
        }.getOrNull() ?: return null
        thumbs.put(thumbKey(path, maxPx), scaled)
        return scaled
    }

    /**
     * How full the thumbnail cache is, in the kilobytes it is measured in, and its cap. The
     * harness reads these rather than assuming a load that returned left a bitmap behind.
     */
    fun thumbSizeKb(): Int = thumbs.size()

    const val THUMB_CAP_KB: Int = 4 * 1024


    suspend fun loadThumb(context: Context, path: String, maxPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        thumbs.get(thumbKey(path, maxPx)) ?: runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            context.assets.open(path).use { BitmapFactory.decodeStream(it, null, options) }
                ?.also { thumbs.put(thumbKey(path, maxPx), it) }
        }.getOrNull()
    }

    suspend fun load(context: Context, path: String): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(path) ?: runCatching {
            context.assets.open(path).use { stream ->
                BitmapFactory.decodeStream(stream)?.also { cache.put(path, it) }
            }
        }.getOrNull()
    }
}

@Composable
fun MovementFrames(
    exercise: Exercise,
    modifier: Modifier = Modifier,
    height: Int = 150,
    showCredit: Boolean = true
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Start from whatever is already decoded, so a frame that has been seen once
    // draws on the first frame instead of after a decode.
    val frames by produceState(exercise.images.mapNotNull { Art.cached(it) }, exercise.slug) {
        value = exercise.images.mapNotNull { Art.load(context, it) }
    }

    Column(modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (frames.isEmpty()) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(60.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ink.surfaceHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Text("no drawing for this movement", color = Ink.muted, fontSize = 11.sp)
                }
            } else {
                frames.take(2).forEachIndexed { index, bitmap ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(height.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ink.surfaceHigh)
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = if (index == 0) "start of ${exercise.name}" else "end of ${exercise.name}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(height.dp)
                                .padding(4.dp)
                        )
                        Text(
                            text = if (index == 0) "START" else "END",
                            color = Ink.muted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                        )
                    }
                }
            }
        }
        if (showCredit) {
            val credit = exercise.artCredit
            Text(
                text = when {
                    credit != null -> "$credit · drawing, not a photo of this exact exercise"
                    exercise.images.isEmpty() -> "no art for this exercise"
                    else -> "Cadence pictogram · the same figure stands in for similar movements"
                },
                color = Ink.muted,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}
