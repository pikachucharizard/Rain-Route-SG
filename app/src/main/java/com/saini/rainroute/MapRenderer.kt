package com.saini.rainroute

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect

/** Draws NEA base map + rain radar + your route into one picture. */
object MapRenderer {

    fun render(r: TripReport, base: Bitmap?): Bitmap {
        val frame = r.frame
        val outW = 1000
        val outH = (outW.toDouble() * frame.height / frame.width).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.rgb(28, 40, 51))
        val dst = Rect(0, 0, outW, outH)

        if (base != null) {
            c.drawBitmap(base, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val radarPaint = Paint().apply { alpha = 210; isFilterBitmap = false }
        c.drawBitmap(frame.bitmap, null, dst, radarPaint)

        val sx = outW.toDouble() / frame.width
        val sy = outH.toDouble() / frame.height
        fun px(p: LatLng) = (frame.xOf(p.lng) * sx).toFloat()
        fun py(p: LatLng) = (frame.yOf(p.lat) * sy).toFloat()

        if (!r.hereOnly && r.route.points.size >= 2) {
            val path = Path()
            r.route.points.forEachIndexed { i, p ->
                if (i == 0) path.moveTo(px(p), py(p)) else path.lineTo(px(p), py(p))
            }
            val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 11f; color = Color.argb(200, 0, 0, 0)
                strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
            }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 6f; color = Color.WHITE
                strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
            }
            c.drawPath(path, outline)
            c.drawPath(path, line)
        }

        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val green = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(46, 204, 64) }
        val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(231, 76, 60) }
        c.drawCircle(px(r.from), py(r.from), 15f, ring)
        c.drawCircle(px(r.from), py(r.from), 11f, green)
        if (!r.hereOnly) {
            c.drawCircle(px(r.dest), py(r.dest), 15f, ring)
            c.drawCircle(px(r.dest), py(r.dest), 11f, red)
        }

        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 30f; setShadowLayer(4f, 0f, 0f, Color.BLACK)
        }
        c.drawText("NEA radar ${r.radarTime}", 16f, outH - 18f, txt)
        return out
    }
}
