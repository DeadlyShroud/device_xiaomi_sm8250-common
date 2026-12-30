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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-app CPU core control (top-app cpuset + uclamp profile) and opt-in
 * multi-rule per-thread CPU core pinning (taskset via vendor init helper)
 * for SM8250 (0-3 Little / 4-6 Big / 7 Prime).
 */
object AppCpuControl {

    private const val PREF_FILE = "powertools_app_cpu"
    private const val KEY_ENABLED = "master_enabled"
    private const val KEY_RULES = "rules_json"

    const val MAX_THREAD_RULES = 16

    // Per-app cpuset + uclamp profiles
    const val PROFILE_DEFAULT = "default"
    const val PROFILE_BATTERY = "battery"         // top-app 0-3, uclamp battery
    const val PROFILE_BALANCED = "balanced"       // top-app 0-6, uclamp default
    const val PROFILE_GAMING = "gaming"           // top-app 0-7, uclamp performance
    const val PROFILE_PERFORMANCE = "performance" // top-app 4-7, uclamp performance

    // Common core masks (SM8250: 0-3 Little, 4-6 Big, 7 Prime)
    const val MASK_LITTLE = "0f"     // 0-3
    const val MASK_BIG = "70"        // 4-6
    const val MASK_PRIME = "80"      // 7
    const val MASK_BIG_PRIME = "f0"  // 4-7
    const val MASK_NO_PRIME = "7f"   // 0-6
    const val MASK_ALL = "ff"        // 0-7

    // Multi-rule thread pinning templates (first match wins)
    val TEMPLATE_GAME: List<ThreadRule> = listOf(
        ThreadRule(pattern = "UnityMain,GameThread", mask = MASK_PRIME),
        ThreadRule(pattern = "RenderThread,RHIThread,GLThread", mask = MASK_BIG),
        ThreadRule(pattern = "Job.Worker,AudioTrack", mask = MASK_LITTLE),
    )

    val TEMPLATE_UNITY: List<ThreadRule> = listOf(
        ThreadRule(pattern = "UnityMain", mask = MASK_PRIME),
        ThreadRule(pattern = "UnityGfxDevice,RenderThread", mask = MASK_BIG),
        ThreadRule(pattern = "Job.Worker,UnityPreload,Audio", mask = MASK_LITTLE),
    )

    val TEMPLATE_UNREAL: List<ThreadRule> = listOf(
        ThreadRule(pattern = "GameThread", mask = MASK_PRIME),
        ThreadRule(pattern = "RenderThread,RHIThread", mask = MASK_BIG),
        ThreadRule(pattern = "TaskGraph,Audio", mask = MASK_LITTLE),
    )

    val TEMPLATE_ALL_BIG_PRIME: List<ThreadRule> = listOf(
        ThreadRule(pattern = "*", mask = MASK_BIG_PRIME),
    )

    data class ThreadRule(
        val pattern: String,
        val mask: String = MASK_BIG_PRIME,
    )

    data class AppCpuRule(
        val packageName: String,
        val profile: String = PROFILE_DEFAULT,
        val threadPinEnabled: Boolean = false,
        val threadRules: List<ThreadRule> = TEMPLATE_GAME,
        val workerLittleOnly: Boolean = false,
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

        fun summaryLine(): String =
            threadRules.joinToString(", ") { "${it.pattern}→${formatCoresSummary(it.mask)}" }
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
                val parsedRules = mutableListOf<ThreadRule>()
                val arr = obj.optJSONArray("rules")
                if (arr != null) {
                    for (i in 0 until arr.length().coerceAtMost(MAX_THREAD_RULES)) {
                        val rObj = arr.optJSONObject(i) ?: continue
                        val pat = sanitizePattern(rObj.optString("p", ""))
                        if (pat.isNotEmpty()) {
                            parsedRules.add(ThreadRule(pat, sanitizeMask(rObj.optString("m", MASK_BIG_PRIME))))
                        }
                    }
                } else {
                    // Migrate legacy single-mask rule format
                    val legacyThreads = sanitizePattern(obj.optString("threads", ""))
                    if (legacyThreads.isNotEmpty()) {
                        parsedRules.add(
                            ThreadRule(legacyThreads, sanitizeMask(obj.optString("mask", MASK_BIG_PRIME))),
                        )
                    }
                }

                val rule = AppCpuRule(
                    packageName = pkg,
                    profile = obj.optString("profile", PROFILE_DEFAULT),
                    threadPinEnabled = obj.optBoolean("pin", false),
                    threadRules = if (parsedRules.isNotEmpty()) parsedRules else TEMPLATE_GAME,
                    workerLittleOnly = obj.optBoolean("workerLittle", false),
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
            val cleanedRules = rule.threadRules
                .map { ThreadRule(sanitizePattern(it.pattern), sanitizeMask(it.mask)) }
                .filter { it.pattern.isNotEmpty() }
                .take(MAX_THREAD_RULES)
            map[rule.packageName] = rule.copy(
                threadRules = if (cleanedRules.isNotEmpty()) cleanedRules else TEMPLATE_GAME,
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
            val arr = JSONArray()
            rule.threadRules.take(MAX_THREAD_RULES).forEach { tr ->
                val pat = sanitizePattern(tr.pattern)
                if (pat.isNotEmpty()) {
                    arr.put(
                        JSONObject()
                            .put("p", pat)
                            .put("m", sanitizeMask(tr.mask)),
                    )
                }
            }
            val obj = JSONObject()
                .put("profile", rule.profile)
                .put("pin", rule.threadPinEnabled)
                .put("workerLittle", rule.workerLittleOnly)
                .put("rules", arr)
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

    fun sanitizePattern(raw: String): String =
        raw.split(",")
            .map { part -> part.trim().filter { it.isLetterOrDigit() || it in "_.-*" } }
            .filter { it.isNotEmpty() }
            .joinToString(",")
            .take(80) // Leave room for ":ff" inside Android's 91-char property limit

    data class ImportResult(
        val appsUpdated: Int,
        val rulesImported: Int,
        val skippedLines: Int,
    )

    data class ParsedConfig(
        val rulesByPkg: Map<String, List<ThreadRule>>,
        val skippedLines: Int,
    )

    /**
     * Parses core specs such as "6-7", "0-3,7", "4", or hex "0xf0" into a 2-char hex mask.
     */
    @JvmStatic
    fun parseCoresSpec(raw: String): String? {
        val spec = raw.trim().lowercase()
        if (spec.isEmpty()) return null
        if (spec.startsWith("0x")) {
            val hex = spec.removePrefix("0x").filter { it in '0'..'9' || it in 'a'..'f' }
            val value = hex.toIntOrNull(16)?.and(0xff) ?: return null
            if (value == 0) return null
            return value.toString(16).padStart(2, '0')
        }
        val cores = mutableSetOf<Int>()
        for (token in spec.split(",")) {
            val t = token.trim()
            if (t.isEmpty()) continue
            if (t.contains("-")) {
                val bounds = t.split("-", limit = 2)
                val start = bounds[0].trim().toIntOrNull() ?: return null
                val end = bounds[1].trim().toIntOrNull() ?: return null
                if (start !in 0..7 || end !in 0..7) return null
                val lo = minOf(start, end)
                val hi = maxOf(start, end)
                for (c in lo..hi) cores.add(c)
            } else {
                val core = t.toIntOrNull() ?: return null
                if (core !in 0..7) return null
                cores.add(core)
            }
        }
        if (cores.isEmpty()) return null
        return coresToMask(cores)
    }

    /**
     * Parses Scene / AppOpt style lines:
     *   com.pubg.imobile{RenderThread*}=5-6
     * When [defaultPkg] is provided, also accepts shorthand:
     *   {RenderThread*}=5-6   or   RenderThread*=5-6
     */
    @JvmStatic
    fun parseConfigLines(text: String, defaultPkg: String? = null): ParsedConfig {
        val map = linkedMapOf<String, MutableList<ThreadRule>>()
        var skipped = 0
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue
            val eqIdx = line.lastIndexOf('=')
            if (eqIdx <= 0 || eqIdx >= line.lastIndex) {
                skipped++
                continue
            }
            val lhs = line.substring(0, eqIdx).trim()
            val rhs = line.substring(eqIdx + 1).trim()
            val mask = parseCoresSpec(rhs)
            if (mask == null) {
                skipped++
                continue
            }

            val openIdx = lhs.indexOf('{')
            val closeIdx = lhs.lastIndexOf('}')
            val pkg: String
            val patternRaw: String
            if (openIdx >= 0 && closeIdx > openIdx) {
                val parsedPkg = sanitizePackage(lhs.substring(0, openIdx).trim())
                pkg = parsedPkg.ifEmpty { defaultPkg?.let { sanitizePackage(it) } ?: "" }
                patternRaw = lhs.substring(openIdx + 1, closeIdx)
            } else if (defaultPkg != null) {
                pkg = sanitizePackage(defaultPkg)
                patternRaw = lhs
            } else {
                skipped++
                continue
            }

            val pattern = sanitizePattern(patternRaw)
            if (pkg.isEmpty() || pattern.isEmpty()) {
                skipped++
                continue
            }

            val list = map.getOrPut(pkg) { mutableListOf() }
            if (list.size < MAX_THREAD_RULES) {
                list.add(ThreadRule(pattern = pattern, mask = mask))
            } else {
                skipped++
            }
        }
        return ParsedConfig(rulesByPkg = map, skippedLines = skipped)
    }

    @JvmStatic
    fun importConfigLines(context: Context, text: String, defaultPkg: String? = null): ImportResult {
        val parsed = parseConfigLines(text, defaultPkg)
        if (parsed.rulesByPkg.isEmpty()) {
            return ImportResult(0, 0, parsed.skippedLines)
        }
        var totalRules = 0
        parsed.rulesByPkg.forEach { (pkg, newRules) ->
            val existing = getRule(context, pkg)
            saveRule(
                context,
                existing.copy(
                    threadPinEnabled = true,
                    threadRules = newRules.take(MAX_THREAD_RULES),
                ),
            )
            totalRules += newRules.size
        }
        return ImportResult(parsed.rulesByPkg.size, totalRules, parsed.skippedLines)
    }

    @JvmStatic
    fun exportRuleLines(rule: AppCpuRule): String =
        rule.threadRules.joinToString("\n") { tr ->
            "${rule.packageName}{${tr.pattern}}=${formatCoresSummary(tr.mask)}"
        }

    private fun sanitizePackage(pkg: String): String =
        pkg.filter { it.isLetterOrDigit() || it == '.' || it == '_' }

    private fun profileMask(profile: String): Int = when (profile) {
        PROFILE_BATTERY -> 0x0F   // 0-3
        PROFILE_BALANCED -> 0x7F  // 0-6
        PROFILE_GAMING -> 0xFF    // 0-7
        PROFILE_PERFORMANCE -> 0xF0 // 4-7
        else -> 0xFF
    }

    private fun maskToCpuset(mask: Int): String {
        val bits = mask and 0xFF
        if (bits == 0) return "0-7"
        val parts = mutableListOf<String>()
        var i = 0
        while (i < 8) {
            if ((bits and (1 shl i)) != 0) {
                val start = i
                while (i + 1 < 8 && (bits and (1 shl (i + 1))) != 0) i++
                parts.add(if (start == i) "$start" else "$start-$i")
            }
            i++
        }
        return parts.joinToString(",")
    }

    @JvmStatic
    fun applyOptionB(context: Context, rule: AppCpuRule) {
        val uclamp = when (rule.profile) {
            PROFILE_BATTERY -> "battery"
            PROFILE_BALANCED -> "default"
            PROFILE_GAMING -> "performance"
            PROFILE_PERFORMANCE -> "performance"
            else -> {
                restoreGlobal(context)
                return
            }
        }
        var allowedMask = profileMask(rule.profile)
        if (rule.threadPinEnabled) {
            rule.threadRules.forEach { tr ->
                val m = sanitizeMask(tr.mask).toIntOrNull(16) ?: 0
                if (tr.pattern.isNotBlank() && m != 0) allowedMask = allowedMask or m
            }
            if (rule.workerLittleOnly) allowedMask = allowedMask or 0x0F
        }
        val cpuset = maskToCpuset(allowedMask)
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
        val activeRules = rule.threadRules
            .map { ThreadRule(sanitizePattern(it.pattern), sanitizeMask(it.mask)) }
            .filter { it.pattern.isNotEmpty() }
            .take(MAX_THREAD_RULES)
        val workerMask = if (rule.workerLittleOnly) MASK_LITTLE else ""
        if (activeRules.isEmpty() && workerMask.isEmpty()) return

        runCatching {
            SystemProperties.set("sys.parts.affinity.pkg", pkg)
            SystemProperties.set("sys.parts.affinity.count", activeRules.size.toString())
            for (i in 0 until MAX_THREAD_RULES) {
                val value = if (i < activeRules.size) {
                    "${activeRules[i].pattern}:${activeRules[i].mask}"
                } else {
                    ""
                }
                SystemProperties.set("sys.parts.affinity.r$i", value)
            }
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
