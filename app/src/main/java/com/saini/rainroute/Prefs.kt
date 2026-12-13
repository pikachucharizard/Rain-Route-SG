package com.saini.rainroute

import android.content.Context

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("rainroute", Context.MODE_PRIVATE)

    fun saveDestination(ctx: Context, p: Place) {
        sp(ctx).edit()
            .putString("dest_name", p.name)
            .putString("dest_lat", p.point.lat.toString())
            .putString("dest_lng", p.point.lng.toString())
            .apply()
    }

    fun clearDestination(ctx: Context) {
        sp(ctx).edit().remove("dest_name").remove("dest_lat").remove("dest_lng").apply()
    }

    fun destination(ctx: Context): Place? {
        val s = sp(ctx)
        val name = s.getString("dest_name", null) ?: return null
        val lat = s.getString("dest_lat", null)?.toDoubleOrNull() ?: return null
        val lng = s.getString("dest_lng", null)?.toDoubleOrNull() ?: return null
        return Place(name, LatLng(lat, lng))
    }

    fun dailyEnabled(ctx: Context) = sp(ctx).getBoolean("daily", true)
    fun setDailyEnabled(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("daily", on).apply()

    fun lastStatus(ctx: Context): String? = sp(ctx).getString("last_status", null)
    fun setLastStatus(ctx: Context, s: String?) = sp(ctx).edit().putString("last_status", s).apply()
}
