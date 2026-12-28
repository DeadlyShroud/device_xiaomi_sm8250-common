/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import org.lineageos.settings.charge.ChargeController

/**
 * Scene-style gaming session recorder. Captures FPS, frame time, temperature,
 * wattage, battery %, cluster/GPU clocks, and per-core load into a CSV file
 * under the app's private files directory and computes a post-session summary.
 */
object SessionRecorder {

    private const val MAX_SAMPLES = 3600
    private const val SESSIONS_DIR = "sessions"

    data class Sample(
        val timestampMs: Long,
        val elapsedSec: Float,
        val pkg: String,
        val fps: Float,
        val frameTimeMs: Float,
        val tempC: Float,
        val watts: Float,
        val currentMa: Int,
        val batteryPct: Int,
        val littleMhz: Int,
        val bigMhz: Int,
        val primeMhz: Int,
        val gpuMhz: Int,
        val gpuBusyPct: Int,
        val coreUsages: IntArray,
    )

    data class SessionSummary(
        val packageName: String,
        val durationSec: Float,
        val sampleCount: Int,
        val avgFps: Float,
        val onePercentLowFps: Float,
        val minFps: Float,
        val maxFps: Float,
        val avgFrameTimeMs: Float,
        val jankPct: Float,
        val avgTempC: Float,
        val peakTempC: Float,
        val avgWatts: Float,
        val peakWatts: Float,
        val startBatteryPct: Int,
        val endBatteryPct: Int,
        val drainPerHourPct: Float,
        val csvPath: String?,
    )

    @Volatile
    var isRecording: Boolean = false
        private set

    @Volatile
    var lastSummary: SessionSummary? = null
        private set

    @Volatile
    var lastCsvFile: File? = null
        private set

    private var sessionStartMs: Long = 0L
    private var sessionPkg: String = ""
    private val samples = ArrayList<Sample>(256)

    @Synchronized
    fun start(context: Context, packageName: String = "") {
        samples.clear()
        sessionStartMs = SystemClock.elapsedRealtime()
        sessionPkg = packageName
        isRecording = true
    }

    @Synchronized
    fun getSampleCount(): Int = samples.size

    @Synchronized
    fun getElapsedSec(): Int =
        if (isRecording) ((SystemClock.elapsedRealtime() - sessionStartMs) / 1000L).toInt() else 0

    @Synchronized
    fun recordSample(
        context: Context,
        pkg: String,
        fps: CoreAndFpsMonitor.FpsReading,
        metrics: PowerToolsManager.LiveMetrics,
        cores: List<CoreAndFpsMonitor.CoreStat>,
    ) {
        if (!isRecording) return
        if (samples.size >= MAX_SAMPLES) {
            stop(context)
            return
        }
        if (sessionPkg.isEmpty() && pkg.isNotEmpty()) {
            sessionPkg = pkg
        }
        val now = System.currentTimeMillis()
        val elapsed = (SystemClock.elapsedRealtime() - sessionStartMs) / 1000f
        val temp = metrics.boardTempC ?: metrics.batteryTempC
        val battPct = ChargeController.readBatteryCapacity(context)
        val usages = IntArray(8) { idx -> cores.getOrNull(idx)?.usagePct ?: 0 }

        samples.add(
            Sample(
                timestampMs = now,
                elapsedSec = elapsed,
                pkg = pkg.ifEmpty { sessionPkg },
                fps = fps.fps,
                frameTimeMs = fps.frameTimeMs,
                tempC = temp,
                watts = metrics.watts,
                currentMa = metrics.currentMa,
                batteryPct = battPct,
                littleMhz = metrics.littleMhz,
                bigMhz = metrics.bigMhz,
                primeMhz = metrics.primeMhz,
                gpuMhz = metrics.gpuMhz,
                gpuBusyPct = metrics.gpuBusyPct,
                coreUsages = usages,
            ),
        )
    }

    @Synchronized
    fun stop(context: Context): SessionSummary? {
        if (!isRecording) return lastSummary
        isRecording = false
        if (samples.isEmpty()) return null

        val duration = samples.last().elapsedSec.coerceAtLeast(1f)
        val fpsValues = samples.map { it.fps }.filter { it > 0.1f }.sorted()
        val avgFps = if (fpsValues.isNotEmpty()) fpsValues.average().toFloat() else 0f
        val minFps = fpsValues.firstOrNull() ?: 0f
        val maxFps = fpsValues.lastOrNull() ?: 0f
        val onePctCount = if (fpsValues.isNotEmpty()) {
            ceil(fpsValues.size * 0.01).toInt().coerceAtLeast(1)
        } else {
            0
        }
        val onePercentLow = if (onePctCount > 0) {
            fpsValues.take(onePctCount).average().toFloat()
        } else {
            0f
        }
        val ftValues = samples.map { it.frameTimeMs }.filter { it > 0f }
        val avgFt = if (ftValues.isNotEmpty()) ftValues.average().toFloat() else 0f
        val jankThresholdMs = if (maxFps > 75f) 11.5f else 20.0f
        val jankPct = if (ftValues.isNotEmpty()) {
            (ftValues.count { it > jankThresholdMs } * 100f) / ftValues.size
        } else {
            0f
        }

        val temps = samples.map { it.tempC }.filter { it > 0f }
        val avgTemp = if (temps.isNotEmpty()) temps.average().toFloat() else 0f
        val peakTemp = temps.maxOrNull() ?: 0f

        val watts = samples.map { it.watts }
        val avgWatts = if (watts.isNotEmpty()) watts.average().toFloat() else 0f
        val peakWatts = watts.maxOrNull() ?: 0f

        val startBatt = samples.first().batteryPct
        val endBatt = samples.last().batteryPct
        val drained = (startBatt - endBatt).coerceAtLeast(0)
        val drainPerHour = (drained * 3600f) / duration

        val mainPkg = samples.groupBy { it.pkg }
            .filterKeys { it.isNotEmpty() }
            .maxByOrNull { it.value.size }?.key ?: sessionPkg.ifEmpty { "session" }

        val csvFile = runCatching { writeCsv(context, mainPkg, samples) }.getOrNull()
        lastCsvFile = csvFile

        val summary = SessionSummary(
            packageName = mainPkg,
            durationSec = duration,
            sampleCount = samples.size,
            avgFps = avgFps,
            onePercentLowFps = onePercentLow,
            minFps = minFps,
            maxFps = maxFps,
            avgFrameTimeMs = avgFt,
            jankPct = jankPct,
            avgTempC = avgTemp,
            peakTempC = peakTemp,
            avgWatts = avgWatts,
            peakWatts = peakWatts,
            startBatteryPct = startBatt,
            endBatteryPct = endBatt,
            drainPerHourPct = drainPerHour,
            csvPath = csvFile?.absolutePath,
        )
        lastSummary = summary
        return summary
    }

    private fun writeCsv(context: Context, pkg: String, data: List<Sample>): File {
        val dir = File(context.filesDir, SESSIONS_DIR)
        if (!dir.exists()) dir.mkdirs()
        // Keep last 10 sessions only
        val existing = dir.listFiles()?.sortedBy { it.lastModified() } ?: emptyList()
        if (existing.size >= 10) {
            existing.take(existing.size - 9).forEach { runCatching { it.delete() } }
        }
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safePkg = pkg.filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(40).ifEmpty { "session" }
        val file = File(dir, "${ts}_${safePkg}.csv")
        file.bufferedWriter().use { w ->
            w.write("timestamp_ms,elapsed_s,pkg,fps,frametime_ms,temp_c,watts,current_ma,batt_pct,little_mhz,big_mhz,prime_mhz,gpu_mhz,gpu_busy_pct,c0,c1,c2,c3,c4,c5,c6,c7\n")
            data.forEach { s ->
                w.write(
                    String.format(
                        Locale.US,
                        "%d,%.2f,%s,%.1f,%.2f,%.1f,%.2f,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d\n",
                        s.timestampMs, s.elapsedSec, s.pkg,
                        s.fps, s.frameTimeMs, s.tempC, s.watts, s.currentMa, s.batteryPct,
                        s.littleMhz, s.bigMhz, s.primeMhz, s.gpuMhz, s.gpuBusyPct,
                        s.coreUsages[0], s.coreUsages[1], s.coreUsages[2], s.coreUsages[3],
                        s.coreUsages[4], s.coreUsages[5], s.coreUsages[6], s.coreUsages[7],
                    ),
                )
            }
        }
        return file
    }

    fun formatSummaryText(s: SessionSummary): String = String.format(
        Locale.US,
        "App: %s\nDuration: %.0fs (%d samples)\nFPS: avg %.1f | 1%% low %.1f | min %.1f | max %.1f\nFrame time: %.1f ms | Jank: %.1f%%\nTemp: avg %.1f°C | peak %.1f°C\nPower: avg %.2fW | peak %.2fW\nBattery: %d%% -> %d%% (%.1f%%/h)%s",
        s.packageName, s.durationSec, s.sampleCount,
        s.avgFps, s.onePercentLowFps, s.minFps, s.maxFps,
        s.avgFrameTimeMs, s.jankPct,
        s.avgTempC, s.peakTempC,
        s.avgWatts, s.peakWatts,
        s.startBatteryPct, s.endBatteryPct, s.drainPerHourPct,
        s.csvPath?.let { "\nCSV: $it" } ?: "",
    )

    fun readLastCsv(): String? =
        lastCsvFile?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
}
