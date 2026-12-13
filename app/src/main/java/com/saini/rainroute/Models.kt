package com.saini.rainroute

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLng(val lat: Double, val lng: Double)

data class Place(val name: String, val point: LatLng)

enum class RainLevel(val label: String, val rank: Int) {
    NONE("No rain", 0),
    LIGHT("Light rain", 1),
    MODERATE("Moderate rain", 2),
    HEAVY("Heavy rain", 3),
    VERY_HEAVY("Very heavy rain", 4);

    fun atLeast(other: RainLevel) = rank >= other.rank

    companion object {
        fun max(a: RainLevel, b: RainLevel) = if (a.rank >= b.rank) a else b
    }
}

object Geo {
    fun distanceKm(a: LatLng, b: LatLng): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) *
                sin(dLng / 2) * sin(dLng / 2)
        return 2 * r * asin(sqrt(h))
    }

    fun fmtKm(km: Double): String =
        if (km < 1.0) "${(km * 1000 / 50).roundToInt() * 50} m"
        else String.format(java.util.Locale.US, "%.1f km", km)
}
