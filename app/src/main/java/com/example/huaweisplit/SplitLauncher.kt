package com.example.huaweisplit

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.WindowManager

/**
 * Starts two apps in Huawei's own split (windowing modes 100/101), no adb.
 *
 * Ratio 33 (Huawei's own 1/3 | 2/3) passes no launch bounds: both windows sit exactly on
 * Huawei's divider. 50 and 67 pass launch bounds; the windows take that size, but Huawei's
 * 2px system divider stays at x=640 over the left app (cannot be moved or hidden). Launch
 * bounds only apply to an app that starts a new task; an app already running keeps Huawei's
 * own 1/3 | 2/3 when it is moved into the split.
 */
object SplitLauncher {
    data class App(val label: String, val component: String, val icon: Drawable)

    const val RATIO_HUAWEI = 33
    const val RATIO_DEFAULT = 50
    val RATIOS = listOf(RATIO_HUAWEI, 50, 67)

    private const val TAG = "HuaweiSplit"
    private const val MODE_PRIMARY = 100
    private const val MODE_SECONDARY = 101
    private const val PAIR_DELAY_MS = 700L
    // ActivityOptions.setLaunchWindowingMode is a blocked test-api on the car; this raw key works.
    private const val KEY_WINDOWING_MODE = "android.activity.windowingMode"

    fun launchableApps(context: Context): List<App> {
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(query, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map {
                App(
                    label = it.loadLabel(pm).toString(),
                    component = "${it.activityInfo.packageName}/${it.activityInfo.name}",
                    icon = it.loadIcon(pm),
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    /** Launches the pair and remembers it as the last one, for ⇄ and the ratio buttons. */
    fun launchPair(context: Context, left: String, leftLabel: String, right: String, rightLabel: String): Boolean {
        val prefs = Prefs(context)
        prefs.setLeft(left, leftLabel)
        prefs.setRight(right, rightLabel)
        return launch(context, left, right, prefs.ratio)
    }

    /** ⇄: relaunches the last pair with the apps swapped (right app goes left) and remembers the new order. */
    fun swapLast(context: Context): Boolean {
        val prefs = Prefs(context)
        val left = prefs.leftComponent ?: return false
        val right = prefs.rightComponent ?: return false
        return launchPair(context, right, prefs.rightLabel.orEmpty(), left, prefs.leftLabel.orEmpty())
    }

    /** Relaunches the last pair as it is (after a ratio change). */
    fun relaunchLast(context: Context): Boolean {
        val prefs = Prefs(context)
        val left = prefs.leftComponent ?: return false
        val right = prefs.rightComponent ?: return false
        return launch(context, left, right, prefs.ratio)
    }

    private fun startPair(context: Context, left: String, right: String, ratio: Int): Boolean {
        val (lb, rb) = boundsFor(context, ratio)
        return start(context, left, MODE_PRIMARY, lb) && start(context, right, MODE_SECONDARY, rb)
    }

    private fun boundsFor(context: Context, ratio: Int): Pair<Rect?, Rect?> {
        if (ratio == RATIO_HUAWEI) return null to null
        val screen = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val splitX = screen.width() * ratio / 100
        return Rect(0, 0, splitX, screen.height()) to Rect(splitX, 0, screen.width(), screen.height())
    }

    /**
     * Both starts must happen in the same call: once the first app covers our window an
     * activity is "background" and Android aborts further starts (the overlay service is
     * exempt because it holds SYSTEM_ALERT_WINDOW).
     */
    fun launch(context: Context, left: String, right: String, ratio: Int = Prefs(context).ratio): Boolean {
        val app = context.applicationContext
        goHome(app)
        // The overlay window lets us start activities from the background, so we can wait for Huawei.
        if (!Settings.canDrawOverlays(app)) return startPair(app, left, right, ratio)
        Handler(Looper.getMainLooper()).postDelayed({ startPair(app, left, right, ratio) }, PAIR_DELAY_MS)
        return true
    }

    /**
     * Sends whatever is on screen to the background first. Measured on the car from the app
     * (2026-12-20): a task that is already on screen only gets the intent ("delivered to top-most
     * instance") and keeps its place; a task in the background is brought to front in the
     * requested mode. Huawei dissolves an open pair only some time after Home, so the pair is
     * started [PAIR_DELAY_MS] later: then the same tasks swap sides with no new copies, also
     * singleTask apps (Telegram). Starts right after Home left the windows where they were.
     */
    private fun goHome(context: Context) {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(home) }.onFailure { Log.w(TAG, "home failed", it) }
    }

    private fun start(context: Context, component: String, mode: Int, bounds: Rect?): Boolean {
        // No MULTIPLE_TASK: a running app keeps its one task (state, route) instead of piling up copies.
        val intent = Intent().apply {
            this.component = ComponentName.unflattenFromString(component)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val basic = ActivityOptions.makeBasic()
        if (bounds != null) basic.setLaunchBounds(bounds)
        val options = basic.toBundle().apply { putInt(KEY_WINDOWING_MODE, mode) }
        return runCatching { context.startActivity(intent, options) }
            .onSuccess { Log.i(TAG, "started $component mode=$mode bounds=$bounds") }
            .onFailure { Log.w(TAG, "failed $component mode=$mode", it) }
            .isSuccess
    }
}
