package com.georgehalltuition.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.security.MessageDigest

/**
 * GHT Learn — a locked-down home screen for George Hall Tuition learning tablets.
 *
 * Shows only the approved apps (see [ALLOW_LIST]) as big, friendly tiles. The Amazon
 * Appstore, Silk and Settings are never shown here. A grown-up reaches Wi-Fi and the
 * full settings through a PIN-gated menu, opened by long-pressing the title.
 *
 * Note: a plain home-screen launcher cannot, on stock Fire OS, stop another app from
 * being opened by other means (it is not the device owner). It hides and de-clutters;
 * the device's own controls still matter for a hard lock. See README.
 */
class HomeActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        prefs = getSharedPreferences("ght_launcher", Context.MODE_PRIVATE)

        findViewById<TextView>(R.id.header).setOnLongClickListener {
            promptPin()
            true
        }
        findViewById<android.widget.Button>(R.id.wifi_btn).setOnClickListener {
            // Parents can reach Wi-Fi without the PIN; short allow-window so the lock
            // service lets the Wi-Fi screen through but re-locks the rest soon after.
            allowSettings(WIFI_ALLOW_MS)
            safeStart(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        setupGrid()
    }

    override fun onResume() {
        super.onResume()
        setupGrid() // refresh when returning home (apps may have been installed/updated)
    }

    @Deprecated("Intentionally traps Back so children stay on the home screen")
    override fun onBackPressed() {
        // no-op: this is the home screen
    }

    private fun setupGrid() {
        val apps = loadApps()
        val grid = findViewById<RecyclerView>(R.id.grid)
        val empty = findViewById<TextView>(R.id.empty)
        empty.visibility = if (apps.isEmpty()) View.VISIBLE else View.GONE
        grid.layoutManager = GridLayoutManager(this, gridColumns())
        grid.adapter = AppAdapter(apps) { launchApp(it) }
    }

    private fun gridColumns(): Int =
        if (resources.configuration.screenWidthDp >= 600) 4 else 3

    data class AppEntry(val pkg: String, val label: String, val icon: Drawable)

    private fun loadApps(): List<AppEntry> {
        val pm = packageManager
        val out = ArrayList<AppEntry>()
        for (pkg in ALLOW_LIST) {
            pm.getLaunchIntentForPackage(pkg) ?: continue // skip if not installed / no launcher
            try {
                val ai = pm.getApplicationInfo(pkg, 0)
                out.add(AppEntry(pkg, pm.getApplicationLabel(ai).toString(), pm.getApplicationIcon(ai)))
            } catch (_: PackageManager.NameNotFoundException) {
            }
        }
        return out
    }

    private fun launchApp(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            toast(getString(R.string.empty))
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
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

    private class AppAdapter(
        val items: List<AppEntry>,
        val onClick: (String) -> Unit
    ) : RecyclerView.Adapter<AppAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.app_icon)
            val label: TextView = v.findViewById(R.id.app_label)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val a = items[position]
            holder.icon.setImageDrawable(a.icon)
            holder.label.text = a.label
            holder.itemView.setOnClickListener { onClick(a.pkg) }
        }

        override fun getItemCount() = items.size
    }

    companion object {
        /** The only apps a learner sees. Add package IDs here to approve more apps. */
        val ALLOW_LIST = listOf(
            "com.georgehalltuition.library",   // George Hall Library
            "com.georgehalltuition.browser",   // GHT Learning Browser (shown once a 32-bit build is installed)
            "com.georgehalltuition.apps",      // GHT Apps store
            "com.moodle.moodlemobile",         // Moodle
            "com.beemdevelopment.aegis"        // Aegis (sign-in codes)
        )

        private const val WIFI_ALLOW_MS = 90_000L // Wi-Fi button: brief settings access, no PIN
        private const val KEY_PIN = "pin_hash"
        private const val SALT = "ght-launcher:"
        const val DEFAULT_PIN = "1974" // changeable in the parent menu; override before handing tablets out
    }
}
