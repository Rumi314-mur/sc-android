package com.screenrecorder.app.recorder

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.screenrecorder.app.model.ResolutionOption
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class UnsupportedResolutionException(message: String) : Exception(message)

data class VideoProfile(
    val width: Int,
    val height: Int,
    val frameRate: Int,
    val bitRate: Int,
    val densityDpi: Int
)

object VideoProfileCalculator {

    private const val ALIGNMENT = 16
    private const val MIN_DIMENSION = 160
    private val FALLBACK_SCALES = listOf(1.0, 0.9, 0.8, 0.75, 0.66, 0.5)

    /**
     * Scales [screenWidth] x [screenHeight] so the shorter side targets [targetShortSide]
     * without upscaling, preserving the original aspect ratio and aligning both dimensions
     * to multiples of 16 for H.264 hardware encoder compatibility.
     */
    fun calculateTargetDimensions(
        screenWidth: Int,
        screenHeight: Int,
        targetShortSide: Int
    ): Pair<Int, Int> {
        require(screenWidth > 0 && screenHeight > 0) {
            "Screen dimensions must be positive."
        }
        val nativeShortSide = min(screenWidth, screenHeight)
        val scale = min(1.0, targetShortSide.toDouble() / nativeShortSide.toDouble())
        val rawWidth = (screenWidth * scale).roundToInt()
        val rawHeight = (screenHeight * scale).roundToInt()
        return alignTo16(rawWidth) to alignTo16(rawHeight)
    }

    internal fun alignTo16(value: Int): Int {
        val aligned = (value / ALIGNMENT) * ALIGNMENT
        return max(MIN_DIMENSION, aligned)
    }

    fun resolveSupportedProfile(
        context: Context,
        resolution: ResolutionOption,
        frameRate: Int
    ): VideoProfile {
        val (screenWidth, screenHeight, densityDpi) = getDisplayMetrics(context)
        val (baseWidth, baseHeight) = calculateTargetDimensions(
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            targetShortSide = resolution.shortSidePx
        )

        val capabilities = findBestAvcVideoCapabilities()
        if (capabilities == null) {
            return VideoProfile(
                width = baseWidth,
                height = baseHeight,
                frameRate = frameRate,
                bitRate = resolution.targetBitRateBps,
                densityDpi = densityDpi
            )
        }

        for (factor in FALLBACK_SCALES) {
            val candidateW = alignTo16((baseWidth * factor).roundToInt())
            val candidateH = alignTo16((baseHeight * factor).roundToInt())
            val supported = capabilities.areSizeAndRateSupported(
                candidateW,
                candidateH,
                frameRate.toDouble()
            ) || capabilities.isSizeSupported(candidateW, candidateH)

            if (supported) {
                val clampedBitRate = resolution.targetBitRateBps.coerceIn(
                    capabilities.bitrateRange.lower,
                    capabilities.bitrateRange.upper
                )
                return VideoProfile(
                    width = candidateW,
                    height = candidateH,
                    frameRate = frameRate,
                    bitRate = clampedBitRate,
                    densityDpi = densityDpi
                )
            }
        }

        throw UnsupportedResolutionException(
            "Selected resolution (${resolution.label}) is not supported by this device's H.264 encoder."
        )
    }

    private fun getDisplayMetrics(context: Context): Triple<Int, Int, Int> {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val densityDpi = context.resources.configuration.densityDpi.coerceAtLeast(160)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), densityDpi)
        } else {
            @Suppress("DEPRECATION")
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi.coerceAtLeast(160))
        }
    }

    private fun findBestAvcVideoCapabilities(): MediaCodecInfo.VideoCapabilities? {
        return try {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val avcEncoders = codecList.codecInfos.filter { info ->
                info.isEncoder && info.supportedTypes.any { type ->
                    type.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true)
                }
            }
            // Prefer hardware-accelerated H.264 encoder for battery efficiency & stability.
            val preferred = avcEncoders.firstOrNull { it.isHardwareAccelerated }
                ?: avcEncoders.firstOrNull()
            preferred
                ?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                ?.videoCapabilities
        } catch (_: Exception) {
            null
        }
    }
}
