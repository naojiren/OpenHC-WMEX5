package io.github.gcbond.openhc.projection

import android.app.Activity
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import io.github.gcbond.openhc.core.session.NavigationGuidance
import io.github.gcbond.openhc.core.session.NavigationInputStatus
import io.github.gcbond.openhc.platform.log.Log
import io.github.gcbond.openhc.settings.AppSettings
import io.github.gcbond.openhc.startup.BootStart
import io.github.gcbond.openhc.R

/** Displays a navigation card on the EX5 instrument screen. Main thread only. */
internal class WmCluster(private val activity: Activity, private val settings: AppSettings) : DisplayManager.DisplayListener {
    data class Target(val id: Int, val name: String, val width: Int, val height: Int) {
        val key get() = "$id/$name"
        val label get() = "$name · #$id · ${width}×${height}"
    }

    private val manager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val prefs = activity.getSharedPreferences("wm-ex5-cluster", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var started = false
    private var window: ClusterWindow? = null
    private var lastUpdate: NavigationGuidance? = null
    private var guidance: NavigationGuidance? = null
    private var preview: NavigationGuidance? = null
    private var missingDisplayNoted = false
    private var reportedDisplays: List<Target>? = null
    private var failedWindow: Pair<Target, Boolean>? = null
    private val expire = Runnable {
        guidance = null
        refresh()
    }
    private val endPreview = Runnable { preview = null; refresh() }

    var enabled by mutableStateOf(settings.clusterNavigation)
        private set
    var selection by mutableStateOf(prefs.getString("target", null))
        private set
    var targets by mutableStateOf<List<Target>>(emptyList())
        private set
    var inputStatus by mutableStateOf<NavigationInputStatus?>(null)
        private set

    fun start() {
        if (started) return
        started = true
        manager.registerDisplayListener(this, main)
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        manager.unregisterDisplayListener(this)
        main.removeCallbacks(endPreview)
        preview = null
        failedWindow = null
        hide()
    }

    fun changeEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value
        settings.clusterNavigation = value
        failedWindow = null
        refresh()
    }

    fun select(key: String?) {
        if (selection == key) return
        selection = key
        prefs.edit { putString("target", key) }
        failedWindow = null
        refresh()
    }

    fun showPreview() {
        preview = NavigationGuidance(300, activity.getString(R.string.wm_cluster_sample), 3, null, listOf(10, 13))
        main.removeCallbacks(endPreview)
        main.postDelayed(endPreview, 8_000L)
        failedWindow = null
        refresh()
    }

    fun showNavigation(update: NavigationGuidance?, status: NavigationInputStatus?) {
        inputStatus = status
        // Compose may deliver the same state again. Only a fresh phone packet extends its lifetime.
        if (lastUpdate === update) return
        lastUpdate = update
        guidance = update
        main.removeCallbacks(expire)
        if (update != null) {
            main.removeCallbacks(endPreview)
            preview = null
            main.postDelayed(expire, 15_000L)
        }
        refresh()
    }

    override fun onDisplayAdded(displayId: Int) = displayChanged()
    override fun onDisplayChanged(displayId: Int) = displayChanged()
    override fun onDisplayRemoved(displayId: Int) = displayChanged()

    private fun displayChanged() {
        failedWindow = null
        refresh()
    }

    @Suppress("DEPRECATION")
    private fun refresh() {
        if (!started) return
        val displays = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .filter { it.isValid && it.displayId != Display.DEFAULT_DISPLAY }
            .mapNotNull { display ->
                val size = Point().also(display::getRealSize)
                if (size.x < 8 || size.y < 8) null
                else Target(display.displayId, display.name, size.x, size.y) to display
            }
        targets = displays.map { it.first }
        if (reportedDisplays != targets) {
            reportedDisplays = targets
            Log.i(TAG, "安卓仪表副屏：${targets.joinToString { it.label }.ifEmpty { "无" }}")
        }
        val selected = selection
        val target = if (selected == null) {
            // The EX5 instrument port is a 1920×480 HDMI presentation display.
            val instruments = displays.filter { it.first.width == 1920 && it.first.height == 480 }
            instruments.firstOrNull { it.first.name.contains("HDMI", ignoreCase = true) }
                ?: instruments.firstOrNull { it.first.id == 1 }
                ?: instruments.singleOrNull()
                ?: displays.singleOrNull()
        } else {
            displays.firstOrNull { it.first.key == selected }
                ?: displays.singleOrNull { it.first.name == selected.substringAfter('/') }
        }
        val currentGuidance = guidance?.takeIf { enabled } ?: preview
        val missingDisplay = target == null && currentGuidance != null
        if (missingDisplay && !missingDisplayNoted) {
            Log.w(TAG, "已收到仪表导航数据，但找不到所选副屏（可用副屏数：${displays.size}）")
        }
        missingDisplayNoted = missingDisplay
        if (target == null || currentGuidance == null) {
            hide()
            return
        }
        val (spec, display) = target
        val alertLayer = Build.VERSION.SDK_INT == Build.VERSION_CODES.M && BootStart.canDrawOverlays(activity)
        val current = window
        if (current?.target == spec && current.requestedAlertLayer == alertLayer && current.isShowing) {
            if (!current.update(currentGuidance)) hide()
            return
        }
        hide()
        val key = spec to alertLayer
        if (failedWindow == key) return
        val layers = if (alertLayer) listOf(true, false) else listOf(false)
        for (useAlertLayer in layers) {
            val next = ClusterWindow(activity, display, spec, alertLayer, useAlertLayer)
            if (!next.update(currentGuidance)) return
            next.setOnDismissListener { if (window === next) window = null }
            try {
                next.show()
                window = next
                Log.i(TAG, "仪表卡片已显示在 ${spec.label}，窗口类型 ${next.window?.attributes?.type}")
                return
            } catch (e: WindowManager.InvalidDisplayException) {
                Log.w(TAG, "仪表副屏已失效", e)
                break
            } catch (e: WindowManager.BadTokenException) {
                Log.w(TAG, "车机拒绝仪表窗口（悬浮层=$useAlertLayer）", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "系统不允许仪表窗口（悬浮层=$useAlertLayer）", e)
            } finally {
                if (window !== next) next.dismiss()
            }
        }
        failedWindow = key
    }

    private fun hide() {
        val current = window
        window = null
        current?.dismiss()
    }

    private companion object {
        const val TAG = "OpenHC-WmCluster"
    }
}

private class ClusterWindow(
    context: Context,
    display: Display,
    val target: WmCluster.Target,
    val requestedAlertLayer: Boolean,
    private val useAlertLayer: Boolean,
) : Presentation(context, display) {
    private val card = NavigationCard(this.context)

    fun update(guidance: NavigationGuidance): Boolean = card.update(guidance)

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.apply {
            if (useAlertLayer) setType(WindowManager.LayoutParams.TYPE_SYSTEM_ALERT)
            setFormat(PixelFormat.TRANSLUCENT)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            setGravity(Gravity.CENTER)
        }
        setContentView(card)
        window?.setLayout(minOf(target.width * 42 / 100, 672).coerceAtLeast(1), minOf(target.height, 154))
    }
}
