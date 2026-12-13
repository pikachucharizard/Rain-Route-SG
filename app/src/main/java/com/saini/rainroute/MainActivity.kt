package com.saini.rainroute

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val bg = Executors.newSingleThreadExecutor()
    private val fx = Executors.newSingleThreadExecutor()

    private lateinit var tvDest: TextView
    private lateinit var etSearch: EditText
    private lateinit var tvResult: TextView
    private lateinit var ivMap: ImageView
    private lateinit var tvMonitor: TextView
    private lateinit var tvForecast: TextView
    private lateinit var tvOutlook: TextView
    private lateinit var cbDaily: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvDest = findViewById(R.id.tvDest)
        etSearch = findViewById(R.id.etSearch)
        tvResult = findViewById(R.id.tvResult)
        ivMap = findViewById(R.id.ivMap)
        tvMonitor = findViewById(R.id.tvMonitor)
        tvForecast = findViewById(R.id.tvForecast)
        tvOutlook = findViewById(R.id.tvOutlook)
        cbDaily = findViewById(R.id.cbDaily)

        Notifier.createChannels(this)
        askPermissions()
        showDestination()

        findViewById<Button>(R.id.btnSearch).setOnClickListener { search() }
        etSearch.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false
        }
        findViewById<Button>(R.id.btnClearDest).setOnClickListener {
            Prefs.clearDestination(this)
            showDestination()
        }
        findViewById<Button>(R.id.btnCheck).setOnClickListener { runCheck() }
        findViewById<Button>(R.id.btnTrip).setOnClickListener { startTrip(openMaps = true) }
        findViewById<Button>(R.id.btnMonitor).setOnClickListener { startTrip(openMaps = false) }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            TripService.stop(this)
            tvMonitor.postDelayed({ updateMonitorText() }, 300)
        }
        findViewById<Button>(R.id.btnNea).setOnClickListener {
            openUrl("https://www.weather.gov.sg/mobile/home/#rain-areas")
        }

        cbDaily.isChecked = Prefs.dailyEnabled(this)
        cbDaily.setOnCheckedChangeListener { _, on ->
            Prefs.setDailyEnabled(this, on)
            if (on) DailyForecastWorker.schedule(this) else DailyForecastWorker.cancel(this)
        }
        if (Prefs.dailyEnabled(this)) DailyForecastWorker.schedule(this)

        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        updateMonitorText()
        loadForecast()
    }

    override fun onDestroy() {
        bg.shutdownNow()
        fx.shutdownNow()
        super.onDestroy()
    }

    // ---------- permissions ----------

    private fun askPermissions() {
        val want = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) want.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = want.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    // ---------- destination ----------

    private fun showDestination() {
        val d = Prefs.destination(this)
        tvDest.text = d?.name ?: "No destination yet (Check rain now = around you)"
    }

    private fun handleShare(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        i.action = null // don't process again on rotation
        tvDest.text = "Reading place from Google Maps…"
        bg.execute {
            val p = runCatching { PlaceResolver.fromSharedText(this, text) }.getOrNull()
            runOnUiThread {
                if (p != null) {
                    Prefs.saveDestination(this, p)
                    showDestination()
                    if (TripService.running) TripService.start(this)
                    runCheck()
                } else {
                    showDestination()
                    toast("Couldn't find that place. Try typing it instead.")
                }
            }
        }
    }

    private fun search() {
        val q = etSearch.text.toString().trim()
        if (q.isEmpty()) return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(etSearch.windowToken, 0)
        tvDest.text = "Searching…"
        bg.execute {
            val p = runCatching { PlaceResolver.search(this, q) }.getOrNull()
            runOnUiThread {
                if (p != null) {
                    Prefs.saveDestination(this, p)
                    etSearch.setText("")
                    showDestination()
                    if (TripService.running) TripService.start(this)
                    runCheck()
                } else {
                    showDestination()
                    toast("Place not found")
                }
            }
        }
    }

    // ---------- rain check ----------

    private fun runCheck() {
        if (!LocationHelper.hasPermission(this)) {
            askPermissions()
            toast("Location permission is needed")
            return
        }
        tvResult.text = "Checking NEA rain radar…"
        bg.execute {
            try {
                val loc = LocationHelper.current(this)
                    ?: throw IllegalStateException("Can't get your location. Turn on Location/GPS.")
                val from = LatLng(loc.latitude, loc.longitude)
                val report = RainChecker.check(from, Prefs.destination(this))
                val map = runCatching { MapRenderer.render(report, NeaApi.baseMap()) }.getOrNull()
                runOnUiThread {
                    tvResult.text = report.details()
                    if (map != null) ivMap.setImageBitmap(map)
                }
            } catch (e: Exception) {
                runOnUiThread { tvResult.text = "⚠️ ${e.message ?: e.javaClass.simpleName}" }
            }
        }
    }

    private fun startTrip(openMaps: Boolean) {
        val d = Prefs.destination(this)
        if (d == null) {
            toast("Set a destination first")
            return
        }
        if (!LocationHelper.hasPermission(this)) {
            askPermissions()
            toast("Location permission is needed")
            return
        }
        TripService.start(this)
        tvMonitor.text = "Monitoring rain to ${d.name} (checks every 5 min)"
        if (openMaps) {
            val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${d.point.lat},${d.point.lng}"))
                .setPackage("com.google.android.apps.maps")
            try {
                startActivity(nav)
            } catch (_: ActivityNotFoundException) {
                openUrl("https://www.google.com/maps/dir/?api=1&destination=${d.point.lat},${d.point.lng}")
            }
        }
    }

    private fun updateMonitorText() {
        val d = Prefs.destination(this)
        tvMonitor.text = if (TripService.running && d != null) {
            "Monitoring rain to ${d.name}" + (Prefs.lastStatus(this)?.let { "\nLast: $it" } ?: "")
        } else "Not monitoring"
    }

    // ---------- forecast ----------

    private fun loadForecast() {
        fx.execute {
            val today = runCatching { NeaApi.today() }
            val outlook = runCatching { NeaApi.outlook() }
            runOnUiThread {
                tvForecast.text = today.getOrNull()?.full ?: "Couldn't load forecast (${today.exceptionOrNull()?.message})"
                tvOutlook.text = outlook.getOrNull() ?: "Couldn't load outlook"
            }
        }
    }

    // ---------- utils ----------

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            toast("No browser found")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
