package com.saini.rainroute

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object Http {
    const val UA =
        "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36 RainRouteSG/1.0"

    fun open(url: String, followRedirects: Boolean = true): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.instanceFollowRedirects = followRedirects
        c.setRequestProperty("User-Agent", UA)
        return c
    }

    fun text(url: String): String {
        val c = open(url)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from ${URL(url).host}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun bitmap(url: String): Bitmap? {
        val c = open(url)
        try {
            if (c.responseCode != 200) return null
            val type = c.contentType ?: ""
            if (!type.startsWith("image")) return null
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            return c.inputStream.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            return null
        } finally {
            c.disconnect()
        }
    }
}

data class AreaForecast(val area: String, val point: LatLng, val forecast: String) {
    val isWet: Boolean
        get() = forecast.contains("Shower", true) || forecast.contains("Rain", true) ||
                forecast.contains("Thunder", true) || forecast.contains("Drizzle", true)
}

data class Nowcast(val validText: String, val areas: List<AreaForecast>) {
    fun nearest(p: LatLng): AreaForecast? = areas.minByOrNull { Geo.distanceKm(it.point, p) }
}

object NeaApi {
    private val SGT: TimeZone = TimeZone.getTimeZone("Asia/Singapore")
    private const val RADAR_URL =
        "https://www.weather.gov.sg/files/rainarea/50km/v2/dpsri_70km_%s0000dBR.dpsri.png"
    private const val BASE_MAP_URL =
        "https://www.weather.gov.sg/mobile/wp-content/themes/wiptheme/assets/img/base-853.png"
    private const val API = "https://api-open.data.gov.sg/v2/real-time/api/"

    @Volatile private var cachedBase: Bitmap? = null
    @Volatile private var baseTried = false

    /** Latest available radar frame (tries the last ~40 minutes, newest first). */
    fun latestRadar(): RadarFrame? {
        val cal = Calendar.getInstance(SGT)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.set(Calendar.MINUTE, cal.get(Calendar.MINUTE) / 5 * 5)
        val stampFmt = SimpleDateFormat("yyyyMMddHHmm", Locale.US).apply { timeZone = SGT }
        val labelFmt = SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = SGT }
        repeat(9) {
            val bmp = Http.bitmap(String.format(RADAR_URL, stampFmt.format(cal.time)))
            if (bmp != null) return RadarFrame(bmp, labelFmt.format(cal.time))
            cal.add(Calendar.MINUTE, -5)
        }
        return null
    }

    /** NEA base map of Singapore drawn under the radar (best effort). */
    fun baseMap(): Bitmap? {
        if (!baseTried) {
            baseTried = true
            cachedBase = Http.bitmap(BASE_MAP_URL)
        }
        return cachedBase
    }

    /** NEA 2-hour nowcast for ~47 areas. */
    fun nowcast(): Nowcast? = try {
        val data = JSONObject(Http.text(API + "two-hr-forecast")).getJSONObject("data")
        val meta = data.getJSONArray("area_metadata")
        val pts = HashMap<String, LatLng>()
        for (i in 0 until meta.length()) {
            val m = meta.getJSONObject(i)
            val loc = m.getJSONObject("label_location")
            pts[m.getString("name")] = LatLng(loc.getDouble("latitude"), loc.getDouble("longitude"))
        }
        val item = data.getJSONArray("items").getJSONObject(0)
        val valid = item.optJSONObject("valid_period")?.optString("text") ?: ""
        val fc = item.getJSONArray("forecasts")
        val list = ArrayList<AreaForecast>()
        for (i in 0 until fc.length()) {
            val f = fc.getJSONObject(i)
            val name = f.getString("area")
            val p = pts[name] ?: continue
            list.add(AreaForecast(name, p, f.getString("forecast")))
        }
        Nowcast(valid, list)
    } catch (e: Exception) {
        null
    }

    private fun textOf(v: Any?): String = when (v) {
        is JSONObject -> v.optString("text", v.optString("forecast", ""))
        null -> ""
        else -> v.toString()
    }

    data class Today(val short: String, val full: String)

    /** NEA 24-hour forecast. */
    fun today(): Today {
        val rec = JSONObject(Http.text(API + "twenty-four-hr-forecast"))
            .getJSONObject("data").getJSONArray("records").getJSONObject(0)
        val g = rec.getJSONObject("general")
        val fc = textOf(g.opt("forecast"))
        val t = g.optJSONObject("temperature")
        val h = g.optJSONObject("relativeHumidity")
        val w = g.optJSONObject("wind")
        val temp = if (t != null) "${t.optInt("low")}–${t.optInt("high")}°C" else ""
        val hum = if (h != null) "Humidity ${h.optInt("low")}–${h.optInt("high")}%" else ""
        val wind = if (w != null) {
            val s = w.optJSONObject("speed")
            "Wind ${w.optString("direction")} ${s?.optInt("low") ?: ""}–${s?.optInt("high") ?: ""} km/h"
        } else ""

        val sb = StringBuilder()
        sb.append(fc)
        if (temp.isNotEmpty()) sb.append("  ·  ").append(temp)
        val short = sb.toString()
        sb.append('\n').append(listOf(hum, wind).filter { it.isNotEmpty() }.joinToString("  ·  "))

        val periods = rec.optJSONArray("periods")
        if (periods != null) {
            for (i in 0 until periods.length()) {
                val p = periods.getJSONObject(i)
                val tp = p.optJSONObject("timePeriod")?.optString("text") ?: ""
                val regions = p.optJSONObject("regions") ?: continue
                val parts = LinkedHashMap<String, MutableList<String>>()
                for (r in listOf("north", "south", "east", "west", "central")) {
                    val txt = textOf(regions.opt(r))
                    if (txt.isNotEmpty()) parts.getOrPut(txt) { mutableListOf() }.add(r.replaceFirstChar { it.uppercase() })
                }
                sb.append("\n\n").append(tp.ifEmpty { "Period ${i + 1}" }).append(":")
                if (parts.size == 1) {
                    sb.append("\n  ").append(parts.keys.first()).append(" (all regions)")
                } else {
                    for ((txt, regs) in parts) sb.append("\n  ").append(txt).append(" — ").append(regs.joinToString(", "))
                }
            }
        }
        return Today(short, sb.toString().trim())
    }

    /** NEA 4-day outlook. */
    fun outlook(): String {
        val rec = JSONObject(Http.text(API + "four-day-outlook"))
            .getJSONObject("data").getJSONArray("records").getJSONObject(0)
        val arr = rec.getJSONArray("forecasts")
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val f = arr.getJSONObject(i)
            val fc = f.optJSONObject("forecast")
            val summary = fc?.optString("summary")?.takeIf { it.isNotEmpty() } ?: textOf(fc)
            val t = f.optJSONObject("temperature")
            val temp = if (t != null) "${t.optInt("low")}–${t.optInt("high")}°C" else ""
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(f.optString("day")).append(": ").append(summary)
            if (temp.isNotEmpty()) sb.append(" (").append(temp).append(")")
        }
        return sb.toString()
    }
}
