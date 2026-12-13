package com.saini.rainroute

import java.io.IOException
import kotlin.math.roundToInt

data class TripReport(
    val destName: String,
    val hereOnly: Boolean,
    val radarTime: String,
    val route: Route,
    val from: LatLng,
    val dest: LatLng,
    val frame: RadarFrame,
    val outsideCoverage: Boolean,
    // Along the route
    val routeMax: RainLevel,
    val firstRainKm: Double?,
    val wetKm: Double,
    // Rain close to the route but not on it yet
    val nearKm: Double?,
    val nearLevel: RainLevel,
    // At the destination
    val destLevel: RainLevel,
    val destNearKm: Double?,
    val destNearLevel: RainLevel,
    val destArea: String?,
    val destNowcast: String?,
    val destNowcastWet: Boolean,
    val nowcastValid: String?
) {
    private fun minutesTo(km: Double): Int {
        val len = route.lengthKm
        if (len <= 0.0 || route.durationMin <= 0.0) return 0
        return (route.durationMin * km / len).roundToInt()
    }

    val isAllDry: Boolean
        get() = routeMax == RainLevel.NONE && destLevel == RainLevel.NONE &&
                nearKm == null && !destNowcastWet

    /** Changes only when the situation meaningfully changes (used to avoid spam). */
    val stateKey: String
        get() = "${routeMax.name}|${destLevel.name}|${nearKm != null}|$destNowcastWet"

    fun headline(): String {
        val first = firstRainKm
        val near = nearKm
        return when {
            outsideCoverage -> "Outside NEA radar coverage"
            hereOnly && destLevel != RainLevel.NONE -> "☔ ${destLevel.label} at your location"
            hereOnly && destNearKm != null -> "🌦 ${destNearLevel.label} ${Geo.fmtKm(destNearKm)} from you"
            hereOnly -> "✅ No rain around you"
            routeMax != RainLevel.NONE && first != null && first < 0.5 ->
                "☔ ${routeMax.label} where you are now"
            routeMax != RainLevel.NONE && first != null ->
                "☔ ${routeMax.label} ahead in ${Geo.fmtKm(first)} (~${minutesTo(first)} min)"
            near != null -> "🌦 ${nearLevel.label} ${Geo.fmtKm(near)} from your route"
            destNowcastWet -> "🌦 Dry now · NEA expects ${destNowcast?.lowercase()} at $destArea"
            else -> "✅ No rain on your way right now"
        }
    }

    fun destinationLine(): String {
        val where = if (hereOnly) "Your location" else "At $destName"
        val now = when {
            destLevel != RainLevel.NONE -> destLevel.label
            destNearKm != null -> "Dry · ${destNearLevel.label.lowercase()} ${Geo.fmtKm(destNearKm)} away"
            else -> "Dry"
        }
        return "$where: $now"
    }

    fun nowcastLine(): String? =
        if (destNowcast == null) null
        else "NEA 2-hr forecast ($destArea${if (nowcastValid.isNullOrEmpty()) "" else ", $nowcastValid"}): $destNowcast"

    /** Short text for notifications. */
    fun alertBody(): String = listOfNotNull(
        if (!hereOnly && routeMax != RainLevel.NONE)
            "${Geo.fmtKm(wetKm)} of your route is wet (heaviest: ${routeMax.label.lowercase()})" else null,
        destinationLine(),
        nowcastLine()
    ).joinToString("\n")

    fun details(): String {
        val sb = StringBuilder()
        sb.append(headline()).append("\n\n")
        if (!hereOnly) {
            sb.append("Route: ").append(Geo.fmtKm(route.lengthKm))
            if (route.durationMin > 0) sb.append(" · ~").append(route.durationMin.roundToInt()).append(" min drive")
            if (route.isEstimate) sb.append(" (straight-line estimate)")
            sb.append('\n')
            if (routeMax != RainLevel.NONE) {
                sb.append("Rain on route: ").append(Geo.fmtKm(wetKm)).append(" wet, heaviest ")
                    .append(routeMax.label.lowercase()).append('\n')
            } else {
                sb.append("Rain on route: none\n")
            }
        }
        sb.append(destinationLine()).append('\n')
        nowcastLine()?.let { sb.append(it).append('\n') }
        sb.append("\nRadar: NEA rain areas, ").append(radarTime)
        return sb.toString()
    }
}

object RainChecker {
    private const val STEP_KM = 0.4
    private const val ON_ROUTE_KM = 0.6
    private const val NEAR_ROUTE_KM = 3.0
    private const val DEST_KM = 1.0
    private const val DEST_NEAR_KM = 5.0

    /** Blocking. [dest] = null checks around your current location only. */
    fun check(from: LatLng, dest: Place?): TripReport {
        val frame = NeaApi.latestRadar() ?: throw IOException("NEA rain radar is not reachable right now")
        val hereOnly = dest == null
        val target = dest?.point ?: from
        val route = if (hereOnly) Route(listOf(from), 0.0, true) else RouteHelper.route(from, target)

        var routeMax = RainLevel.NONE
        var firstRain: Double? = null
        var wetSamples = 0
        var nearKm: Double? = null
        var nearLevel = RainLevel.NONE

        if (!hereOnly) {
            for ((p, km) in RouteHelper.sample(route.points, STEP_KM)) {
                if (!frame.covers(p)) continue
                val s = frame.scan(p, NEAR_ROUTE_KM)
                val d = s.nearestKm ?: continue
                if (d <= ON_ROUTE_KM) {
                    val onRoute = frame.scan(p, ON_ROUTE_KM).maxLevel
                    routeMax = RainLevel.max(routeMax, onRoute)
                    if (firstRain == null) firstRain = km
                    wetSamples++
                } else {
                    val beyond = d - ON_ROUTE_KM
                    val cur = nearKm
                    if (cur == null || beyond < cur) {
                        nearKm = beyond
                        nearLevel = s.nearestLevel
                    }
                }
            }
            if (routeMax != RainLevel.NONE) {
                nearKm = null // already raining on the route; "nearby" is irrelevant
                nearLevel = RainLevel.NONE
            }
        }

        val dScan = frame.scan(target, DEST_KM)
        val dNear = if (dScan.maxLevel == RainLevel.NONE) frame.scan(target, DEST_NEAR_KM) else null

        val nc = NeaApi.nowcast()
        val area = nc?.nearest(target)

        return TripReport(
            destName = dest?.name ?: "your location",
            hereOnly = hereOnly,
            radarTime = frame.timeLabel,
            route = route,
            from = from,
            dest = target,
            frame = frame,
            outsideCoverage = !frame.covers(target) && !frame.covers(from),
            routeMax = routeMax,
            firstRainKm = firstRain,
            wetKm = wetSamples * STEP_KM,
            nearKm = nearKm,
            nearLevel = nearLevel,
            destLevel = dScan.maxLevel,
            destNearKm = dNear?.nearestKm,
            destNearLevel = dNear?.nearestLevel ?: RainLevel.NONE,
            destArea = area?.area,
            destNowcast = area?.forecast,
            destNowcastWet = area?.isWet ?: false,
            nowcastValid = nc?.validText
        )
    }
}
