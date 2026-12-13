package com.saini.rainroute

import org.json.JSONObject

data class Route(
    val points: List<LatLng>,
    val durationMin: Double,
    val isEstimate: Boolean
) {
    val lengthKm: Double by lazy {
        var d = 0.0
        for (i in 1 until points.size) d += Geo.distanceKm(points[i - 1], points[i])
        d
    }
}

object RouteHelper {

    /** Driving route from OSRM (free, no key). Falls back to a straight line. */
    fun route(from: LatLng, to: LatLng): Route {
        val straight = Geo.distanceKm(from, to)
        if (straight < 0.2) return Route(listOf(from, to), 0.0, true)
        try {
            val url = "https://router.project-osrm.org/route/v1/driving/" +
                    "${from.lng},${from.lat};${to.lng},${to.lat}?overview=full&geometries=geojson"
            val json = JSONObject(Http.text(url))
            if (json.optString("code") == "Ok") {
                val r = json.getJSONArray("routes").getJSONObject(0)
                val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
                val pts = ArrayList<LatLng>(coords.length() + 2)
                pts.add(from)
                for (i in 0 until coords.length()) {
                    val c = coords.getJSONArray(i)
                    pts.add(LatLng(c.getDouble(1), c.getDouble(0)))
                }
                pts.add(to)
                return Route(pts, r.optDouble("duration", 0.0) / 60.0, false)
            }
        } catch (_: Exception) {
        }
        // Fallback: straight line, ~30% longer by road, ~35 km/h average
        return Route(listOf(from, to), straight * 1.3 / 35.0 * 60.0, true)
    }

    /** Points every [stepKm] along the route, with distance from start. */
    fun sample(points: List<LatLng>, stepKm: Double): List<Pair<LatLng, Double>> {
        val out = ArrayList<Pair<LatLng, Double>>()
        if (points.isEmpty()) return out
        out.add(points[0] to 0.0)
        var acc = 0.0
        var nextAt = stepKm
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val seg = Geo.distanceKm(a, b)
            if (seg <= 0.0) continue
            while (acc + seg >= nextAt) {
                val t = (nextAt - acc) / seg
                out.add(LatLng(a.lat + (b.lat - a.lat) * t, a.lng + (b.lng - a.lng) * t) to nextAt)
                nextAt += stepKm
            }
            acc += seg
        }
        out.add(points.last() to acc)
        return out
    }
}
