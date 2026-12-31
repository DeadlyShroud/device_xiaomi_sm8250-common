/*
 * SPDX-FileCopyrightText: 2022 CannedShroud
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.kprofiles

import android.content.Context
import android.content.Intent
import android.os.SystemProperties
import android.os.UserHandle
import androidx.preference.PreferenceManager
import org.lineageos.settings.powertools.PowerToolsManager
import org.lineageos.settings.utils.FileUtils

data class KProfilesSnapshot(
    val supported: Boolean,
    val autoSupported: Boolean,
    val activeMode: Int,
    val autoEnabled: Boolean,
    val syncPowerTools: Boolean,
    val littleMaxMhz: Int?,
    val bigMaxMhz: Int?,
    val primeMaxMhz: Int?,
)

/**
 * Controller for the SM8250 e404-4.19 KProfiles 3.0.0 driver.
 *
 * Uses root init property triggers (sys.parts.kprofiles.*) defined in
 * rootdir/etc/init.xiaomi.rc so XiaomiParts stays SELinux-clean without
 * direct write access to /sys/module/kprofiles/parameters/*.
 */
object KProfilesManager {
    const val MODE_NONE = 0
    const val MODE_BATTERY = 1
    const val MODE_BALANCED = 2
    const val MODE_PERFORMANCE = 3

    // Exact paths exposed by e404-4.19 drivers/misc/kprofiles.c
    const val NODE_MODE = "/sys/module/kprofiles/parameters/mode"
    const val NODE_AUTO = "/sys/module/kprofiles/parameters/auto_kprofiles"

    private const val PROP_MODE = "sys.parts.kprofiles.mode"
    private const val PROP_AUTO = "sys.parts.kprofiles.auto"

    private const val POLICY_LITTLE_MAX = "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq"
    private const val POLICY_BIG_MAX = "/sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq"
    private const val POLICY_PRIME_MAX = "/sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq"

    const val PREF_MODE = "kprofiles_mode"
    const val PREF_AUTO = "kprofiles_auto"
    const val PREF_SYNC_POWERTOOLS = "kprofiles_sync_powertools"

    const val ACTION_MODE_CHANGED = "org.lineageos.settings.kprofiles.ACTION_MODE_CHANGED"

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    fun isSupported(): Boolean = FileUtils.fileExists(NODE_MODE)

    fun isAutoSupported(): Boolean = FileUtils.fileExists(NODE_AUTO)

    fun getSavedMode(context: Context): Int =
        prefs(context).getInt(PREF_MODE, MODE_NONE).coerceIn(MODE_NONE, MODE_PERFORMANCE)

    fun isAutoSaved(context: Context): Boolean =
        prefs(context).getBoolean(PREF_AUTO, true)

    fun isSyncPowerToolsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(PREF_SYNC_POWERTOOLS, false)

    fun setSyncPowerToolsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(PREF_SYNC_POWERTOOLS, enabled).apply()
        if (enabled && isSupported()) {
            applyPowerToolsPreset(context, getActiveMode(context))
        }
    }

    fun getActiveMode(context: Context): Int {
        if (isSupported()) {
            val raw = FileUtils.readOneLine(NODE_MODE)?.trim()
            raw?.toIntOrNull()?.let { if (it in MODE_NONE..MODE_PERFORMANCE) return it }
        }
        return getSavedMode(context)
    }

    fun isAutoEnabled(context: Context): Boolean {
        if (isAutoSupported()) {
            val raw = FileUtils.readOneLine(NODE_AUTO)?.trim()
            if (raw != null) {
                return raw.equals("Y", ignoreCase = true) || raw == "1" || raw.equals("true", ignoreCase = true)
            }
        }
        return isAutoSaved(context)
    }

    fun setMode(context: Context, mode: Int, notify: Boolean = true) {
        val clamped = mode.coerceIn(MODE_NONE, MODE_PERFORMANCE)
        prefs(context).edit().putInt(PREF_MODE, clamped).apply()
        if (isSupported()) {
            runCatching { SystemProperties.set(PROP_MODE, clamped.toString()) }
        }
        if (isSyncPowerToolsEnabled(context)) {
            applyPowerToolsPreset(context, clamped)
        }
        if (notify) {
            broadcastChanged(context)
            KProfilesTileService.requestUpdate(context)
        }
    }

    fun setAutoEnabled(context: Context, enabled: Boolean, notify: Boolean = true) {
        prefs(context).edit().putBoolean(PREF_AUTO, enabled).apply()
        if (isAutoSupported()) {
            // Linux module_param(bool) expects Y/N
            runCatching { SystemProperties.set(PROP_AUTO, if (enabled) "Y" else "N") }
        }
        if (notify) {
            broadcastChanged(context)
        }
    }

    fun cycleMode(context: Context): Int {
        val next = (getActiveMode(context) + 1) % 4
        setMode(context, next)
        return next
    }

    @JvmStatic
    fun restoreOnBoot(context: Context) {
        if (!isSupported()) return
        setAutoEnabled(context, isAutoSaved(context), notify = false)
        setMode(context, getSavedMode(context), notify = true)
    }

    fun readSnapshot(context: Context): KProfilesSnapshot = KProfilesSnapshot(
        supported = isSupported(),
        autoSupported = isAutoSupported(),
        activeMode = getActiveMode(context),
        autoEnabled = isAutoEnabled(context),
        syncPowerTools = isSyncPowerToolsEnabled(context),
        littleMaxMhz = readMhz(POLICY_LITTLE_MAX),
        bigMaxMhz = readMhz(POLICY_BIG_MAX),
        primeMaxMhz = readMhz(POLICY_PRIME_MAX),
    )

    private fun readMhz(path: String): Int? =
        FileUtils.readOneLine(path)?.trim()?.toIntOrNull()?.div(1000)

    private fun applyPowerToolsPreset(context: Context, mode: Int) {
        val preset = when (mode) {
            MODE_BATTERY -> PowerToolsManager.PRESET_BATTERY
            MODE_BALANCED -> PowerToolsManager.PRESET_BALANCED
            MODE_PERFORMANCE -> PowerToolsManager.PRESET_PERFORMANCE
            else -> PowerToolsManager.PRESET_STOCK
        }
        runCatching { PowerToolsManager.applyPreset(context, preset) }
    }

    private fun broadcastChanged(context: Context) {
        runCatching {
            val intent = Intent(ACTION_MODE_CHANGED).apply {
                setPackage(context.packageName)
            }
            context.sendBroadcastAsUser(intent, UserHandle.CURRENT)
        }
    }

    fun modeLabel(mode: Int): String = when (mode) {
        MODE_BATTERY -> "Battery"
        MODE_BALANCED -> "Balanced"
        MODE_PERFORMANCE -> "Performance"
        else -> "None"
    }
}
