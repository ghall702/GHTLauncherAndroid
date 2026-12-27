package com.georgehalltuition.launcher

import android.animation.Animator
import android.animation.ObjectAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AnimationUtils
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * GHT Learn — a locked-down home screen for George Hall Tuition learning tablets.
 *
 * Shows friendly tiles for the approved apps (see [CURATED]) plus anything the GHT
 * Apps store installs, a Twinkl shortcut, and a no-PIN Wi-Fi tile. A 2x2 widget shows
 * the internet status and speed (green / amber / red). The Amazon Appstore, Silk and
 * Settings are never shown here; a grown-up reaches full settings through a PIN-gated
 * menu, opened by long-pressing the title.
 *
 * Note: a plain home-screen launcher cannot, on stock Fire OS, stop another app from
 * being opened by other means (it is not the device owner). It hides and de-clutters;
 * the device's own controls still matter for a hard lock. See README.
 */
class HomeActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var lastMbps: Double? = null
    private var speedTick = 0
    private var speedRunning = false
    private val decorAnims = ArrayList<Animator>()
    private var animatedOnce = false

    // The internet widget now lives as a tile in the grid; these point at its views
    // whenever that tile is bound and visible.
    private var statusCardView: View? = null
    private var statusStateTv: TextView? = null
    private var statusSpeedTv: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        prefs = getSharedPreferences("ght_launcher", Context.MODE_PRIVATE)

        findViewById<TextView>(R.id.header).setOnLongClickListener {
            promptPin()
            true
        }
        setupGrid()
    }

    override fun onResume() {
        super.onResume()
        setupGrid() // refresh when returning home (apps may have been installed/updated)
        startStatusUpdates()
        startDecor()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacksAndMessages(null)
        stopDecor()
    }

    // ---- Decorative animation (clouds + mascot) ----------------------------

    private fun startDecor() {
        stopDecor()
        val w = resources.displayMetrics.widthPixels.toFloat()
        drift(R.id.cloud1, -dp(150f), w + dp(40f), 42_000L)
        drift(R.id.cloud2, -dp(120f), w + dp(40f), 61_000L)
        val mascot = findViewById<View>(R.id.mascot)
        decorAnims.add(
            ObjectAnimator.ofFloat(mascot, "translationY", 0f, -dp(10f)).apply {
                duration = 1600
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
        )
    }

    private fun drift(id: Int, from: Float, to: Float, dur: Long) {
        val v = findViewById<View>(id)
        v.translationX = from
        decorAnims.add(
            ObjectAnimator.ofFloat(v, "translationX", from, to).apply {
                duration = dur
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.RESTART
                interpolator = LinearInterpolator()
                start()
            }
        )
    }

    private fun stopDecor() {
        decorAnims.forEach { it.cancel() }
        decorAnims.clear()
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    @Deprecated("Intentionally traps Back so children stay on the home screen")
    override fun onBackPressed() {
        // no-op: this is the home screen
    }

    // ---- Tiles -------------------------------------------------------------

    private fun setupGrid() {
        val tiles = buildTiles()
        val grid = findViewById<RecyclerView>(R.id.grid)
        val empty = findViewById<TextView>(R.id.empty)
        empty.visibility = if (tiles.isEmpty()) View.VISIBLE else View.GONE
        grid.layoutManager = GridLayoutManager(this, gridColumns())
        grid.adapter = TileAdapter(tiles) { card, state, speed ->
            statusCardView = card
            statusStateTv = state
            statusSpeedTv = speed
            refreshStatus(runSpeed = false) // paint from the latest known status immediately
        }
        if (!animatedOnce && tiles.isNotEmpty()) {
            grid.layoutAnimation = AnimationUtils.loadLayoutAnimation(this, R.anim.layout_tiles)
            grid.scheduleLayoutAnimation()
            animatedOnce = true
        }
    }

    private fun gridColumns(): Int =
        if (resources.configuration.screenWidthDp >= 600) 4 else 3

    data class Tile(
        val label: String,
        val icon: Drawable?,
        val kind: Int = TILE_APP,
        val run: () -> Unit
    )

    private fun buildTiles(): List<Tile> {
        val pm = packageManager
        val out = ArrayList<Tile>()
        val seen = HashSet<String>()

        // 1. Curated apps with friendly titles, in a fixed order.
        for ((pkg, title) in CURATED) {
            if (pm.getLaunchIntentForPackage(pkg) == null) continue
            val icon = appIcon(pkg) ?: continue
            out.add(Tile(title, icon) { launchApp(pkg) })
            seen.add(pkg)
        }

        // 2. Anything else the GHT Apps store installed shows up automatically,
        //    using the app's own name and icon.
        for (pkg in storeInstalledPackages()) {
            if (pkg in seen) continue
            if (pm.getLaunchIntentForPackage(pkg) == null) continue
            try {
                val ai = pm.getApplicationInfo(pkg, 0)
                out.add(Tile(pm.getApplicationLabel(ai).toString(), pm.getApplicationIcon(ai)) { launchApp(pkg) })
                seen.add(pkg)
            } catch (_: PackageManager.NameNotFoundException) {
            }
        }

        // 3. Shortcuts that are not installed apps.
        drawableRes(R.drawable.ic_twinkl)?.let {
            out.add(Tile(getString(R.string.tile_twinkl), it) { openUrl(TWINKL_URL) })
        }
        drawableRes(R.drawable.ic_wifi)?.let {
            out.add(Tile(getString(R.string.tile_wifi), it) { openWifi() })
        }

        // 4. Internet status/speed widget, as a tile. Tapping it re-checks the speed.
        out.add(Tile("", null, TILE_STATUS) {
            lastMbps = null
            refreshStatus(runSpeed = true)
        })
        return out
    }

    /** Packages whose installer is the GHT Apps store. */
    private fun storeInstalledPackages(): List<String> {
        val pm = packageManager
        val res = ArrayList<String>()
        try {
            for (pi in pm.getInstalledPackages(0)) {
                val pkg = pi.packageName ?: continue
                try {
                    @Suppress("DEPRECATION")
                    if (pm.getInstallerPackageName(pkg) == STORE_PKG) res.add(pkg)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return res
    }

    private fun appIcon(pkg: String): Drawable? = try {
        packageManager.getApplicationIcon(pkg)
    } catch (_: Exception) {
        null
    }

    private fun drawableRes(res: Int): Drawable? = ContextCompat.getDrawable(this, res)

    private fun launchApp(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            toast(getString(R.string.empty))
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun openUrl(url: String) {
        val uri = Uri.parse(url)
        // Prefer the GHT Learning Browser (whitelisted sites); fall back to any handler.
        val inBrowser = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(BROWSER_PKG)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(inBrowser); return
        } catch (_: Exception) {
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            toast("Couldn't open the link")
        }
    }

    private fun openWifi() {
        // Parents can reach Wi-Fi without the PIN; short allow-window so the lock
        // service lets the Wi-Fi screen through but re-locks the rest soon after.
        allowSettings(WIFI_ALLOW_MS)
        safeStart(Intent(Settings.ACTION_WIFI_SETTINGS))
    }

    // ---- Internet status widget -------------------------------------------

    private fun startStatusUpdates() {
        refreshStatus(runSpeed = true)
        handler.postDelayed(object : Runnable {
            override fun run() {
                speedTick++
                refreshStatus(runSpeed = speedTick % 4 == 0) // speed test ~ every 60s
                handler.postDelayed(this, STATUS_INTERVAL_MS)
            }
        }, STATUS_INTERVAL_MS)
    }

    private fun refreshStatus(runSpeed: Boolean) {
        if (!isOnline()) {
            lastMbps = null
            paintStatus(COLOR_RED, getString(R.string.status_offline), "—")
            return
        }
        paintSpeed()
        if (runSpeed && !speedRunning) {
            speedRunning = true
            io.execute {
                val mbps = measureMbps()
                runOnUiThread {
                    speedRunning = false
                    if (isOnline()) {
                        lastMbps = mbps
                        paintSpeed()
                    }
                }
            }
        }
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Paint the card from the latest known speed while online. */
    private fun paintSpeed() {
        val mbps = lastMbps
        when {
            mbps == null -> paintStatus(COLOR_GREEN, getString(R.string.status_online), getString(R.string.status_checking))
            mbps >= FAST_MBPS -> paintStatus(COLOR_GREEN, getString(R.string.status_good), fmt(mbps))
            mbps >= OK_MBPS -> paintStatus(COLOR_AMBER, getString(R.string.status_slow), fmt(mbps))
            else -> paintStatus(COLOR_RED, getString(R.string.status_slow), fmt(mbps))
        }
    }

    private fun fmt(mbps: Double): String =
        if (mbps >= 100) "${mbps.toInt()} Mbps" else "%.1f Mbps".format(mbps)

    private fun paintStatus(color: Int, state: String, speed: String) {
        val card = statusCardView ?: return // status tile not currently bound
        card.background = GradientDrawable().apply {
            cornerRadius = 30f * resources.displayMetrics.density
            setColor(color)
        }
        statusStateTv?.text = state
        statusSpeedTv?.text = speed
    }

    private fun measureMbps(): Double? = try {
        val conn = URL("$SPEED_URL$SPEED_BYTES").openConnection() as HttpURLConnection
        conn.connectTimeout = 4000
        conn.readTimeout = 8000
        conn.useCaches = false
        conn.inputStream.use { s ->
            val t0 = System.nanoTime()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                total += n
            }
            val secs = (System.nanoTime() - t0) / 1e9
            if (secs <= 0 || total <= 0) null else (total * 8.0 / 1e6) / secs
        }
    } catch (_: Exception) {
        null
    }

    // ---- Parent gate -------------------------------------------------------

    private fun promptPin() {
        val input = pinField("Parent PIN")
        AlertDialog.Builder(this)
            .setTitle("Grown-ups only")
            .setMessage("Enter the parent PIN to reach Wi-Fi and settings.")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                if (checkPin(input.text.toString())) parentMenu() else toast("Wrong PIN")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun parentMenu() {
        val items = arrayOf(
            "Wi-Fi settings",
            "All Android settings",
            "Change parent PIN",
            "Switch home launcher"
        )
        AlertDialog.Builder(this)
            .setTitle("Parent menu")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> { allowSettings(); safeStart(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                    1 -> { allowSettings(); safeStart(Intent(Settings.ACTION_SETTINGS)) }
                    2 -> changePin()
                    3 -> { allowSettings(); safeStart(Intent(Settings.ACTION_HOME_SETTINGS)) }
                }
            }
            .show()
    }

    private fun changePin() {
        val input = pinField("New PIN (4+ digits)")
        AlertDialog.Builder(this)
            .setTitle("Set a new PIN")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val p = input.text.toString()
                if (p.length >= 4) {
                    prefs.edit().putString(KEY_PIN, hash(p)).apply()
                    toast("PIN updated")
                } else toast("PIN must be at least 4 digits")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pinField(hintText: String) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        hint = hintText
    }

    private fun checkPin(entered: String): Boolean {
        val stored = prefs.getString(KEY_PIN, null) ?: hash(DEFAULT_PIN)
        return hash(entered) == stored
    }

    private fun hash(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest("$SALT$s".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** Let a grown-up into Settings for a while without the lock service bouncing them home. */
    private fun allowSettings(ms: Long = 3 * 60 * 1000L) {
        prefs.edit().putLong("allow_settings_until", System.currentTimeMillis() + ms).apply()
    }

    private fun safeStart(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            toast("That screen isn't available on this tablet")
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ---- Grid adapter ------------------------------------------------------

    private class TileAdapter(
        val items: List<Tile>,
        val onStatusBound: (card: View, state: TextView, speed: TextView) -> Unit
    ) : RecyclerView.Adapter<TileAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView? = v.findViewById(R.id.app_icon)
            val label: TextView? = v.findViewById(R.id.app_label)
        }

        override fun getItemViewType(position: Int) = items[position].kind

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val layout = if (viewType == TILE_STATUS) R.layout.item_status else R.layout.item_app
            return VH(LayoutInflater.from(parent.context).inflate(layout, parent, false))
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val t = items[position]
            if (t.kind == TILE_STATUS) {
                val card = holder.itemView
                val state = card.findViewById<TextView>(R.id.status_state)
                val speed = card.findViewById<TextView>(R.id.status_speed)
                onStatusBound(card, state, speed)
                card.setOnClickListener { t.run() }
                return
            }
            holder.icon?.setImageDrawable(t.icon)
            holder.label?.text = t.label
            // Soft pastel card, cycled across the grid.
            val ctx = holder.itemView.context
            val color = ContextCompat.getColor(ctx, PALETTE[position % PALETTE.size])
            holder.itemView.background = GradientDrawable().apply {
                cornerRadius = 30f * ctx.resources.displayMetrics.density
                setColor(color)
            }
            holder.itemView.setOnClickListener { t.run() }
        }

        override fun getItemCount() = items.size
    }

    companion object {
        /** Curated apps and the friendly name each shows, in display order. */
        val CURATED = listOf(
            "com.georgehalltuition.library" to "Library",
            "com.georgehalltuition.browser" to "Internet",
            "com.georgehalltuition.apps" to "App Store",
            "com.moodle.moodlemobile" to "Moodle",
            "com.beemdevelopment.aegis" to "MFA",
            "com.azure.authenticator" to "Authenticator"
        )

        /** Soft pastel tile colours, cycled across the grid. */
        val PALETTE = intArrayOf(
            R.color.p1, R.color.p2, R.color.p3, R.color.p4,
            R.color.p5, R.color.p6, R.color.p7, R.color.p8
        )

        const val TILE_APP = 0
        const val TILE_STATUS = 1

        private const val STORE_PKG = "com.georgehalltuition.apps"
        private const val BROWSER_PKG = "com.georgehalltuition.browser"
        private const val TWINKL_URL = "https://www.twinkl.co.uk/learn"

        private const val WIFI_ALLOW_MS = 90_000L // Wi-Fi tile: brief settings access, no PIN

        // Internet widget
        private const val STATUS_INTERVAL_MS = 15_000L
        private const val SPEED_URL = "https://speed.cloudflare.com/__down?bytes="
        private const val SPEED_BYTES = 2_500_000
        private const val FAST_MBPS = 10.0
        private const val OK_MBPS = 2.0
        private const val COLOR_GREEN = 0xFF2E9E5B.toInt()
        private const val COLOR_AMBER = 0xFFEB8C00.toInt()
        private const val COLOR_RED = 0xFFD64545.toInt()

        private const val KEY_PIN = "pin_hash"
        private const val SALT = "ght-launcher:"
        const val DEFAULT_PIN = "1974" // changeable in the parent menu; override before handing tablets out
    }
}
