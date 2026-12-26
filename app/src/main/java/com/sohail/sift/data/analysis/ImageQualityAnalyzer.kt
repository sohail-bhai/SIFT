package com.sohail.sift.data.analysis

/**
 * Pure image quality measurements derived from a downsampled grayscale grid.
 */
data class QualityMetrics(
    val sharpnessScore: Double,
    val meanBrightness: Double
)

/**
 * Computes sharpness (Laplacian variance) and exposure (mean luminance) without allocating native frames.
 */
object ImageQualityAnalyzer {

    private const val MIN_SHARPNESS_THRESHOLD = 45.0
    private const val TOO_DARK_LUMA = 14.0
    private const val TOO_BRIGHT_LUMA = 246.0

    fun analyzeGrayscaleGrid(pixels: IntArray, width: Int, height: Int): QualityMetrics {
        require(width >= 3 && height >= 3) { "Grid must be at least 3x3, got ${width}x$height" }
        require(pixels.size >= width * height) {
            "Expected at least ${width * height} pixels, got ${pixels.size}"
        }

        var lumaSum = 0.0
        val totalPixels = width * height
        for (i in 0 until totalPixels) {
            lumaSum += pixels[i].coerceIn(0, 255)
        }
        val meanBrightness = lumaSum / totalPixels

        var lapSum = 0.0
        var lapSqSum = 0.0
        val interiorCount = (width - 2) * (height - 2)

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val center = pixels[row + x]
                val lap = (
                    pixels[row - width + x] +
                        pixels[row + width + x] +
                        pixels[row + x - 1] +
                        pixels[row + x + 1] -
                        4 * center
                    ).toDouble()
                lapSum += lap
                lapSqSum += lap * lap
            }
        }

        val meanLap = lapSum / interiorCount
        val variance = (lapSqSum / interiorCount) - (meanLap * meanLap)
        return QualityMetrics(
            sharpnessScore = variance.coerceAtLeast(0.0),
            meanBrightness = meanBrightness
        )
    }

    /**
     * Flags blurry photos, pocket black frames, and blown-out shots while avoiding false positives on crisp UI screenshots.
     */
    fun isLikelyBlurryOrBlank(metrics: QualityMetrics, isScreenshot: Boolean): Boolean {
        if (isScreenshot) {
            return metrics.sharpnessScore < 1.0 &&
                (metrics.meanBrightness < 6.0 || metrics.meanBrightness > 250.0)
        }
        return metrics.meanBrightness < TOO_DARK_LUMA ||
            metrics.meanBrightness > TOO_BRIGHT_LUMA ||
            metrics.sharpnessScore < MIN_SHARPNESS_THRESHOLD
    }
}
