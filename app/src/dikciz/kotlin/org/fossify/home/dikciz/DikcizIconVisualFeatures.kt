package org.fossify.home.dikciz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import kotlin.math.abs

/**
 * Three coarse numbers about an app icon, each in 0..1,
 * from a 16x16 rendering (DW-7). They are only ever a
 * bounded tie-breaker for the keyword model: the
 * contribution is capped at
 * [DikcizCategoryModelAssets.MAXIMUM_ICON_CONTRIBUTION]
 * per domain and icon evidence alone never classifies.
 */
internal data class DikcizIconVisualFeatures(
    /** Mean HSV saturation of the opaque pixels. */
    val saturationMean: Double,
    /** Share of neighbouring pixel pairs with a sharp step. */
    val edgeDensity: Double,
    /** Share of opaque pixels with next to no colour. */
    val monochromeRatio: Double,
) {
    /** The value the model's icon weight [name] multiplies. */
    fun valueOf(name: String): Double = when (name) {
        "saturationMean" -> saturationMean
        "edgeDensity" -> edgeDensity
        "monochromeRatio" -> monochromeRatio
        else -> 0.0
    }

    companion object {
        const val SIZE = 16

        private const val OPAQUE_ALPHA = 128
        private const val EDGE_LUMINANCE_STEP = 0.2
        private const val MONOCHROME_SATURATION = 0.15
        private const val CHANNEL_MAXIMUM = 255.0
        private const val ALPHA_SHIFT = 24
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8
        private const val CHANNEL_MASK = 0xFF
        private const val RED_LUMA = 0.299
        private const val GREEN_LUMA = 0.587
        private const val BLUE_LUMA = 0.114

        /** Pure summary of [SIZE]x[SIZE] ARGB [pixels]. */
        fun of(pixels: IntArray): DikcizIconVisualFeatures {
            require(pixels.size == SIZE * SIZE) { "icon pixel count" }
            var opaque = 0
            var saturation = 0.0
            var monochrome = 0
            var pairs = 0
            var edges = 0
            for (index in pixels.indices) {
                val pixel = pixels[index]
                if (!isOpaque(pixel)) continue
                opaque += 1
                val value = saturationOf(pixel)
                saturation += value
                if (value < MONOCHROME_SATURATION) monochrome += 1
                val right = if (index % SIZE < SIZE - 1) index + 1 else -1
                val below = if (index + SIZE < pixels.size) {
                    index + SIZE
                } else {
                    -1
                }
                for (neighbour in intArrayOf(right, below)) {
                    if (neighbour < 0 || !isOpaque(pixels[neighbour])) {
                        continue
                    }
                    pairs += 1
                    val step = abs(
                        luminanceOf(pixel) - luminanceOf(pixels[neighbour]),
                    )
                    if (step > EDGE_LUMINANCE_STEP) edges += 1
                }
            }
            return DikcizIconVisualFeatures(
                saturationMean = ratio(saturation, opaque),
                edgeDensity = ratio(edges.toDouble(), pairs),
                monochromeRatio = ratio(monochrome.toDouble(), opaque),
            )
        }

        /** Renders [drawable] off screen; worker threads only. */
        fun of(drawable: Drawable): DikcizIconVisualFeatures {
            val bitmap = Bitmap.createBitmap(
                SIZE, SIZE, Bitmap.Config.ARGB_8888,
            )
            val bounds = drawable.copyBounds()
            drawable.setBounds(0, 0, SIZE, SIZE)
            drawable.draw(Canvas(bitmap))
            drawable.bounds = bounds
            val pixels = IntArray(SIZE * SIZE)
            bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
            bitmap.recycle()
            return of(pixels)
        }

        private fun ratio(total: Double, count: Int): Double =
            if (count == 0) 0.0 else total / count

        private fun isOpaque(pixel: Int): Boolean =
            (pixel ushr ALPHA_SHIFT) >= OPAQUE_ALPHA

        private fun channel(pixel: Int, shift: Int): Double =
            ((pixel ushr shift) and CHANNEL_MASK) / CHANNEL_MAXIMUM

        private fun saturationOf(pixel: Int): Double {
            val red = channel(pixel, RED_SHIFT)
            val green = channel(pixel, GREEN_SHIFT)
            val blue = channel(pixel, 0)
            val highest = maxOf(red, green, blue)
            if (highest == 0.0) return 0.0
            return (highest - minOf(red, green, blue)) / highest
        }

        private fun luminanceOf(pixel: Int): Double =
            RED_LUMA * channel(pixel, RED_SHIFT) +
                GREEN_LUMA * channel(pixel, GREEN_SHIFT) +
                BLUE_LUMA * channel(pixel, 0)
    }
}
