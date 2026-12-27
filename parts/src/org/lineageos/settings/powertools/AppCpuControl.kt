/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemProperties
import android.os.UserHandle
import org.json.JSONObject

/**
 * Hybrid per-app CPU core control (Option B: top-app cpuset + uclamp profile)
 * and opt-in per-thread CPU core pinning (Option A: taskset via vendor init helper)
 * for SM8250 (0-3 Little / 4-6 Big / 7 Prime).
 */
object AppCpuControl {

    private const val PREF_FILE = "powertools_app_cpu"
    private const val KEY_ENABLED = "master_enabled"
    private const val KEY_RULES = "rules_json"

    // Option B: Per-app cpuset + uclamp profiles
    const val PROFILE_DEFAULT = "default"
    const val PROFILE_BATTERY = "battery"         // top-app 0-3, uclamp battery
    const val PROFILE_BALANCED = "balanced"       // top-app 0-6, uclamp default
    const val PROFILE_GAMING = "gaming"           // top-app 0-7, uclamp performance
    const val PROFILE_PERFORMANCE = "performance" // top-app 4-7, uclamp performance

    // Option A: Common game thread presets (case-insensitive substring match)
    const val THREADS_GAME_DEFAULT = "UnityMain,GameThread,RenderThread,Unreal,NativeThread,GLThread"
    const val THREADS_UNITY = "UnityMain,UnityGfxDevice,RenderThread"
    const val THREADS_UNREAL = "GameThread,RenderThread,RHIThread"
    const val THREADS_ALL = "*"

    const val MASK_LITTLE = "0f"     // 0-3
    const val MASK_BIG = "70"        // 4-6
    const val MASK_PRIME = "80"      // 7
    const val MASK_BIG_PRIME = "f0"  // 4-7
    const val MASK_NO_PRIME = "7f"   // 0-6
    const val MASK_ALL = "ff"        // 0-7

    data class AppCpuRule(
        val packageName: String,
        val profile: String = PROFILE_DEFAULT,
        val threadPinEnabled: Boolean = false,
        val targetMask: String = MASK_BIG_PRIME,
        val workerLittleOnly: Boolean = false,
        val threadPatterns: String = THREADS_GAME_DEFAULT,
    ) {
        fun isDefault(): Boolean = profile == PROFILE_DEFAULT && !threadPinEnabled

        fun profileLabel(): String = when (profile) {
            PROFILE_BATTERY -> "Battery (0-3)"
            PROFILE_BALANCED -> "Balanced (0-6)"
            PROFILE_GAMING -> "Gaming (0-7)"
            PROFILE_PERFORMANCE -> "Perf (4-7)"
            else -> "Default"
        }

        fun shortBadge(): String = when (profile) {
            PROFILE_BATTERY -> "Battery"
            PROFILE_BALANCED -> "Balanced"
            PROFILE_GAMING -> "Gaming"
            PROFILE_PERFORMANCE -> "Perf"
            else -> "Default"
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)

    @JvmStatic
    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        syncService(context)
        if (!enabled) {
            restoreGlobal(context)
        }
    }

    @JvmStatic
    fun getAllRules(context: Context): Map<String, AppCpuRule> {
        val raw = prefs(context).getString(KEY_RULES, null) ?: return emptyMap()
        val result = mutableMapOf<String, AppCpuRule>()
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                val obj = root.optJSONObject(pkg) ?: continue
                val rule = AppCpuRule(
                    packageName = pkg,
                    profile = obj.optString("profile", PROFILE_DEFAULT),
                    threadPinEnabled = obj.optBoolean("pin", false),
                    targetMask = sanitizeMask(obj.optString("mask", MASK_BIG_PRIME)),
                    workerLittleOnly = obj.optBoolean("workerLittle", false),
                    threadPatterns = sanitizeThreads(obj.optString("threads", THREADS_GAME_DEFAULT)),
                )
                if (!rule.isDefault()) {
                    result[pkg] = rule
                }
            }
        }
        return result
    }

    @JvmStatic
    fun getRule(context: Context, packageName: String): AppCpuRule =
        getAllRules(context)[packageName] ?: AppCpuRule(packageName = packageName)

    @JvmStatic
    fun saveRule(context: Context, rule: AppCpuRule) {
        val map = getAllRules(context).toMutableMap()
        if (rule.isDefault()) {
            map.remove(rule.packageName)
        } else {
            map[rule.packageName] = rule.copy(
                targetMask = sanitizeMask(rule.targetMask),
                threadPatterns = sanitizeThreads(rule.threadPatterns),
            )
        }
        persistMap(context, map)
        syncService(context)
    }

    @JvmStatic
    fun forgetPackage(context: Context, packageName: String) {
        val map = getAllRules(context).toMutableMap()
        if (map.remove(packageName) != null) {
            persistMap(context, map)
        }
    }

    private fun persistMap(context: Context, map: Map<String, AppCpuRule>) {
        val root = JSONObject()
        map.forEach { (pkg, rule) ->
            val obj = JSONObject()
                .put("profile", rule.profile)
                .put("pin", rule.threadPinEnabled)
                .put("mask", sanitizeMask(rule.targetMask))
                .put("workerLittle", rule.workerLittleOnly)
                .put("threads", sanitizeThreads(rule.threadPatterns))
            root.put(pkg, obj)
        }
        prefs(context).edit().putString(KEY_RULES, root.toString()).apply()
    }

    @JvmStatic
    fun coresToMask(cores: Set<Int>): String {
        var bits = 0
        for (c in cores) {
            if (c in 0..7) bits = bits or (1 shl c)
        }
        if (bits == 0) return MASK_ALL
        return bits.toString(16).padStart(2, '0')
    }

    @JvmStatic
    fun maskToCores(mask: String): Set<Int> {
        val bits = mask.trim().toIntOrNull(16) ?: 0xff
        val cores = mutableSetOf<Int>()
        for (c in 0..7) {
            if ((bits and (1 shl c)) != 0) cores.add(c)
        }
        return if (cores.isEmpty()) (0..7).toSet() else cores
    }

    @JvmStatic
    fun formatCoresSummary(mask: String): String {
        val cores = maskToCores(mask).sorted()
        if (cores.size == 8) return "0-7"
        val ranges = mutableListOf<String>()
        var i = 0
        while (i < cores.size) {
            val start = cores[i]
            var end = start
            while (i + 1 < cores.size && cores[i + 1] == end + 1) {
                end = cores[i + 1]
                i++
            }
            ranges.add(if (start == end) "$start" else "$start-$end")
            i++
        }
        return ranges.joinToString(",")
    }

    fun sanitizeMask(raw: String): String {
        val clean = raw.trim().lowercase().removePrefix("0x").filter { it in '0'..'9' || it in 'a'..'f' }
        val value = clean.toIntOrNull(16)?.and(0xff) ?: 0xf0
        val safe = if (value == 0) 0xff else value
        return safe.toString(16).padStart(2, '0')
    }

    fun sanitizeThreads(raw: String): String {
        val cleaned = raw.split(",")
            .map { part -> part.trim().filter { it.isLetterOrDigit() || it in "_.-*" } }
            .filter { it.isNotEmpty() }
            .joinToString(",")
        return cleaned.ifEmpty { THREADS_GAME_DEFAULT }
    }

    private fun sanitizePackage(pkg: String): String =
        pkg.filter { it.isLetterOrDigit() || it == '.' || it == '_' }

    @JvmStatic
    fun applyOptionB(context: Context, rule: AppCpuRule) {
        val (cpuset, uclamp) = when (rule.profile) {
            PROFILE_BATTERY -> "0-3" to "battery"
            PROFILE_BALANCED -> "0-6" to "default"
            PROFILE_GAMING -> "0-7" to "performance"
            PROFILE_PERFORMANCE -> "4-7" to "performance"
            else -> {
                restoreGlobal(context)
                return
            }
        }
        runCatching { SystemProperties.set("sys.parts.cpu.top_cpuset", cpuset) }
        if (PowerToolsManager.isUclampSupported()) {
            runCatching { SystemProperties.set("sys.parts.cpu.uclamp", uclamp) }
        }
    }

    @JvmStatic
    fun applyThreadPinning(rule: AppCpuRule) {
        if (!rule.threadPinEnabled) return
        val pkg = sanitizePackage(rule.packageName)
        if (pkg.isEmpty()) return
        val mask = sanitizeMask(rule.targetMask)
        val threads = sanitizeThreads(rule.threadPatterns)
        val workerMask = if (rule.workerLittleOnly) MASK_LITTLE else ""
        runCatching {
            SystemProperties.set("sys.parts.affinity.pkg", pkg)
            SystemProperties.set("sys.parts.affinity.mask", mask)
            SystemProperties.set("sys.parts.affinity.threads", threads)
            SystemProperties.set("sys.parts.affinity.worker_mask", workerMask)
            SystemProperties.set("sys.parts.affinity.apply", "1")
        }
    }

    @JvmStatic
    fun restoreGlobal(context: Context) {
        runCatching { SystemProperties.set("sys.parts.cpu.top_cpuset", "0-7") }
        if (PowerToolsManager.isUclampSupported()) {
            val saved = PowerToolsManager.prefs(context)
                .getString(PowerToolsManager.PREF_CPU_UCLAMP_PROFILE, "default") ?: "default"
            runCatching { SystemProperties.set("sys.parts.cpu.uclamp", saved) }
        }
    }

    @JvmStatic
    fun syncService(context: Context) {
        val intent = Intent(context, AppCpuControlService::class.java)
        val shouldRun = isEnabled(context) && getAllRules(context).isNotEmpty()
        runCatching {
            if (shouldRun) {
                context.startServiceAsUser(intent, UserHandle.CURRENT)
            } else {
                context.stopServiceAsUser(intent, UserHandle.CURRENT)
            }
        }
    }
}
