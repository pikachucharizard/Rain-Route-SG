package com.saini.rainroute

import android.content.Context
import android.location.Geocoder
import org.json.JSONArray
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/** Turns a Google Maps share (or typed text) into a place with coordinates. */
object PlaceResolver {

    private val RE_URL = Regex("""https?://\S+""")
    private val RE_3D4D = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""")
    private val RE_AT = Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""")
    private val RE_Q = Regex("""[?&](?:q|ll|query|daddr|destination|center)=(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)""")
    private val RE_PLACE_NAME = Regex("""/maps/place/([^/@?]+)""")
    private val RE_Q_TEXT = Regex("""[?&]q=([^&]+)""")

    fun fromSharedText(ctx: Context, shared: String): Place? {
        val url = RE_URL.find(shared)?.value
        var name = shared.replace(RE_URL, "").lines().map { it.trim() }
            .firstOrNull { it.isNotEmpty() } ?: ""

        if (url != null) {
            val hops = followRedirects(url)
            for (h in hops) {
                val dec = decode(h)
                if (name.isEmpty()) {
                    RE_PLACE_NAME.find(dec)?.let { name = it.groupValues[1].replace('+', ' ') }
                }
                parseCoords(dec)?.let { return Place(name.ifEmpty { "Destination" }, it) }
            }
            // Coordinates not in the URL: try the page itself
            val last = hops.lastOrNull()
            if (last != null) {
                try {
                    val body = Http.text(last)
                    val p = RE_3D4D.find(body)?.let { toLatLng(it) }
                    if (p != null && inSingapore(p)) return Place(name.ifEmpty { "Destination" }, p)
                } catch (_: Exception) {
                }
                if (name.isEmpty()) {
                    RE_Q_TEXT.find(decode(last))?.let { name = it.groupValues[1].replace('+', ' ') }
                }
            }
        }
        if (name.isEmpty()) name = shared.trim().take(120)
        return search(ctx, name)
    }

    /** Typed place name / address / postal code → coordinates. */
    fun search(ctx: Context, query: String): Place? {
        val q = query.trim()
        if (q.isEmpty()) return null
        parseCoords(q)?.let { return Place(q, it) }
        Regex("""^(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)$""").find(q)?.let {
            return Place("Pinned location", toLatLng(it))
        }
        geocodeAndroid(ctx, q)?.let { return it }
        return geocodeOsm(q)
    }

    @Suppress("DEPRECATION")
    private fun geocodeAndroid(ctx: Context, q: String): Place? {
        if (!Geocoder.isPresent()) return null
        return try {
            val g = Geocoder(ctx, Locale.ENGLISH)
            val res = g.getFromLocationName(q, 1, 1.15, 103.55, 1.48, 104.1)
                ?.takeIf { it.isNotEmpty() }
                ?: g.getFromLocationName("$q, Singapore", 1)
            val a = res?.firstOrNull() ?: return null
            val label = a.featureName?.takeIf { it.isNotBlank() && !it.all { c -> c.isDigit() } } ?: q
            Place(label, LatLng(a.latitude, a.longitude))
        } catch (_: Exception) {
            null
        }
    }

    private fun geocodeOsm(q: String): Place? = try {
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=sg&q=" +
                URLEncoder.encode(q, "UTF-8")
        val arr = JSONArray(Http.text(url))
        if (arr.length() == 0) null else {
            val o = arr.getJSONObject(0)
            Place(q, LatLng(o.getString("lat").toDouble(), o.getString("lon").toDouble()))
        }
    } catch (_: Exception) {
        null
    }

    private fun followRedirects(start: String): List<String> {
        val hops = ArrayList<String>()
        var current = start
        hops.add(current)
        repeat(8) {
            try {
                val c = Http.open(current, followRedirects = false)
                val code = c.responseCode
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (code in 300..399 && loc != null) {
                    current = URL(URL(current), loc).toString()
                    hops.add(current)
                } else return hops
            } catch (_: Exception) {
                return hops
            }
        }
        return hops
    }

    private fun parseCoords(s: String): LatLng? {
        RE_3D4D.find(s)?.let { return toLatLng(it) }
        RE_Q.find(s)?.let { return toLatLng(it) }
        RE_AT.find(s)?.let { return toLatLng(it) }
        return null
    }

    private fun toLatLng(m: MatchResult) =
        LatLng(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())

    private fun inSingapore(p: LatLng) = p.lat in 1.1..1.5 && p.lng in 103.5..104.2

    private fun decode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        s
    }
}
