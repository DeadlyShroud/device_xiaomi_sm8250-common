/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import android.app.ActivityTaskManager
import android.os.SystemClock
import android.os.SystemProperties
import java.util.concurrent.ConcurrentHashMap

/**
 * Scene-style live per-thread CPU core monitor backed by vendor helper
 * /vendor/bin/init.parts.threads.sh and Treble-safe vendor_restricted_prop
 * slots (vendor.parts.tmon.*).
 */
object ThreadMonitor {

    const val MAX_THREADS = 12
    private const val PROP_REQ_PKG = "sys.parts.tmon.pkg"
    private const val PROP_REQ_TRIGGER = "sys.parts.tmon.req"
    private const val PROP_RES_PKG = "vendor.parts.tmon.pkg"
    private const val PROP_RES_PID = "vendor.parts.tmon.pid"
    private const val PROP_RES_COUNT = "vendor.parts.tmon.n"
    private const val PROP_RES_SEQ = "vendor.parts.tmon.seq"

    // Standard Linux USER_HZ on arm64 4.19
    private const val TICKS_PER_SEC = 100f

    data class ThreadInfo(
        val tid: Int,
        val name: String,
        val core: Int,
        val totalTicks: Long,
        val cpuPct: Float,
        val mask: String,
    )

    data class Snapshot(
        val packageName: String,
        val pid: Int,
        val seq: Long,
        val threads: List<ThreadInfo>,
    )

    private data class PrevSample(
        val timestampMs: Long,
        val seq: Long,
        val ticksByTid: Map<Int, Long>,
    )

    private val prevSamples = ConcurrentHashMap<String, PrevSample>()

    @JvmStatic
    fun getForegroundPackage(excludePackage: String? = null): String? {
        val pkg = runCatching {
            ActivityTaskManager.getService()?.focusedRootTaskInfo?.topActivity?.packageName
        }.getOrNull() ?: return null
        if (excludePackage != null && pkg == excludePackage) return null
        return sanitizePackage(pkg)
    }

    @JvmStatic
    fun requestRefresh(packageName: String) {
        val pkg = sanitizePackage(packageName)
        if (pkg.isEmpty()) return
        runCatching {
            SystemProperties.set(PROP_REQ_PKG, pkg)
            SystemProperties.set(PROP_REQ_TRIGGER, "1")
        }
    }

    @JvmStatic
    fun readSnapshot(expectedPkg: String? = null): Snapshot {
        val resPkg = SystemProperties.get(PROP_RES_PKG, "")
        val pid = SystemProperties.get(PROP_RES_PID, "0").toIntOrNull() ?: 0
        val count = (SystemProperties.get(PROP_RES_COUNT, "0").toIntOrNull() ?: 0)
            .coerceIn(0, MAX_THREADS)
        val seq = SystemProperties.get(PROP_RES_SEQ, "0").toLongOrNull() ?: 0L

        if (expectedPkg != null && resPkg != expectedPkg) {
            return Snapshot(expectedPkg, 0, seq, emptyList())
        }
        if (pid <= 0 || count <= 0) {
            return Snapshot(resPkg, pid, seq, emptyList())
        }

        val nowMs = SystemClock.elapsedRealtime()
        val key = "$resPkg:$pid"
        val prev = prevSamples[key]
        val dtSec = if (prev != null && seq != prev.seq && nowMs > prev.timestampMs) {
            ((nowMs - prev.timestampMs) / 1000f).coerceAtLeast(0.1f)
        } else {
            0f
        }

        val parsed = mutableListOf<ThreadInfo>()
        val newTicks = HashMap<Int, Long>(count)

        for (i in 0 until count) {
            val raw = SystemProperties.get("vendor.parts.tmon.$i", "")
            if (raw.isEmpty()) continue
            val parts = raw.split("|")
            if (parts.size < 5) continue
            val tid = parts[0].toIntOrNull() ?: continue
            val name = parts[1].ifBlank { "tid-$tid" }
            val core = (parts[2].toIntOrNull() ?: 0).coerceIn(0, 7)
            val ticks = parts[3].toLongOrNull() ?: 0L
            val mask = AppCpuControl.sanitizeMask(parts[4])

            newTicks[tid] = ticks

            val cpuPct = if (dtSec > 0f && prev != null) {
                val oldTicks = prev.ticksByTid[tid]
                if (oldTicks != null && ticks >= oldTicks) {
                    val deltaTicks = (ticks - oldTicks).toFloat()
                    ((deltaTicks / (TICKS_PER_SEC * dtSec)) * 100f).coerceIn(0f, 100f)
                } else {
                    0f
                }
            } else {
                0f
            }

            parsed.add(
                ThreadInfo(
                    tid = tid,
                    name = name,
                    core = core,
                    totalTicks = ticks,
                    cpuPct = cpuPct,
                    mask = mask,
                ),
            )
        }

        if (prev == null || seq != prev.seq) {
            if (prevSamples.size > 8) prevSamples.clear()
            prevSamples[key] = PrevSample(nowMs, seq, newTicks)
        }

        val sorted = if (parsed.any { it.cpuPct > 0f }) {
            parsed.sortedWith(compareByDescending<ThreadInfo> { it.cpuPct }.thenByDescending { it.totalTicks })
        } else {
            parsed.sortedByDescending { it.totalTicks }
        }

        return Snapshot(resPkg, pid, seq, sorted)
    }

    @JvmStatic
    fun clusterTag(core: Int): String = when (core) {
        in 0..3 -> "L"
        in 4..6 -> "B"
        7 -> "P"
        else -> "?"
    }

    @JvmStatic
    fun coreToMask(core: Int): String =
        if (core in 0..7) (1 shl core).toString(16).padStart(2, '0') else AppCpuControl.MASK_ALL

    private fun sanitizePackage(raw: String): String =
        raw.trim().filter { it.isLetterOrDigit() || it == '.' || it == '_' }
}
