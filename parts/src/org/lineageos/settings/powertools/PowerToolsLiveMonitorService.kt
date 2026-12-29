/*
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale

/**
 * Compact draggable floating Live Monitor HUD overlay for Power Tools.
 * Displays real-time CPU cluster clocks, GPU clock/load, temperature, wattage, and RAM.
 */
class PowerToolsLiveMonitorService : Service() {

    private var windowManager: WindowManager? = null
    private var hudView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lastThreadPkg: String = ""

    private val ticker = object : Runnable {
        override fun run() {
            updateHud()
            val interval = PowerToolsManager.prefs(this@PowerToolsLiveMonitorService)
                .getLong(PowerToolsManager.PREF_HUD_INTERVAL_MS, 1500L)
                .coerceIn(750L, 4000L)
            mainHandler.postDelayed(this, interval)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(WindowManager::class.java)
        val d = resources.displayMetrics.density

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * d
            setColor(Color.parseColor("#CC0D1017"))
            setStroke((1f * d).toInt(), Color.parseColor("#44FFFFFF"))
        }

        val view = TextView(this).apply {
            background = bg
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            text = "PowerTools..."
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * d).toInt()
            y = (96 * d).toInt()
        }

        // Allow dragging the overlay anywhere on screen
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    runCatching { windowManager?.updateViewLayout(view, params) }
                    true
                }
                else -> false
            }
        }

        hudView = view
        layoutParams = params
        runCatching { windowManager?.addView(view, params) }
        mainHandler.post(ticker)
    }

    private fun updateHud() {
        val view = hudView ?: return
        val p = PowerToolsManager.prefs(this)
        val m = PowerToolsManager.readLiveMetrics(this)
        val showFps = p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_FPS, true)
        val showCores = p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_CORES, false)
        val showThreads = p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_THREADS, false)
        val recording = SessionRecorder.isRecording

        val fps = if (showFps || recording) CoreAndFpsMonitor.readFps() else null
        val cores = if (showCores || recording) CoreAndFpsMonitor.readPerCoreStats() else null

        val fgPkg = if (showThreads || recording) {
            ThreadMonitor.getForegroundPackage(excludePackage = packageName)
        } else {
            null
        }
        val targetPkg = if (!fgPkg.isNullOrEmpty()) {
            lastThreadPkg = fgPkg
            fgPkg
        } else {
            lastThreadPkg
        }

        if (recording && fps != null && cores != null) {
            SessionRecorder.recordSample(this, targetPkg, fps, m, cores)
        }

        val lines = mutableListOf<String>()

        if (recording) {
            val sec = SessionRecorder.getElapsedSec()
            lines.add(String.format(Locale.US, "● REC %02d:%02d (%d)", sec / 60, sec % 60, SessionRecorder.getSampleCount()))
        }
        if (showFps && fps != null) {
            if (fps.available) {
                lines.add(String.format(Locale.US, "FPS %.1f (%.1fms)", fps.fps, fps.frameTimeMs))
            } else {
                lines.add("FPS N/A")
            }
        }
        if (p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_CPU, true)) {
            lines.add("CPU ${m.littleMhz}/${m.bigMhz}/${m.primeMhz} MHz")
        }
        if (showCores && cores != null) {
            val l = (0..3).joinToString(" ") { c ->
                val s = cores[c]
                String.format(Locale.US, "C%d:%2d%%", c, s.usagePct)
            }
            val bp = (4..7).joinToString(" ") { c ->
                val s = cores[c]
                if (s.online) String.format(Locale.US, "C%d:%2d%%", c, s.usagePct) else "C$c:off"
            }
            lines.add("$l (${m.littleMhz})")
            lines.add("$bp (${m.bigMhz}/${m.primeMhz})")
        }
        if (p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_GPU, true)) {
            lines.add("GPU ${m.gpuMhz} MHz (${m.gpuBusyPct}%)")
        }
        if (p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_TEMP, true)) {
            val t = m.boardTempC ?: m.batteryTempC
            lines.add(String.format(Locale.US, "TMP %.1f°C", t))
            val dieParts = ArrayList<String>(2)
            m.cpuTempC?.let { dieParts.add(String.format(Locale.US, "CPU %.1f°C", it)) }
            m.gpuTempC?.let { dieParts.add(String.format(Locale.US, "GPU %.1f°C", it)) }
            if (dieParts.isNotEmpty()) {
                lines.add(dieParts.joinToString("  "))
            }
        }
        if (p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_POWER, true)) {
            lines.add(String.format(Locale.US, "PWR %.1fW (%dmA)", m.watts, m.currentMa))
        }
        if (p.getBoolean(PowerToolsManager.PREF_HUD_SHOW_RAM, false)) {
            lines.add("RAM ${m.ramUsedMb}/${m.ramTotalMb}M  Z ${m.zramUsedMb}M")
        }
        if (showThreads && targetPkg.isNotEmpty()) {
            val snap = ThreadMonitor.readSnapshot(targetPkg)
            val shortPkg = if (targetPkg.length > 22) targetPkg.substringAfterLast('.') else targetPkg
            if (snap.pid > 0 && snap.threads.isNotEmpty()) {
                lines.add("── $shortPkg (${snap.pid}) ──")
                snap.threads.take(6).forEach { t ->
                    val name = if (t.name.length > 13) t.name.take(13) else t.name.padEnd(13)
                    val pct = String.format(Locale.US, "%3.0f%%", t.cpuPct)
                    val tag = ThreadMonitor.clusterTag(t.core)
                    lines.add("C${t.core}$tag $name [${t.mask}]$pct")
                }
            } else {
                lines.add("── $shortPkg (sampling…) ──")
            }
            ThreadMonitor.requestRefresh(targetPkg)
        }

        view.text = if (lines.isEmpty()) "HUD active" else lines.joinToString("\n")
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(ticker)
        hudView?.let { v ->
            runCatching { windowManager?.removeView(v) }
        }
        hudView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @JvmStatic
        fun syncService(context: Context) {
            val appContext = context.applicationContext
            val enabled = PowerToolsManager.prefs(appContext)
                .getBoolean(PowerToolsManager.PREF_HUD_ENABLED, false)
            val intent = Intent(appContext, PowerToolsLiveMonitorService::class.java)
            if (enabled && Settings.canDrawOverlays(appContext)) {
                runCatching { appContext.startServiceAsUser(intent, UserHandle.CURRENT) }
            } else {
                runCatching { appContext.stopService(intent) }
            }
        }
    }
}
