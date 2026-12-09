package com.nimaa.hidara.display

import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/** A persistent per-window request, not a privileged hardware refresh-rate lock.
 * The OS remains in control. No fake touches, busy rendering, or global settings writes. */
internal class HighRefreshWindow(private val window: Window, private val voteView: View = window.decorView) : DisplayManager.DisplayListener {
    private val manager = window.context.getSystemService(DisplayManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var lastLog: String? = null
    private var contentView: View? = null

    fun bindContentView(view: View) {
        if (contentView === view) return
        contentView = view
        refresh()
    }
    private val attach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = refresh()
        override fun onViewDetachedFromWindow(v: View) = Unit
    }

    @Suppress("DEPRECATION")
    private fun display(): Display? = voteView.display ?: window.decorView.display ?: window.windowManager.defaultDisplay

    fun start() {
        if (running) return
        running = true
        voteView.addOnAttachStateChangeListener(attach)
        manager?.registerDisplayListener(this, main)
        refresh()
    }

    fun stop() {
        if (!running) return
        running = false
        manager?.unregisterDisplayListener(this)
        voteView.removeOnAttachStateChangeListener(attach)
        lastLog = null
    }

    fun refresh() {
        if (!running) return
        try {
            val display = display() ?: return
            val mode = preferredMode(display.mode.toRefreshMode(), display.supportedModes.map { it.toRefreshMode() })
            val attrs = window.attributes
            var changed = false
            if (attrs.preferredDisplayModeId != mode.id) {
                attrs.preferredDisplayModeId = mode.id
                changed = true
            }
            if (attrs.preferredRefreshRate != mode.hz) {
                attrs.preferredRefreshRate = mode.hz
                changed = true
            }
            if (Build.VERSION.SDK_INT >= 35) {
                if (attrs.isFrameRatePowerSavingsBalanced()) {
                    attrs.setFrameRatePowerSavingsBalanced(false)
                    changed = true
                }
                if (!attrs.getFrameRateBoostOnTouchEnabled()) {
                    attrs.setFrameRateBoostOnTouchEnabled(true)
                    changed = true
                }
                if (voteView.requestedFrameRate != mode.hz) voteView.setRequestedFrameRate(mode.hz)
                contentView?.let { if (it.requestedFrameRate != mode.hz) it.setRequestedFrameRate(mode.hz) }
            }
            if (changed) window.attributes = attrs
            val report = "display=${display.displayId} requested=${mode.hz}Hz observed=${display.refreshRate}Hz mode=${display.mode.modeId}"
            if (report != lastLog) {
                Log.i("HarmonRefresh", report)
                lastLog = report
            }
        } catch (e: RuntimeException) {
            // An OEM may reject a mode request, or the display may have gone away.
            Log.w("HarmonRefresh", "Display request unavailable", e)
        }
    }

    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit
    override fun onDisplayChanged(displayId: Int) {
        if (running && runCatching { display()?.displayId }.getOrNull() == displayId) refresh()
    }
}

private fun Display.Mode.toRefreshMode() = RefreshMode(modeId, physicalWidth, physicalHeight, refreshRate)

/** Apply the same request to the independent windows used by Compose dialogs and sheets. */
@Composable
internal fun DialogHighRefresh() {
    val view = LocalView.current
    DisposableEffect(view) {
        var parent = view.parent
        var dialog: Window? = null
        while (parent != null) {
            if (parent is DialogWindowProvider) {
                dialog = parent.window
                break
            }
            parent = parent.parent
        }
        val request = dialog?.let { HighRefreshWindow(it, view) }
        request?.start()
        onDispose { request?.stop() }
    }
}
