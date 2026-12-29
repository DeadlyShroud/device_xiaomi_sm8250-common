/*
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.SystemProperties
import androidx.preference.PreferenceManager
import java.io.File
import kotlin.math.abs
import org.lineageos.settings.charge.ChargeController
import org.lineageos.settings.utils.FileUtils

/**
 * Hardware tuning and live telemetry manager (PowerTools Extended) adapted for
 * POCO F4 (munch / SM8250 4.19 kernel).
 *
 * Uses root init property triggers (sys.parts.*) declared in rootdir/etc/init.xiaomi.rc
 * so XiaomiParts stays SELinux-clean without needing direct write access to CPU/GPU/ZRAM/procfs.
 *
 * Deliberately omits controls unsupported or stubbed on SM8250 4.19:
 * - UFS clkscale_enable (bogus_clkscale_enable no-op stub in kernel_sm8250/drivers/scsi/ufs/ufshcd.c)
 * - Qdisc cake (CONFIG_NET_SCH_CAKE is not set in munch_defconfig)
 * - KGSL throttling sysfs (not exposed on 4.19; uses thermal_pwrlevel instead)
 * - Adreno Idler / WALT / CPU Input Boost (not present in munch_defconfig; schedutil rate-limits used)
 */
object PowerToolsManager {

    // Cluster policy IDs on SM8250
    const val POLICY_LITTLE = 0
    const val POLICY_BIG = 4
    const val POLICY_PRIME = 7

    // Power presets
    const val PRESET_STOCK = "stock"
    const val PRESET_BATTERY = "battery"
    const val PRESET_BALANCED = "balanced"
    const val PRESET_PERFORMANCE = "performance"
    const val PRESET_CUSTOM = "custom"

    // SharedPreferences keys
    const val PREF_PRESET = "pt_preset"
    const val PREF_APPLY_ON_BOOT = "pt_apply_on_boot"
    const val PREF_AUTO_BATTERY = "pt_auto_battery"
    const val PREF_AUTO_BATTERY_LEVEL = "pt_auto_battery_level"

    const val PREF_HUD_ENABLED = "pt_hud_enabled"
    const val PREF_HUD_INTERVAL_MS = "pt_hud_interval_ms"
    const val PREF_HUD_SHOW_CPU = "pt_hud_show_cpu"
    const val PREF_HUD_SHOW_GPU = "pt_hud_show_gpu"
    const val PREF_HUD_SHOW_TEMP = "pt_hud_show_temp"
    const val PREF_HUD_SHOW_POWER = "pt_hud_show_power"
    const val PREF_HUD_SHOW_RAM = "pt_hud_show_ram"
    const val PREF_HUD_SHOW_FPS = "pt_hud_show_fps"
    const val PREF_HUD_SHOW_CORES = "pt_hud_show_cores"
    const val PREF_HUD_SHOW_THREADS = "pt_hud_show_threads"

    // CPU keys
    const val PREF_CPU_SCHEDUTIL_PROFILE = "pt_cpu_schedutil"
    const val PREF_CPU_UCLAMP_PROFILE = "pt_cpu_uclamp"
    const val PREF_CPU_PRIME_OFFLINE = "pt_cpu_prime_offline"
    const val PREF_CPU_LIMIT_PRIME = "pt_cpu_limit_prime"
    const val PREF_CPU_BG_CPUSET = "pt_cpu_bg_cpuset"
    const val PREF_CPU_LITTLE_GOV = "pt_cpu_little_gov"
    const val PREF_CPU_LITTLE_MIN = "pt_cpu_little_min"
    const val PREF_CPU_LITTLE_MAX = "pt_cpu_little_max"
    const val PREF_CPU_BIG_GOV = "pt_cpu_big_gov"
    const val PREF_CPU_BIG_MIN = "pt_cpu_big_min"
    const val PREF_CPU_BIG_MAX = "pt_cpu_big_max"
    const val PREF_CPU_PRIME_GOV = "pt_cpu_prime_gov"
    const val PREF_CPU_PRIME_MIN = "pt_cpu_prime_min"
    const val PREF_CPU_PRIME_MAX = "pt_cpu_prime_max"

    // GPU keys
    const val PREF_GPU_GOV = "pt_gpu_gov"
    const val PREF_GPU_MIN_HZ = "pt_gpu_min_hz"
    const val PREF_GPU_MAX_HZ = "pt_gpu_max_hz"
    const val PREF_GPU_IDLE_TIMER = "pt_gpu_idle_timer"
    const val PREF_GPU_THERMAL_PWRLEVEL = "pt_gpu_thermal_pwrlevel"
    const val PREF_GPU_BUS_SPLIT = "pt_gpu_bus_split"
    const val PREF_GPU_NO_NAP = "pt_gpu_no_nap"

    // ZRAM & VM keys
    const val PREF_ZRAM_SIZE_MB = "pt_zram_size_mb"
    const val PREF_ZRAM_ALGO = "pt_zram_algo"
    const val PREF_VM_SWAPPINESS = "pt_vm_swappiness"
    const val PREF_VM_VFS_CACHE = "pt_vm_vfs_cache"
    const val PREF_VM_PAGE_CLUSTER = "pt_vm_page_cluster"
    const val PREF_VM_DIRTY_PROFILE = "pt_vm_dirty_profile"
    const val PREF_VM_WATERMARK_SCALE = "pt_vm_watermark_scale"

    // I/O & Network keys
    const val PREF_IO_SCHEDULER = "pt_io_scheduler"
    const val PREF_IO_READ_AHEAD = "pt_io_read_ahead"
    const val PREF_IO_STATS = "pt_io_stats"
    const val PREF_IO_ADD_RANDOM = "pt_io_add_random"
    const val PREF_NET_TCP = "pt_net_tcp"
    const val PREF_NET_QDISC = "pt_net_qdisc"
    const val PREF_NET_FASTOPEN = "pt_net_fastopen"
    const val PREF_NET_TCP_ECN = "pt_net_tcp_ecn"

    // Sysfs paths
    private const val CPU7_ONLINE = "/sys/devices/system/cpu/cpu7/online"
    private const val BG_CPUSET = "/dev/cpuset/background/cpus"
    private const val TOP_APP_UCLAMP_MAX = "/dev/cpuctl/top-app/cpu.uclamp.max"

    private const val KGSL = "/sys/class/kgsl/kgsl-3d0"
    private const val GPU_AVAIL_FREQS = "$KGSL/gpu_available_frequencies"
    private const val GPU_AVAIL_GOVS = "$KGSL/devfreq/available_governors"
    private const val GPU_CUR_GOV = "$KGSL/devfreq/governor"
    private const val GPU_MIN_FREQ = "$KGSL/devfreq/min_freq"
    private const val GPU_MAX_FREQ = "$KGSL/devfreq/max_freq"
    private const val GPU_CUR_CLK = "$KGSL/gpuclk"
    private const val GPU_BUSY = "$KGSL/gpu_busy_percentage"
    private const val GPU_IDLE_TIMER = "$KGSL/idle_timer"
    private const val GPU_FORCE_NO_NAP = "$KGSL/force_no_nap"
    private const val GPU_BUS_SPLIT = "$KGSL/bus_split"
    private const val GPU_THERMAL_PWRLEVEL = "$KGSL/thermal_pwrlevel"
    private const val GPU_NUM_PWRLEVELS = "$KGSL/num_pwrlevels"

    private const val ZRAM_DISKSIZE = "/sys/block/zram0/disksize"
    private const val ZRAM_ALGO = "/sys/block/zram0/comp_algorithm"
    private const val ZRAM_MM_STAT = "/sys/block/zram0/mm_stat"
    private const val VM_SWAPPINESS = "/proc/sys/vm/swappiness"
    private const val VM_VFS = "/proc/sys/vm/vfs_cache_pressure"
    private const val VM_PAGE_CLUSTER = "/proc/sys/vm/page-cluster"
    private const val VM_WATERMARK_SCALE = "/proc/sys/vm/watermark_scale_factor"

    private const val IO_SCHED = "/sys/block/sda/queue/scheduler"
    private const val IO_READ_AHEAD = "/sys/block/sda/queue/read_ahead_kb"
    private const val IO_STATS = "/sys/block/sda/queue/iostats"
    private const val IO_ADD_RANDOM = "/sys/block/sda/queue/add_random"
    private const val TCP_AVAIL = "/proc/sys/net/ipv4/tcp_available_congestion_control"
    private const val TCP_CUR = "/proc/sys/net/ipv4/tcp_congestion_control"
    private const val NET_QDISC = "/proc/sys/net/core/default_qdisc"
    private const val TCP_FASTOPEN = "/proc/sys/net/ipv4/tcp_fastopen"
    private const val TCP_ECN = "/proc/sys/net/ipv4/tcp_ecn"

    // Supported qdiscs in munch_defconfig (cake is not enabled)
    val SUPPORTED_QDISCS = listOf("fq", "fq_codel", "pfifo_fast")
    val BG_CPUSET_OPTIONS = listOf("0-3", "0-2", "0-1")
    val WATERMARK_OPTIONS = listOf(10, 25, 50, 100, 150)

    data class ZramStats(
        val origMb: Long,
        val compMb: Long,
        val diskMb: Long,
        val ratio: Float,
    )

    data class LiveMetrics(
        val littleMhz: Int,
        val littleMaxMhz: Int,
        val bigMhz: Int,
        val bigMaxMhz: Int,
        val primeMhz: Int,
        val primeMaxMhz: Int,
        val primeOnline: Boolean,
        val gpuMhz: Int,
        val gpuMaxMhz: Int,
        val gpuBusyPct: Int,
        val ramUsedMb: Int,
        val ramTotalMb: Int,
        val zramUsedMb: Int,
        val zramTotalMb: Int,
        val zramStats: ZramStats?,
        val batteryTempC: Float,
        val boardTempC: Float?,
        val cpuTempC: Float? = null,
        val gpuTempC: Float? = null,
        val currentMa: Int,
        val watts: Float,
    )

    fun prefs(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    private fun policyPath(cpu: Int, node: String) = "/sys/devices/system/cpu/cpufreq/policy$cpu/$node"

    private fun markCustom(context: Context) {
        prefs(context).edit().putString(PREF_PRESET, PRESET_CUSTOM).apply()
    }

    // ---- CPU ----
    fun getCpuFrequenciesKhz(policyCpu: Int): List<Long> {
        val raw = FileUtils.readOneLine(policyPath(policyCpu, "scaling_available_frequencies")) ?: return emptyList()
        return raw.trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }.filter { it > 0 }.distinct().sorted()
    }

    fun getCpuGovernors(policyCpu: Int): List<String> {
        val raw = FileUtils.readOneLine(policyPath(policyCpu, "scaling_available_governors")) ?: return emptyList()
        return raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.distinct()
    }

    fun getCpuCurrentGov(policyCpu: Int): String =
        FileUtils.readOneLine(policyPath(policyCpu, "scaling_governor"))?.trim().orEmpty()

    fun getCpuMinKhz(policyCpu: Int): Long =
        FileUtils.readOneLine(policyPath(policyCpu, "scaling_min_freq"))?.trim()?.toLongOrNull() ?: 0L

    fun getCpuMaxKhz(policyCpu: Int): Long =
        FileUtils.readOneLine(policyPath(policyCpu, "scaling_max_freq"))?.trim()?.toLongOrNull() ?: 0L

    fun getCpuCurMhz(policyCpu: Int): Int {
        val khz = FileUtils.readOneLine(policyPath(policyCpu, "scaling_cur_freq"))?.trim()?.toLongOrNull() ?: return 0
        return (khz / 1000L).toInt()
    }

    fun getCpuInfoMaxMhz(policyCpu: Int): Int {
        val khz = FileUtils.readOneLine(policyPath(policyCpu, "cpuinfo_max_freq"))?.trim()?.toLongOrNull() ?: return 0
        return (khz / 1000L).toInt()
    }

    fun getCappedMaxKhz(policyCpu: Int, percent: Int): Long? {
        val freqs = getCpuFrequenciesKhz(policyCpu)
        if (freqs.isEmpty()) return null
        val idx = ((freqs.size - 1) * percent / 100).coerceIn(0, freqs.lastIndex)
        return freqs[idx]
    }

    fun isPrimeCoreOnline(): Boolean =
        FileUtils.readOneLine(CPU7_ONLINE)?.trim() != "0"

    fun setPrimeCoreOnline(online: Boolean) {
        runCatching { SystemProperties.set("sys.parts.cpu.prime_online", if (online) "1" else "0") }
    }

    fun setPrimeOfflinePref(context: Context, offline: Boolean) {
        prefs(context).edit().putBoolean(PREF_CPU_PRIME_OFFLINE, offline).apply()
        markCustom(context)
        setPrimeCoreOnline(!offline)
    }

    fun setLimitPrimePref(context: Context, limit: Boolean) {
        val p = prefs(context)
        p.edit().putBoolean(PREF_CPU_LIMIT_PRIME, limit).apply()
        markCustom(context)
        if (!p.getBoolean(PREF_CPU_PRIME_OFFLINE, false)) {
            val targetMax = if (limit) {
                getCappedMaxKhz(POLICY_PRIME, 55)
            } else {
                val saved = p.getLong(PREF_CPU_PRIME_MAX, 0L)
                if (saved > 0L) saved else getCpuFrequenciesKhz(POLICY_PRIME).lastOrNull()
            }
            targetMax?.let { setCpuCluster(context, "prime", null, it, null, save = false) }
        }
    }

    fun getBackgroundCpuset(): String =
        FileUtils.readOneLine(BG_CPUSET)?.trim().orEmpty().ifBlank { "0-2" }

    fun setBackgroundCpuset(context: Context, cpus: String) {
        if (cpus.isBlank()) return
        prefs(context).edit().putString(PREF_CPU_BG_CPUSET, cpus).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.cpu.bg_cpuset", cpus) }
    }

    fun isUclampSupported(): Boolean = FileUtils.fileExists(TOP_APP_UCLAMP_MAX)

    fun setUclampProfile(context: Context, profile: String) {
        prefs(context).edit().putString(PREF_CPU_UCLAMP_PROFILE, profile).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.cpu.uclamp", profile) }
    }

    fun setCpuCluster(
        context: Context,
        cluster: String,
        minKhz: Long?,
        maxKhz: Long?,
        gov: String?,
        save: Boolean = true,
    ) {
        val prefix = "sys.parts.cpu.$cluster"
        if (save) {
            val ed = prefs(context).edit()
            val (minKey, maxKey, govKey) = when (cluster) {
                "little" -> Triple(PREF_CPU_LITTLE_MIN, PREF_CPU_LITTLE_MAX, PREF_CPU_LITTLE_GOV)
                "big" -> Triple(PREF_CPU_BIG_MIN, PREF_CPU_BIG_MAX, PREF_CPU_BIG_GOV)
                else -> Triple(PREF_CPU_PRIME_MIN, PREF_CPU_PRIME_MAX, PREF_CPU_PRIME_GOV)
            }
            minKhz?.let { ed.putLong(minKey, it) }
            maxKhz?.let { ed.putLong(maxKey, it) }
            gov?.takeIf { it.isNotBlank() }?.let { ed.putString(govKey, it) }
            ed.apply()
            markCustom(context)
        }
        minKhz?.let { runCatching { SystemProperties.set("$prefix.min_frequency", it.toString()) } }
        maxKhz?.let { runCatching { SystemProperties.set("$prefix.max_frequency", it.toString()) } }
        gov?.takeIf { it.isNotBlank() }?.let { runCatching { SystemProperties.set("$prefix.governor", it) } }
    }

    fun setSchedutilProfile(context: Context, profile: String, markPresetCustom: Boolean = true) {
        prefs(context).edit().putString(PREF_CPU_SCHEDUTIL_PROFILE, profile).apply()
        if (markPresetCustom) markCustom(context)
        runCatching { SystemProperties.set("sys.parts.cpu.schedutil_profile", profile) }
    }

    // ---- GPU (Adreno 650) ----
    fun getGpuFrequenciesHz(): List<Long> {
        val raw = FileUtils.readOneLine(GPU_AVAIL_FREQS) ?: return emptyList()
        return raw.trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }.filter { it > 0 }.distinct().sorted()
    }

    fun getGpuGovernors(): List<String> {
        val raw = FileUtils.readOneLine(GPU_AVAIL_GOVS) ?: return emptyList()
        return raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.distinct()
    }

    fun getGpuCurrentGov(): String = FileUtils.readOneLine(GPU_CUR_GOV)?.trim().orEmpty()
    fun getGpuMinHz(): Long = FileUtils.readOneLine(GPU_MIN_FREQ)?.trim()?.toLongOrNull() ?: 0L
    fun getGpuMaxHz(): Long = FileUtils.readOneLine(GPU_MAX_FREQ)?.trim()?.toLongOrNull() ?: 0L
    fun getGpuCurMhz(): Int {
        val hz = FileUtils.readOneLine(GPU_CUR_CLK)?.trim()?.toLongOrNull() ?: return 0
        return (if (hz >= 1_000_000L) hz / 1_000_000L else hz).toInt()
    }

    fun getGpuBusyPercent(): Int {
        val raw = FileUtils.readOneLine(GPU_BUSY)?.trim()?.replace("%", "")?.trim() ?: return 0
        return raw.toIntOrNull()?.coerceIn(0, 100) ?: 0
    }

    fun getGpuIdleTimer(): Int = FileUtils.readOneLine(GPU_IDLE_TIMER)?.trim()?.toIntOrNull() ?: 80

    fun isGpuNoNapEnabled(): Boolean = FileUtils.readOneLine(GPU_FORCE_NO_NAP)?.trim() == "1"
    fun isGpuBusSplitEnabled(): Boolean = FileUtils.readOneLine(GPU_BUS_SPLIT)?.trim() != "0"

    fun getGpuNumPwrlevels(): Int =
        FileUtils.readOneLine(GPU_NUM_PWRLEVELS)?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 0

    fun getGpuThermalPwrlevel(): Int =
        FileUtils.readOneLine(GPU_THERMAL_PWRLEVEL)?.trim()?.toIntOrNull() ?: 0

    fun setGpuMinHz(context: Context, hz: Long, save: Boolean = true) {
        if (save) {
            prefs(context).edit().putLong(PREF_GPU_MIN_HZ, hz).apply()
            markCustom(context)
        }
        runCatching { SystemProperties.set("sys.parts.gpu.min_frequency", hz.toString()) }
    }

    fun setGpuMaxHz(context: Context, hz: Long, save: Boolean = true) {
        if (save) {
            prefs(context).edit().putLong(PREF_GPU_MAX_HZ, hz).apply()
            markCustom(context)
        }
        runCatching { SystemProperties.set("sys.parts.gpu.max_frequency", hz.toString()) }
    }

    fun setGpuGov(context: Context, gov: String, save: Boolean = true) {
        if (save) {
            prefs(context).edit().putString(PREF_GPU_GOV, gov).apply()
            markCustom(context)
        }
        runCatching { SystemProperties.set("sys.parts.gpu.governor", gov) }
    }

    fun setGpuIdleTimer(context: Context, ms: Int, markPresetCustom: Boolean = true) {
        prefs(context).edit().putInt(PREF_GPU_IDLE_TIMER, ms).apply()
        if (markPresetCustom) markCustom(context)
        runCatching { SystemProperties.set("sys.parts.gpu.idle_timer", ms.toString()) }
    }

    fun setGpuThermalPwrlevel(context: Context, level: Int) {
        val max = (getGpuNumPwrlevels() - 1).coerceAtLeast(0)
        val clamped = level.coerceIn(0, max)
        prefs(context).edit().putInt(PREF_GPU_THERMAL_PWRLEVEL, clamped).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.gpu.thermal_pwrlevel", clamped.toString()) }
    }

    fun setGpuNoNap(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_GPU_NO_NAP, enabled).apply()
        markCustom(context)
        // Sets force_no_nap + force_clk_on + force_bus_on via init trigger
        runCatching { SystemProperties.set("sys.parts.gpu.no_nap", if (enabled) "1" else "0") }
    }

    fun setGpuBusSplit(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_GPU_BUS_SPLIT, enabled).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.gpu.bus_split", if (enabled) "1" else "0") }
    }

    // ---- ZRAM & VM ----
    fun getZramAlgorithms(): List<String> {
        val raw = FileUtils.readOneLine(ZRAM_ALGO) ?: return listOf("lz4", "zstd")
        val list = raw.trim().split(Regex("\\s+")).map { it.replace("[", "").replace("]", "") }.filter { it.isNotBlank() }
        return if (list.isEmpty()) listOf("lz4", "zstd") else list.distinct()
    }

    fun getCurrentZramAlgo(): String {
        val raw = FileUtils.readOneLine(ZRAM_ALGO) ?: return "lz4"
        val active = raw.trim().split(Regex("\\s+")).firstOrNull { it.startsWith("[") && it.endsWith("]") }
        return active?.removeSurrounding("[", "]") ?: "lz4"
    }

    fun getZramSizeMb(): Int {
        val bytes = FileUtils.readOneLine(ZRAM_DISKSIZE)?.trim()?.toLongOrNull() ?: return 0
        return (bytes / (1024L * 1024L)).toInt()
    }

    fun getZramUsedMb(): Int = readZramStats()?.origMb?.toInt() ?: 0

    fun readZramStats(): ZramStats? {
        val raw = FileUtils.readOneLine(ZRAM_MM_STAT)?.trim() ?: return null
        val parts = raw.split(Regex("\\s+"))
        if (parts.size < 2) return null
        val origBytes = parts[0].toLongOrNull() ?: return null
        val compBytes = parts[1].toLongOrNull() ?: return null
        val ratio = if (compBytes > 0L) origBytes.toFloat() / compBytes.toFloat() else 0f
        return ZramStats(
            origMb = origBytes / (1024L * 1024L),
            compMb = compBytes / (1024L * 1024L),
            diskMb = getZramSizeMb().toLong(),
            ratio = ratio,
        )
    }

    fun applyZram(context: Context, sizeMb: Int, algo: String) {
        prefs(context).edit()
            .putInt(PREF_ZRAM_SIZE_MB, sizeMb)
            .putString(PREF_ZRAM_ALGO, algo)
            .apply()
        markCustom(context)
        runCatching {
            SystemProperties.set("sys.parts.zram.size_mb", sizeMb.toString())
            SystemProperties.set("sys.parts.zram.algorithm", algo)
            SystemProperties.set("sys.parts.zram.apply", "1")
        }
    }

    fun getVmSwappiness(): Int = FileUtils.readOneLine(VM_SWAPPINESS)?.trim()?.toIntOrNull() ?: 100
    fun getVmVfsCache(): Int = FileUtils.readOneLine(VM_VFS)?.trim()?.toIntOrNull() ?: 100
    fun getVmPageCluster(): Int = FileUtils.readOneLine(VM_PAGE_CLUSTER)?.trim()?.toIntOrNull() ?: 0
    fun getVmWatermarkScale(): Int = FileUtils.readOneLine(VM_WATERMARK_SCALE)?.trim()?.toIntOrNull() ?: 10

    fun setVmSwappiness(context: Context, v: Int) {
        val clamped = v.coerceIn(0, 200)
        prefs(context).edit().putInt(PREF_VM_SWAPPINESS, clamped).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.vm.swappiness", clamped.toString()) }
    }

    fun setVmVfsCache(context: Context, v: Int) {
        val clamped = v.coerceIn(10, 500)
        prefs(context).edit().putInt(PREF_VM_VFS_CACHE, clamped).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.vm.vfs_cache_pressure", clamped.toString()) }
    }

    fun setVmPageCluster(context: Context, v: Int) {
        val clamped = v.coerceIn(0, 3)
        prefs(context).edit().putInt(PREF_VM_PAGE_CLUSTER, clamped).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.vm.page_cluster", clamped.toString()) }
    }

    fun setDirtyProfile(context: Context, profile: String) {
        prefs(context).edit().putString(PREF_VM_DIRTY_PROFILE, profile).apply()
        markCustom(context)
        val (ratio, bgRatio) = when (profile) {
            "low" -> "10" to "5"
            "balanced" -> "30" to "15"
            "throughput" -> "40" to "20"
            else -> "20" to "10"
        }
        runCatching {
            SystemProperties.set("sys.parts.vm.dirty_ratio", ratio)
            SystemProperties.set("sys.parts.vm.dirty_background_ratio", bgRatio)
        }
    }

    fun setWatermarkScale(context: Context, value: Int) {
        val clamped = value.coerceIn(1, 1000)
        prefs(context).edit().putInt(PREF_VM_WATERMARK_SCALE, clamped).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.vm.watermark_scale", clamped.toString()) }
    }

    fun dropCaches() {
        runCatching { SystemProperties.set("sys.parts.vm.drop_caches", "1") }
    }

    // ---- I/O & Network ----
    fun getIoSchedulers(): List<String> {
        val raw = FileUtils.readOneLine(IO_SCHED) ?: return listOf("cfq", "noop")
        val list = raw.trim().split(Regex("\\s+")).map { it.replace("[", "").replace("]", "") }.filter { it.isNotBlank() }
        return if (list.isEmpty()) listOf("cfq") else list.distinct()
    }

    fun getCurrentIoScheduler(): String {
        val raw = FileUtils.readOneLine(IO_SCHED) ?: return "cfq"
        return raw.trim().split(Regex("\\s+"))
            .firstOrNull { it.startsWith("[") && it.endsWith("]") }
            ?.removeSurrounding("[", "]") ?: "cfq"
    }

    fun getIoReadAheadKb(): Int = FileUtils.readOneLine(IO_READ_AHEAD)?.trim()?.toIntOrNull() ?: 128
    fun isIoStatsEnabled(): Boolean = FileUtils.readOneLine(IO_STATS)?.trim() != "0"
    fun isAddRandomEnabled(): Boolean = FileUtils.readOneLine(IO_ADD_RANDOM)?.trim() != "0"

    fun setIoScheduler(context: Context, sched: String) {
        prefs(context).edit().putString(PREF_IO_SCHEDULER, sched).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.io.scheduler", sched) }
    }

    fun setIoReadAhead(context: Context, kb: Int) {
        prefs(context).edit().putInt(PREF_IO_READ_AHEAD, kb).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.io.read_ahead_kb", kb.toString()) }
    }

    fun setIoStats(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_IO_STATS, enabled).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.io.iostats", if (enabled) "1" else "0") }
    }

    fun setAddRandom(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_IO_ADD_RANDOM, enabled).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.io.add_random", if (enabled) "1" else "0") }
    }

    fun getTcpAlgorithms(): List<String> {
        val raw = FileUtils.readOneLine(TCP_AVAIL) ?: return listOf("bbr", "roccet")
        return raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.distinct()
    }

    fun getCurrentTcp(): String = FileUtils.readOneLine(TCP_CUR)?.trim().orEmpty()
    fun getCurrentQdisc(): String = FileUtils.readOneLine(NET_QDISC)?.trim().orEmpty().ifBlank { "fq_codel" }
    fun isTcpFastOpenEnabled(): Boolean = (FileUtils.readOneLine(TCP_FASTOPEN)?.trim()?.toIntOrNull() ?: 1) >= 3
    fun isTcpEcnEnabled(): Boolean = FileUtils.readOneLine(TCP_ECN)?.trim() == "1"

    fun setTcpAlgorithm(context: Context, algo: String) {
        prefs(context).edit().putString(PREF_NET_TCP, algo).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.net.tcp_congestion", algo) }
    }

    fun setQdisc(context: Context, qdisc: String) {
        if (qdisc.isBlank()) return
        prefs(context).edit().putString(PREF_NET_QDISC, qdisc).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.net.qdisc", qdisc) }
    }

    fun setTcpFastOpen(context: Context, enabled: Boolean) {
        val v = if (enabled) 3 else 1
        prefs(context).edit().putInt(PREF_NET_FASTOPEN, v).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.net.tcp_fastopen", v.toString()) }
    }

    fun setTcpEcn(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_NET_TCP_ECN, enabled).apply()
        markCustom(context)
        runCatching { SystemProperties.set("sys.parts.net.tcp_ecn", if (enabled) "1" else "2") }
    }

    // ---- One-tap Power Presets ----
    fun applyPreset(context: Context, preset: String) {
        val little = getCpuFrequenciesKhz(POLICY_LITTLE)
        val big = getCpuFrequenciesKhz(POLICY_BIG)
        val prime = getCpuFrequenciesKhz(POLICY_PRIME)
        val gpu = getGpuFrequenciesHz()

        fun pick(list: List<Long>, pct: Int): Long? =
            if (list.isEmpty()) null else list[((list.size - 1) * pct / 100).coerceIn(0, list.lastIndex)]

        when (preset) {
            PRESET_BATTERY -> {
                setPrimeCoreOnline(true)
                setCpuCluster(context, "little", pick(little, 0), pick(little, 75), "schedutil", save = false)
                setCpuCluster(context, "big", pick(big, 0), pick(big, 65), "schedutil", save = false)
                setCpuCluster(context, "prime", pick(prime, 0), pick(prime, 55), "schedutil", save = false)
                setSchedutilProfile(context, "battery", markPresetCustom = false)
                if (isUclampSupported()) runCatching { SystemProperties.set("sys.parts.cpu.uclamp", "battery") }
                pick(gpu, 55)?.let { setGpuMaxHz(context, it, save = false) }
                setGpuIdleTimer(context, 40, markPresetCustom = false)
                runCatching { SystemProperties.set("sys.parts.cpu.bg_cpuset", "0-1") }
            }
            PRESET_PERFORMANCE -> {
                setPrimeCoreOnline(true)
                setCpuCluster(context, "little", pick(little, 35), pick(little, 100), "schedutil", save = false)
                setCpuCluster(context, "big", pick(big, 30), pick(big, 100), "schedutil", save = false)
                setCpuCluster(context, "prime", pick(prime, 25), pick(prime, 100), "schedutil", save = false)
                setSchedutilProfile(context, "responsive", markPresetCustom = false)
                if (isUclampSupported()) runCatching { SystemProperties.set("sys.parts.cpu.uclamp", "performance") }
                pick(gpu, 100)?.let { setGpuMaxHz(context, it, save = false) }
                setGpuIdleTimer(context, 120, markPresetCustom = false)
                runCatching { SystemProperties.set("sys.parts.cpu.bg_cpuset", "0-2") }
            }
            else -> { // stock / balanced
                setPrimeCoreOnline(true)
                setCpuCluster(context, "little", pick(little, 0), pick(little, 100), "schedutil", save = false)
                setCpuCluster(context, "big", pick(big, 0), pick(big, 100), "schedutil", save = false)
                setCpuCluster(context, "prime", pick(prime, 0), pick(prime, 100), "schedutil", save = false)
                setSchedutilProfile(context, "default", markPresetCustom = false)
                if (isUclampSupported()) runCatching { SystemProperties.set("sys.parts.cpu.uclamp", "default") }
                pick(gpu, 0)?.let { setGpuMinHz(context, it, save = false) }
                pick(gpu, 100)?.let { setGpuMaxHz(context, it, save = false) }
                setGpuIdleTimer(context, 80, markPresetCustom = false)
                runCatching { SystemProperties.set("sys.parts.cpu.bg_cpuset", "0-2") }
            }
        }
        prefs(context).edit().putString(PREF_PRESET, preset).apply()
        PowerProfileTileService.requestUpdate(context)
    }

    fun resetDefaults(context: Context) {
        val p = prefs(context)
        val keepBoot = p.getBoolean(PREF_APPLY_ON_BOOT, false)
        val keepAutoBat = p.getBoolean(PREF_AUTO_BATTERY, false)
        val keepAutoLvl = p.getInt(PREF_AUTO_BATTERY_LEVEL, 20)
        val ed = p.edit()
        listOf(
            PREF_CPU_SCHEDUTIL_PROFILE, PREF_CPU_UCLAMP_PROFILE, PREF_CPU_PRIME_OFFLINE,
            PREF_CPU_LIMIT_PRIME, PREF_CPU_BG_CPUSET,
            PREF_CPU_LITTLE_GOV, PREF_CPU_LITTLE_MIN, PREF_CPU_LITTLE_MAX,
            PREF_CPU_BIG_GOV, PREF_CPU_BIG_MIN, PREF_CPU_BIG_MAX,
            PREF_CPU_PRIME_GOV, PREF_CPU_PRIME_MIN, PREF_CPU_PRIME_MAX,
            PREF_GPU_GOV, PREF_GPU_MIN_HZ, PREF_GPU_MAX_HZ, PREF_GPU_IDLE_TIMER,
            PREF_GPU_THERMAL_PWRLEVEL, PREF_GPU_BUS_SPLIT, PREF_GPU_NO_NAP,
            PREF_ZRAM_SIZE_MB, PREF_ZRAM_ALGO, PREF_VM_SWAPPINESS, PREF_VM_VFS_CACHE,
            PREF_VM_PAGE_CLUSTER, PREF_VM_DIRTY_PROFILE, PREF_VM_WATERMARK_SCALE,
            PREF_IO_SCHEDULER, PREF_IO_READ_AHEAD, PREF_IO_STATS, PREF_IO_ADD_RANDOM,
            PREF_NET_TCP, PREF_NET_QDISC, PREF_NET_FASTOPEN, PREF_NET_TCP_ECN,
        ).forEach { ed.remove(it) }
        ed.putBoolean(PREF_APPLY_ON_BOOT, keepBoot)
            .putBoolean(PREF_AUTO_BATTERY, keepAutoBat)
            .putInt(PREF_AUTO_BATTERY_LEVEL, keepAutoLvl)
            .putString(PREF_PRESET, PRESET_STOCK)
            .apply()

        applyPreset(context, PRESET_STOCK)
        runCatching {
            SystemProperties.set("sys.parts.gpu.no_nap", "0")
            SystemProperties.set("sys.parts.gpu.bus_split", "1")
            SystemProperties.set("sys.parts.gpu.thermal_pwrlevel", "0")
            SystemProperties.set("sys.parts.vm.swappiness", "100")
            SystemProperties.set("sys.parts.vm.vfs_cache_pressure", "100")
            SystemProperties.set("sys.parts.vm.page_cluster", "0")
            SystemProperties.set("sys.parts.vm.dirty_ratio", "20")
            SystemProperties.set("sys.parts.vm.dirty_background_ratio", "10")
            SystemProperties.set("sys.parts.vm.watermark_scale", "10")
            SystemProperties.set("sys.parts.io.scheduler", "cfq")
            SystemProperties.set("sys.parts.io.read_ahead_kb", "128")
            SystemProperties.set("sys.parts.io.iostats", "1")
            SystemProperties.set("sys.parts.io.add_random", "1")
            SystemProperties.set("sys.parts.net.qdisc", "fq_codel")
            SystemProperties.set("sys.parts.net.tcp_fastopen", "1")
            SystemProperties.set("sys.parts.net.tcp_ecn", "2")
        }
    }

    fun applySavedSettings(context: Context) {
        val p = prefs(context)
        val preset = p.getString(PREF_PRESET, PRESET_BALANCED) ?: PRESET_BALANCED
        if (preset != PRESET_CUSTOM) {
            if (preset != PRESET_STOCK) applyPreset(context, preset)
            return
        }

        // CPU
        p.getString(PREF_CPU_SCHEDUTIL_PROFILE, null)?.let {
            runCatching { SystemProperties.set("sys.parts.cpu.schedutil_profile", it) }
        }
        p.getString(PREF_CPU_UCLAMP_PROFILE, null)?.let {
            if (isUclampSupported()) runCatching { SystemProperties.set("sys.parts.cpu.uclamp", it) }
        }
        p.getString(PREF_CPU_BG_CPUSET, null)?.let {
            runCatching { SystemProperties.set("sys.parts.cpu.bg_cpuset", it) }
        }
        setCpuCluster(
            context, "little",
            p.getLong(PREF_CPU_LITTLE_MIN, 0L).takeIf { it > 0L },
            p.getLong(PREF_CPU_LITTLE_MAX, 0L).takeIf { it > 0L },
            p.getString(PREF_CPU_LITTLE_GOV, null),
            save = false,
        )
        setCpuCluster(
            context, "big",
            p.getLong(PREF_CPU_BIG_MIN, 0L).takeIf { it > 0L },
            p.getLong(PREF_CPU_BIG_MAX, 0L).takeIf { it > 0L },
            p.getString(PREF_CPU_BIG_GOV, null),
            save = false,
        )
        val primeOffline = p.getBoolean(PREF_CPU_PRIME_OFFLINE, false)
        setPrimeCoreOnline(!primeOffline)
        if (!primeOffline) {
            val primeMax = if (p.getBoolean(PREF_CPU_LIMIT_PRIME, false)) {
                getCappedMaxKhz(POLICY_PRIME, 55)
            } else {
                p.getLong(PREF_CPU_PRIME_MAX, 0L).takeIf { it > 0L }
            }
            setCpuCluster(
                context, "prime",
                p.getLong(PREF_CPU_PRIME_MIN, 0L).takeIf { it > 0L },
                primeMax,
                p.getString(PREF_CPU_PRIME_GOV, null),
                save = false,
            )
        }

        // GPU
        p.getString(PREF_GPU_GOV, null)?.let { setGpuGov(context, it, save = false) }
        p.getLong(PREF_GPU_MIN_HZ, 0L).takeIf { it > 0L }?.let { setGpuMinHz(context, it, save = false) }
        p.getLong(PREF_GPU_MAX_HZ, 0L).takeIf { it > 0L }?.let { setGpuMaxHz(context, it, save = false) }
        if (p.contains(PREF_GPU_IDLE_TIMER)) {
            runCatching { SystemProperties.set("sys.parts.gpu.idle_timer", p.getInt(PREF_GPU_IDLE_TIMER, 80).toString()) }
        }
        if (p.contains(PREF_GPU_THERMAL_PWRLEVEL)) {
            runCatching {
                SystemProperties.set("sys.parts.gpu.thermal_pwrlevel", p.getInt(PREF_GPU_THERMAL_PWRLEVEL, 0).toString())
            }
        }
        if (p.contains(PREF_GPU_NO_NAP)) {
            runCatching { SystemProperties.set("sys.parts.gpu.no_nap", if (p.getBoolean(PREF_GPU_NO_NAP, false)) "1" else "0") }
        }
        if (p.contains(PREF_GPU_BUS_SPLIT)) {
            runCatching { SystemProperties.set("sys.parts.gpu.bus_split", if (p.getBoolean(PREF_GPU_BUS_SPLIT, true)) "1" else "0") }
        }

        // ZRAM & VM
        if (p.contains(PREF_ZRAM_SIZE_MB) || p.contains(PREF_ZRAM_ALGO)) {
            val sz = p.getInt(PREF_ZRAM_SIZE_MB, getZramSizeMb())
            val alg = p.getString(PREF_ZRAM_ALGO, getCurrentZramAlgo()) ?: "lz4"
            runCatching {
                SystemProperties.set("sys.parts.zram.size_mb", sz.toString())
                SystemProperties.set("sys.parts.zram.algorithm", alg)
                SystemProperties.set("sys.parts.zram.apply", "1")
            }
        }
        if (p.contains(PREF_VM_SWAPPINESS)) {
            runCatching { SystemProperties.set("sys.parts.vm.swappiness", p.getInt(PREF_VM_SWAPPINESS, 100).toString()) }
        }
        if (p.contains(PREF_VM_VFS_CACHE)) {
            runCatching { SystemProperties.set("sys.parts.vm.vfs_cache_pressure", p.getInt(PREF_VM_VFS_CACHE, 100).toString()) }
        }
        if (p.contains(PREF_VM_PAGE_CLUSTER)) {
            runCatching { SystemProperties.set("sys.parts.vm.page_cluster", p.getInt(PREF_VM_PAGE_CLUSTER, 0).toString()) }
        }
        p.getString(PREF_VM_DIRTY_PROFILE, null)?.let { profile ->
            val (r, bg) = when (profile) {
                "low" -> "10" to "5"
                "balanced" -> "30" to "15"
                "throughput" -> "40" to "20"
                else -> "20" to "10"
            }
            runCatching {
                SystemProperties.set("sys.parts.vm.dirty_ratio", r)
                SystemProperties.set("sys.parts.vm.dirty_background_ratio", bg)
            }
        }
        if (p.contains(PREF_VM_WATERMARK_SCALE)) {
            runCatching { SystemProperties.set("sys.parts.vm.watermark_scale", p.getInt(PREF_VM_WATERMARK_SCALE, 10).toString()) }
        }

        // I/O & Network
        p.getString(PREF_IO_SCHEDULER, null)?.let { runCatching { SystemProperties.set("sys.parts.io.scheduler", it) } }
        if (p.contains(PREF_IO_READ_AHEAD)) {
            runCatching { SystemProperties.set("sys.parts.io.read_ahead_kb", p.getInt(PREF_IO_READ_AHEAD, 128).toString()) }
        }
        if (p.contains(PREF_IO_STATS)) {
            runCatching { SystemProperties.set("sys.parts.io.iostats", if (p.getBoolean(PREF_IO_STATS, true)) "1" else "0") }
        }
        if (p.contains(PREF_IO_ADD_RANDOM)) {
            runCatching { SystemProperties.set("sys.parts.io.add_random", if (p.getBoolean(PREF_IO_ADD_RANDOM, true)) "1" else "0") }
        }
        p.getString(PREF_NET_TCP, null)?.let { runCatching { SystemProperties.set("sys.parts.net.tcp_congestion", it) } }
        p.getString(PREF_NET_QDISC, null)?.let { runCatching { SystemProperties.set("sys.parts.net.qdisc", it) } }
        if (p.contains(PREF_NET_FASTOPEN)) {
            runCatching { SystemProperties.set("sys.parts.net.tcp_fastopen", p.getInt(PREF_NET_FASTOPEN, 1).toString()) }
        }
        if (p.contains(PREF_NET_TCP_ECN)) {
            runCatching { SystemProperties.set("sys.parts.net.tcp_ecn", if (p.getBoolean(PREF_NET_TCP_ECN, false)) "1" else "2") }
        }
        PowerProfileTileService.requestUpdate(context)
    }

    @JvmStatic
    fun applyOnBoot(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(PREF_AUTO_BATTERY, false)) {
            PowerToolsAutoBatteryService.syncService(context)
        }
        if (p.getBoolean(PREF_HUD_ENABLED, false)) {
            PowerToolsLiveMonitorService.syncService(context)
        }
        if (p.getBoolean(PREF_APPLY_ON_BOOT, false)) {
            applySavedSettings(context)
        }
        AppCpuControl.syncService(context)
    }

    private const val THERMAL_PATH = "/sys/class/thermal"

    // Resolve tsens thermal zones once; skip duplicate *-step zones when *-usr zones exist.
    private val cpuTempFiles: List<File> by lazy { findThermalZoneFiles("cpu-", "cpuss-") }
    private val gpuTempFiles: List<File> by lazy { findThermalZoneFiles("gpuss-") }

    private fun findThermalZoneFiles(vararg prefixes: String): List<File> {
        val matches = runCatching {
            File(THERMAL_PATH)
                .listFiles { _, name -> name.startsWith("thermal_zone") }
                ?.mapNotNull { zone ->
                    val type = runCatching { File(zone, "type").readText().trim() }
                        .getOrDefault("")
                    if (prefixes.any { type.startsWith(it) }) {
                        type to File(zone, "temp")
                    } else {
                        null
                    }
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        val preferred = matches.filterNot { (type, _) -> type.endsWith("-step") }
        return (preferred.ifEmpty { matches }).map { (_, file) -> file }
    }

    private fun readMaxTempC(files: List<File>): Float? =
        files.mapNotNull { file ->
            runCatching { file.readText().trim() }
                .getOrNull()
                ?.toFloatOrNull()
                ?.let { if (it > 1000f) it / 1000f else it }
                ?.takeIf { it in 5f..125f }
        }.maxOrNull()

    fun readLiveMetrics(context: Context): LiveMetrics {
        val am = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val ramTotal = (memInfo.totalMem / (1024L * 1024L)).toInt()
        val ramUsed = ((memInfo.totalMem - memInfo.availMem) / (1024L * 1024L)).toInt().coerceAtLeast(0)

        val gpuFreqs = getGpuFrequenciesHz()
        val gpuMaxMhz = gpuFreqs.lastOrNull()?.let { (it / 1_000_000L).toInt() } ?: 0

        val boardTemp = FileUtils.readOneLine("/sys/class/thermal/thermal_message/board_sensor_temp")
            ?.trim()?.toLongOrNull()?.let { if (it > 1000) it / 1000f else it.toFloat() }
            ?.takeIf { it in 5f..110f }

        val battTemp = ChargeController.readBatteryTempC(context)
        val bm = context.getSystemService(BatteryManager::class.java)
        val rawCur = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        val ma = if (rawCur != Int.MIN_VALUE && abs(rawCur) > 10_000) rawCur / 1000 else rawCur
        val watts = abs(ma * 3.9f / 1000f)

        val zStats = readZramStats()
        val primeOnline = isPrimeCoreOnline()

        return LiveMetrics(
            littleMhz = getCpuCurMhz(POLICY_LITTLE),
            littleMaxMhz = getCpuInfoMaxMhz(POLICY_LITTLE),
            bigMhz = getCpuCurMhz(POLICY_BIG),
            bigMaxMhz = getCpuInfoMaxMhz(POLICY_BIG),
            primeMhz = if (primeOnline) getCpuCurMhz(POLICY_PRIME) else 0,
            primeMaxMhz = getCpuInfoMaxMhz(POLICY_PRIME),
            primeOnline = primeOnline,
            gpuMhz = getGpuCurMhz(),
            gpuMaxMhz = gpuMaxMhz,
            gpuBusyPct = getGpuBusyPercent(),
            ramUsedMb = ramUsed,
            ramTotalMb = ramTotal,
            zramUsedMb = zStats?.origMb?.toInt() ?: 0,
            zramTotalMb = zStats?.diskMb?.toInt() ?: getZramSizeMb(),
            zramStats = zStats,
            batteryTempC = battTemp,
            boardTempC = boardTemp,
            cpuTempC = readMaxTempC(cpuTempFiles),
            gpuTempC = readMaxTempC(gpuTempFiles),
            currentMa = ma,
            watts = watts,
        )
    }
}
