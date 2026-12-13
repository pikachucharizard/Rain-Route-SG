package com.saini.rainroute

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * One NEA "Rain Areas" radar image (weather.gov.sg, 50 km view, updated every 5 min).
 * Converts each pixel's colour into a rain intensity level.
 */
class RadarFrame(val bitmap: Bitmap, val timeLabel: String) {

    companion object {
        // Geographic box covered by the weather.gov.sg 50 km rain-area image
        const val LAT_TOP = 1.475
        const val LAT_BOTTOM = 1.156
        const val LNG_LEFT = 103.565
        const val LNG_RIGHT = 104.13

        // NEA colour scale, lightest to heaviest (30 steps)
        private val PALETTE = intArrayOf(
            0x40FFFD, 0x3BEEEC, 0x32D0D2, 0x2CB9BD, 0x229698, 0x1C827D,
            0x1B8742, 0x229F44, 0x27B240, 0x2CC53B, 0x30D43E, 0x38EF46,
            0x3BFB49, 0x59FA61, 0xFEFB63, 0xFDFA53, 0xFDEB50, 0xFDD74A,
            0xFCC344, 0xFAB03F, 0xFAA23D, 0xFB8938, 0xFB7133, 0xF94C2D,
            0xF9282A, 0xDD1423, 0xBE0F1D, 0xB21867, 0xD028A6, 0xF93DF5
        )

        fun levelFromColor(c: Int): RainLevel {
            val a = (c ushr 24) and 0xFF
            if (a < 100) return RainLevel.NONE
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            var bestI = -1
            var bestD = Int.MAX_VALUE
            for (i in PALETTE.indices) {
                val p = PALETTE[i]
                val dr = r - ((p shr 16) and 0xFF)
                val dg = g - ((p shr 8) and 0xFF)
                val db = b - (p and 0xFF)
                val d = dr * dr + dg * dg + db * db
                if (d < bestD) {
                    bestD = d; bestI = i
                }
            }
            if (bestI < 0 || bestD > 6000) return RainLevel.NONE // not a rain colour
            return when (bestI) {
                in 0..13 -> RainLevel.LIGHT       // cyan → green
                in 14..21 -> RainLevel.MODERATE   // yellow → orange
                in 22..26 -> RainLevel.HEAVY      // orange-red → red
                else -> RainLevel.VERY_HEAVY      // purple / magenta
            }
        }
    }

    val width = bitmap.width
    val height = bitmap.height
    private val levels: Array<RainLevel>
    private val kmPerPxX: Double
    private val kmPerPxY: Double

    init {
        val px = IntArray(width * height)
        bitmap.getPixels(px, 0, width, 0, 0, width, height)
        levels = Array(px.size) { levelFromColor(px[it]) }
        kmPerPxX = (LNG_RIGHT - LNG_LEFT) * 111.32 * cos(Math.toRadians(1.32)) / width
        kmPerPxY = (LAT_TOP - LAT_BOTTOM) * 110.57 / height
    }

    fun xOf(lng: Double) = (lng - LNG_LEFT) / (LNG_RIGHT - LNG_LEFT) * width
    fun yOf(lat: Double) = (LAT_TOP - lat) / (LAT_TOP - LAT_BOTTOM) * height

    fun covers(p: LatLng) =
        p.lat in LAT_BOTTOM..LAT_TOP && p.lng in LNG_LEFT..LNG_RIGHT

    data class Scan(val maxLevel: RainLevel, val nearestKm: Double?, val nearestLevel: RainLevel)

    /** Looks at every radar pixel within [radiusKm] of [p]. */
    fun scan(p: LatLng, radiusKm: Double): Scan {
        val cx = xOf(p.lng)
        val cy = yOf(p.lat)
        val rx = ceil(radiusKm / kmPerPxX).toInt() + 1
        val ry = ceil(radiusKm / kmPerPxY).toInt() + 1
        val ix = floor(cx).toInt()
        val iy = floor(cy).toInt()
        var maxL = RainLevel.NONE
        var best = Double.MAX_VALUE
        var bestL = RainLevel.NONE
        for (y in (iy - ry)..(iy + ry)) {
            if (y < 0 || y >= height) continue
            for (x in (ix - rx)..(ix + rx)) {
                if (x < 0 || x >= width) continue
                val l = levels[y * width + x]
                if (l == RainLevel.NONE) continue
                val dx = (x + 0.5 - cx) * kmPerPxX
                val dy = (y + 0.5 - cy) * kmPerPxY
                val d = sqrt(dx * dx + dy * dy)
                if (d > radiusKm) continue
                if (l.rank > maxL.rank) maxL = l
                if (d < best) {
                    best = d; bestL = l
                }
            }
        }
        return Scan(maxL, if (best == Double.MAX_VALUE) null else best, bestL)
    }
}
