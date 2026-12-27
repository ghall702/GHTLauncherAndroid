package com.georgehalltuition.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Keeps a learner inside the approved apps on stock Fire OS, where a plain launcher
 * cannot be made the default home and the Amazon Appstore cannot be removed.
 *
 * When a blocked app comes to the foreground it is immediately replaced by the GHT
 * Learn home screen:
 *  - the Fire launcher — so our launcher is the effective home;
 *  - the Amazon Appstore — so it can't be browsed or used to install apps;
 *  - Android Settings — unless a grown-up has just unlocked them from the parent menu.
 *
 * This is a soft lock: it can be turned off from Android's Accessibility settings, which
 * is why Settings itself is gated. For a hard lock you need device-owner mode or a custom
 * ROM (neither is available on stock Fire OS here).
 */
class LockService : AccessibilityService() {

    private val blockedAlways = setOf(
        "com.amazon.venezia",            // Amazon Appstore
        "com.amazon.firelauncher",       // Fire home -> force our launcher instead
        "com.amazon.kindle.otter.oobe"   // Registration / "web search" funnel -> dead-ends in sign-up
    )
    private val settingsPkgs = setOf(
        "com.android.settings"
    )

    private var lastBounce = 0L
    private val handler = Handler(Looper.getMainLooper())

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
            }
            else -> return
        }
        val pkg = topAppPackage() ?: event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val block = when {
            pkg in blockedAlways -> true
            pkg in settingsPkgs -> !parentAllowed()
            else -> false
        }
        if (block) goHome()
    }

    override fun onInterrupt() {}

    /** The package of the active application window (ignores status bar, IME, dialogs). */
    private fun topAppPackage(): String? {
        val wins = windows ?: return null
        var pkg: String? = null
        for (w in wins) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (w.isActive || w.isFocused) {
                val root = w.root ?: continue
                pkg = root.packageName?.toString()
                root.recycle()
                if (pkg != null) break
            }
        }
        return pkg
    }

    private fun parentAllowed(): Boolean {
        val prefs = getSharedPreferences("ght_launcher", Context.MODE_PRIVATE)
        return System.currentTimeMillis() < prefs.getLong("allow_settings_until", 0L)
    }

    private fun goHome() {
        val now = System.currentTimeMillis()
        if (now - lastBounce < 150) return // debounce bursts of window events
        lastBounce = now
        // The Fire launcher is itself a home app, so a single start can lose the race
        // to it. Re-assert our home a couple of times so we reliably end up on top.
        bringHome()
        handler.postDelayed({ bringHome() }, 400)
    }

    private fun bringHome() {
        val i = Intent(this, HomeActivity::class.java)
        // CLEAR_TASK forces our task fully to the front, which beats the registered
        // default home (Fire launcher) sitting in the special home task.
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(i)
    }
}
