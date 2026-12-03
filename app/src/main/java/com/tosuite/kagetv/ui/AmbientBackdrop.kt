package com.tosuite.kagetv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

private val DefaultAmbientPair = KageColors.Bg to KageColors.Bg
private val ambientColorCache = ConcurrentHashMap<String, Pair<Color, Color>>()

/**
 * Extracts a pair of refined, dark-mode-safe ambient glow colors from a tiny 16x24
 * software-decoded copy of the poster image (<0.2ms CPU, cached in RAM by URL).
 */
private suspend fun extractAmbientColors(context: Context, posterUrl: String): Pair<Color, Color> {
    ambientColorCache[posterUrl]?.let { return it }
    return withContext(Dispatchers.IO) {
        val result = runCatching {
            val req = ImageRequest.Builder(context)
                .data(posterUrl)
                .size(16, 24)
                .allowHardware(false)
                .memoryCacheKey("ambient16|$posterUrl")
                .build()
            val res = context.imageLoader.execute(req) as? SuccessResult ?: return@runCatching DefaultAmbientPair
            val bmp = res.drawable.toBitmap(width = 16, height = 24, config = Bitmap.Config.ARGB_8888)
            sampleBitmapColors(bmp)
        }.getOrDefault(DefaultAmbientPair)
        if (result != DefaultAmbientPair) {
            ambientColorCache[posterUrl] = result
        }
        result
    }
}

private fun sampleBitmapColors(bmp: Bitmap): Pair<Color, Color> {
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) return DefaultAmbientPair

    // 12 hue buckets (30 degrees each) to find dominant & complementary vibrant tones
    val bucketWeight = FloatArray(12)
    val bucketR = FloatArray(12)
    val bucketG = FloatArray(12)
    val bucketB = FloatArray(12)
    val hsv = FloatArray(3)
    var fallbackR = 0f
    var fallbackG = 0f
    var fallbackB = 0f
    var fallbackCount = 0f

    for (y in 0 until h) {
        for (x in 0 until w) {
            val px = bmp.getPixel(x, y)
            val r = AndroidColor.red(px)
            val g = AndroidColor.green(px)
            val b = AndroidColor.blue(px)
            AndroidColor.RGBToHSV(r, g, b, hsv)
            val sat = hsv[1]
            val v = hsv[2]
            fallbackR += r
            fallbackG += g
            fallbackB += b
            fallbackCount += 1f

            // Skip near-black and washed-out white pixels
            if (v < 0.14f || v > 0.96f && sat < 0.12f) continue
            val weight = (0.25f + sat * 1.4f) * (0.4f + v * 0.6f)
            val bucket = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
            bucketWeight[bucket] += weight
            bucketR[bucket] += r * weight
            bucketG[bucket] += g * weight
            bucketB[bucket] += b * weight
        }
    }

    var primaryBucket = -1
    var maxW = 0f
    for (i in 0 until 12) {
        if (bucketWeight[i] > maxW) {
            maxW = bucketWeight[i]
            primaryBucket = i
        }
    }

    if (primaryBucket < 0 || maxW <= 0f) {
        if (fallbackCount <= 0f) return DefaultAmbientPair
        val avg = tuneForAmbientGlow(
            (fallbackR / fallbackCount).toInt(),
            (fallbackG / fallbackCount).toInt(),
            (fallbackB / fallbackCount).toInt()
        )
        return avg to avg
    }

    val pColor = tuneForAmbientGlow(
        (bucketR[primaryBucket] / maxW).toInt(),
        (bucketG[primaryBucket] / maxW).toInt(),
        (bucketB[primaryBucket] / maxW).toInt()
    )

    // Find secondary hue bucket at least 2 buckets (~60 deg) away for rich dual-orb depth
    var secondaryBucket = -1
    var secMaxW = 0f
    for (i in 0 until 12) {
        val dist = minOf(abs(i - primaryBucket), 12 - abs(i - primaryBucket))
        if (dist >= 2 && bucketWeight[i] > secMaxW) {
            secMaxW = bucketWeight[i]
            secondaryBucket = i
        }
    }

    val sColor = if (secondaryBucket >= 0 && secMaxW > maxW * 0.22f) {
        tuneForAmbientGlow(
            (bucketR[secondaryBucket] / secMaxW).toInt(),
            (bucketG[secondaryBucket] / secMaxW).toInt(),
            (bucketB[secondaryBucket] / secMaxW).toInt()
        )
    } else {
        pColor
    }

    return pColor to sColor
}

private fun tuneForAmbientGlow(r: Int, g: Int, b: Int): Color {
    val hsv = FloatArray(3)
    AndroidColor.RGBToHSV(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255), hsv)
    // Keep hue authentic, clamp saturation & value for refined dark-TV ambiance
    hsv[1] = hsv[1].coerceIn(0.28f, 0.72f)
    hsv[2] = hsv[2].coerceIn(0.45f, 0.78f)
    return Color(AndroidColor.HSVToColor(hsv))
}

/**
 * Pure-GPU ambient radial color glow background (zero blur shader, zero layout recomposition).
 * Smoothly cross-fades dominant poster colors with debounce so fast D-Pad scrolling stays 60fps.
 */
@Composable
fun AmbientColorBackground(
    posterUrl: String?,
    debounceMs: Long = 220L,
    intensity: Float = 1f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var targetColors by remember { mutableStateOf(DefaultAmbientPair) }

    LaunchedEffect(posterUrl) {
        val url = posterUrl?.trim().orEmpty()
        if (url.isBlank()) {
            targetColors = DefaultAmbientPair
            return@LaunchedEffect
        }
        ambientColorCache[url]?.let { cached ->
            targetColors = cached
            return@LaunchedEffect
        }
        if (debounceMs > 0L) {
            delay(debounceMs)
        }
        targetColors = extractAmbientColors(context, url)
    }

    val animPrimary by animateColorAsState(
        targetValue = targetColors.first,
        animationSpec = tween(durationMillis = 650),
        label = "ambientPrimary"
    )
    val animSecondary by animateColorAsState(
        targetValue = targetColors.second,
        animationSpec = tween(durationMillis = 650),
        label = "ambientSecondary"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = KageColors.Bg)
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        if (animPrimary != KageColors.Bg) {
            val primaryCenter = Offset(w * 0.72f, h * 0.16f)
            val primaryRadius = w * 0.72f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animPrimary.copy(alpha = (0.30f * intensity).coerceIn(0f, 0.45f)),
                        animPrimary.copy(alpha = (0.11f * intensity).coerceIn(0f, 0.20f)),
                        Color.Transparent
                    ),
                    center = primaryCenter,
                    radius = primaryRadius
                )
            )
        }

        if (animSecondary != KageColors.Bg) {
            val secondaryCenter = Offset(w * 0.18f, h * 0.88f)
            val secondaryRadius = w * 0.62f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animSecondary.copy(alpha = (0.20f * intensity).coerceIn(0f, 0.32f)),
                        animSecondary.copy(alpha = (0.07f * intensity).coerceIn(0f, 0.14f)),
                        Color.Transparent
                    ),
                    center = secondaryCenter,
                    radius = secondaryRadius
                )
            )
        }
    }
}
