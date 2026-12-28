/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import java.io.File
import org.lineageos.settings.utils.FileUtils

/**
 * Low-overhead telemetry readers for hardware VSYNC-counted FPS (sde-crtc-0/measured_fps)
 * and per-core CPU utilization + frequency (C0..C7 from /proc/stat & cpufreq).
 */
object CoreAndFpsMonitor {

    private val FPS_PATHS = listOf(
        "/sys/class/drm/sde-crtc-0/measured_fps",
        "/sys/devices/platform/soc/ae00000.qcom,mdss_mdp/drm/card0/sde-crtc-0/measured_fps",
    )

    private val FPS_REGEX = Regex("""fps:\s*([0-9]+(?:\.[0-9]+)?)""")

    data class FpsReading(
        val fps: Float,
        val frameTimeMs: Float,
        val available: Boolean,
    )

    data class CoreStat(
        val core: Int,
        val usagePct: Int,
        val curMhz: Int,
        val online: Boolean,
    )

    private data class CpuTickSnapshot(
        val total: Long,
        val idle: Long,
    )

    private val prevCoreTicks = HashMap<Int, CpuTickSnapshot>(8)

    @JvmStatic
    fun readFps(): FpsReading {
        for (path in FPS_PATHS) {
            val raw = FileUtils.readOneLine(path) ?: continue
            val match = FPS_REGEX.find(raw) ?: continue
            val fps = match.groupValues[1].toFloatOrNull() ?: continue
            val ft = if (fps > 0.1f) 1000f / fps else 0f
            return FpsReading(fps = fps, frameTimeMs = ft, available = true)
        }
        return FpsReading(fps = 0f, frameTimeMs = 0f, available = false)
    }

    @JvmStatic
    @Synchronized
    fun readPerCoreStats(): List<CoreStat> {
        val usageByCore = HashMap<Int, Int>(8)
        runCatching {
            File("/proc/stat").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!line.startsWith("cpu")) break
                    if (line.length < 5 || !line[3].isDigit()) continue
                    val parts = line.trim().split(Regex("\\s+"))
                    if (parts.size < 6) continue
                    val core = parts[0].substring(3).toIntOrNull() ?: continue
                    if (core !in 0..7) continue

                    val user = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                    val nice = parts.getOrNull(2)?.toLongOrNull() ?: 0L
                    val sys = parts.getOrNull(3)?.toLongOrNull() ?: 0L
                    val idle = parts.getOrNull(4)?.toLongOrNull() ?: 0L
                    val iowait = parts.getOrNull(5)?.toLongOrNull() ?: 0L
                    val irq = parts.getOrNull(6)?.toLongOrNull() ?: 0L
                    val softirq = parts.getOrNull(7)?.toLongOrNull() ?: 0L
                    val steal = parts.getOrNull(8)?.toLongOrNull() ?: 0L

                    val total = user + nice + sys + idle + iowait + irq + softirq + steal
                    val idleAll = idle + iowait

                    val prev = prevCoreTicks[core]
                    if (prev != null && total > prev.total) {
                        val dtTotal = total - prev.total
                        val dtIdle = (idleAll - prev.idle).coerceAtLeast(0L)
                        val busy = (dtTotal - dtIdle).coerceAtLeast(0L)
                        usageByCore[core] = ((busy * 100L) / dtTotal).toInt().coerceIn(0, 100)
                    } else {
                        usageByCore[core] = 0
                    }
                    prevCoreTicks[core] = CpuTickSnapshot(total, idleAll)
                }
            }
        }

        val littleMhz = PowerToolsManager.getCpuCurMhz(PowerToolsManager.POLICY_LITTLE)
        val bigMhz = PowerToolsManager.getCpuCurMhz(PowerToolsManager.POLICY_BIG)
        val primeOnline = PowerToolsManager.isPrimeCoreOnline()
        val primeMhz = if (primeOnline) PowerToolsManager.getCpuCurMhz(PowerToolsManager.POLICY_PRIME) else 0

        return (0..7).map { core ->
            val online = if (core == 7) primeOnline else usageByCore.containsKey(core)
            val fallbackMhz = when (core) {
                in 0..3 -> littleMhz
                in 4..6 -> bigMhz
                else -> primeMhz
            }
            val khz = if (online) {
                FileUtils.readOneLine("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq")
                    ?.trim()?.toIntOrNull()
            } else {
                0
            }
            val mhz = when {
                !online -> 0
                khz != null && khz > 0 -> khz / 1000
                else -> fallbackMhz
            }
            CoreStat(
                core = core,
                usagePct = if (online) usageByCore[core] ?: 0 else 0,
                curMhz = mhz,
                online = online,
            )
        }
    }
}
