package com.saini.rainroute

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.ServiceCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runs while you travel: every 5 minutes re-checks NEA radar along the route from
 * where you are now to your destination, and alerts you when the rain picture changes.
 */
class TripService : Service() {

    companion object {
        const val ACTION_START = "com.saini.rainroute.START"
        const val ACTION_STOP = "com.saini.rainroute.STOP"
        private const val INTERVAL_MS = 5 * 60_000L
        private const val MAX_TRIP_MS = 4 * 60 * 60_000L
        private const val ARRIVED_KM = 0.3

        @Volatile var running = false
            private set

        fun start(ctx: Context) {
            val i = Intent(ctx, TripService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, TripService::class.java))
        }
    }

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    @Volatile private var latest: Location? = null
    private var lastKey: String? = null
    private var startedAt = 0L
    private var loopStarted = false

    private val listener = LocationHelper.SimpleListener { l -> latest = l }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        thread = HandlerThread("rain-trip").also { it.start() }
        handler = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val dest = Prefs.destination(this)
        val n = Notifier.ongoing(this, "Watching for rain", "To ${dest?.name ?: "destination"} · checking NEA radar…")
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        try {
            ServiceCompat.startForeground(this, Notifier.ID_ONGOING, n, type)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (dest == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!loopStarted) {
            loopStarted = true
            running = true
            startedAt = System.currentTimeMillis()
            lastKey = null
            requestLocation()
            handler.post(checkTask)
        } else {
            // Destination may have changed — check again straight away
            lastKey = null
            handler.removeCallbacks(checkTask)
            handler.post(checkTask)
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun requestLocation() {
        if (!LocationHelper.hasPermission(this)) return
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 30_000L, 50f, listener, thread.looper)
            } catch (_: Exception) {
            }
        }
    }

    private val checkTask = object : Runnable {
        override fun run() {
            val dest = Prefs.destination(this@TripService)
            if (dest == null) {
                stopSelf(); return
            }
            if (System.currentTimeMillis() - startedAt > MAX_TRIP_MS) {
                Notifier.alert(this@TripService, "Rain monitoring stopped", "Trip to ${dest.name} ran over 4 hours.")
                stopSelf(); return
            }
            val loc = latest ?: LocationHelper.current(this@TripService)
            if (loc == null) {
                Notifier.updateOngoing(this@TripService, "Watching for rain", "Waiting for GPS…")
                handler.postDelayed(this, 60_000L)
                return
            }
            val here = LatLng(loc.latitude, loc.longitude)
            val time = SimpleDateFormat("h:mm a", Locale.US).format(Date())

            if (Geo.distanceKm(here, dest.point) < ARRIVED_KM) {
                try {
                    val r = RainChecker.check(dest.point, null)
                    Notifier.alert(this@TripService, "Arrived at ${dest.name}", r.destinationLine() + (r.nowcastLine()?.let { "\n$it" } ?: ""))
                } catch (_: Exception) {
                }
                Prefs.setLastStatus(this@TripService, "Arrived at ${dest.name} ($time)")
                stopSelf(); return
            }

            try {
                val r = RainChecker.check(here, dest)
                val head = r.headline()
                Notifier.updateOngoing(this@TripService, head, "To ${dest.name} · checked $time\n${r.destinationLine()}")
                Prefs.setLastStatus(this@TripService, "$time — $head")

                val key = r.stateKey
                if (key != lastKey) {
                    if (!r.isAllDry) {
                        Notifier.alert(this@TripService, head, r.alertBody())
                    } else if (lastKey != null) {
                        Notifier.alert(this@TripService, "✅ Rain cleared", "No rain on your way to ${dest.name} now.")
                    }
                    lastKey = key
                }
            } catch (e: Exception) {
                Notifier.updateOngoing(this@TripService, "Watching for rain", "Couldn't check ($time): ${e.message}")
            }
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onDestroy() {
        running = false
        loopStarted = false
        handler.removeCallbacksAndMessages(null)
        runCatching {
            (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(listener)
        }
        thread.quitSafely()
        super.onDestroy()
    }
}
