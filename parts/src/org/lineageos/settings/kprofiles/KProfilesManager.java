/*
 * SPDX-FileCopyrightText: 2022 CannedShroud
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.kprofiles;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemProperties;
import android.os.UserHandle;
import androidx.preference.PreferenceManager;
import org.lineageos.settings.powertools.PowerToolsManager;
import org.lineageos.settings.utils.FileUtils;

/**
 * Controller for the SM8250 e404-4.19 KProfiles 3.0.0 driver.
 *
 * Uses root init property triggers (sys.parts.kprofiles.*) defined in
 * rootdir/etc/init.xiaomi.rc so XiaomiParts stays SELinux-clean without
 * direct write access to /sys/module/kprofiles/parameters/*.
 */
public final class KProfilesManager {
    public static final int MODE_NONE = 0;
    public static final int MODE_BATTERY = 1;
    public static final int MODE_BALANCED = 2;
    public static final int MODE_PERFORMANCE = 3;

    // Exact paths exposed by e404-4.19 drivers/misc/kprofiles.c
    public static final String NODE_MODE = "/sys/module/kprofiles/parameters/mode";
    public static final String NODE_AUTO = "/sys/module/kprofiles/parameters/auto_kprofiles";

    private static final String PROP_MODE = "sys.parts.kprofiles.mode";
    private static final String PROP_AUTO = "sys.parts.kprofiles.auto";

    private static final String POLICY_LITTLE_MAX =
            "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq";
    private static final String POLICY_BIG_MAX =
            "/sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq";
    private static final String POLICY_PRIME_MAX =
            "/sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq";

    public static final String PREF_MODE = "kprofiles_mode";
    public static final String PREF_AUTO = "kprofiles_auto";
    public static final String PREF_SYNC_POWERTOOLS = "kprofiles_sync_powertools";

    public static final String ACTION_MODE_CHANGED =
            "org.lineageos.settings.kprofiles.ACTION_MODE_CHANGED";

    private KProfilesManager() {}

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
    }

    private static int clampMode(int mode) {
        if (mode < MODE_NONE) return MODE_NONE;
        if (mode > MODE_PERFORMANCE) return MODE_PERFORMANCE;
        return mode;
    }

    public static boolean isSupported() {
        return FileUtils.fileExists(NODE_MODE);
    }

    public static boolean isAutoSupported() {
        return FileUtils.fileExists(NODE_AUTO);
    }

    public static int getSavedMode(Context context) {
        return clampMode(prefs(context).getInt(PREF_MODE, MODE_NONE));
    }

    public static boolean isAutoSaved(Context context) {
        return prefs(context).getBoolean(PREF_AUTO, true);
    }

    public static boolean isSyncPowerToolsEnabled(Context context) {
        return prefs(context).getBoolean(PREF_SYNC_POWERTOOLS, false);
    }

    public static void setSyncPowerToolsEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(PREF_SYNC_POWERTOOLS, enabled).apply();
        if (enabled && isSupported()) {
            applyPowerToolsPreset(context, getActiveMode(context));
        }
    }

    public static int getActiveMode(Context context) {
        if (isSupported()) {
            String raw = FileUtils.readOneLine(NODE_MODE);
            if (raw != null) {
                try {
                    int parsed = Integer.parseInt(raw.trim());
                    if (parsed >= MODE_NONE && parsed <= MODE_PERFORMANCE) {
                        return parsed;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return getSavedMode(context);
    }

    public static boolean isAutoEnabled(Context context) {
        if (isAutoSupported()) {
            String raw = FileUtils.readOneLine(NODE_AUTO);
            if (raw != null) {
                String trimmed = raw.trim();
                return "Y".equalsIgnoreCase(trimmed)
                        || "1".equals(trimmed)
                        || "true".equalsIgnoreCase(trimmed);
            }
        }
        return isAutoSaved(context);
    }

    public static void setMode(Context context, int mode) {
        setMode(context, mode, true);
    }

    public static void setMode(Context context, int mode, boolean notify) {
        int clamped = clampMode(mode);
        prefs(context).edit().putInt(PREF_MODE, clamped).apply();
        if (isSupported()) {
            try {
                SystemProperties.set(PROP_MODE, Integer.toString(clamped));
            } catch (Throwable ignored) {
            }
        }
        if (isSyncPowerToolsEnabled(context)) {
            applyPowerToolsPreset(context, clamped);
        }
        if (notify) {
            broadcastChanged(context);
            KProfilesTileService.requestUpdate(context);
        }
    }

    public static void setAutoEnabled(Context context, boolean enabled) {
        setAutoEnabled(context, enabled, true);
    }

    public static void setAutoEnabled(Context context, boolean enabled, boolean notify) {
        prefs(context).edit().putBoolean(PREF_AUTO, enabled).apply();
        if (isAutoSupported()) {
            // Linux module_param(bool) expects Y/N
            try {
                SystemProperties.set(PROP_AUTO, enabled ? "Y" : "N");
            } catch (Throwable ignored) {
            }
        }
        if (notify) {
            broadcastChanged(context);
        }
    }

    public static int cycleMode(Context context) {
        int next = (getActiveMode(context) + 1) % 4;
        setMode(context, next, true);
        return next;
    }

    public static void restoreOnBoot(Context context) {
        if (!isSupported()) return;
        setAutoEnabled(context, isAutoSaved(context), false);
        setMode(context, getSavedMode(context), true);
    }

    public static KProfilesSnapshot readSnapshot(Context context) {
        return new KProfilesSnapshot(
                isSupported(),
                isAutoSupported(),
                getActiveMode(context),
                isAutoEnabled(context),
                isSyncPowerToolsEnabled(context),
                readMhz(POLICY_LITTLE_MAX),
                readMhz(POLICY_BIG_MAX),
                readMhz(POLICY_PRIME_MAX));
    }

    private static int readMhz(String path) {
        String raw = FileUtils.readOneLine(path);
        if (raw == null) return -1;
        try {
            int khz = Integer.parseInt(raw.trim());
            return khz > 0 ? khz / 1000 : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static void applyPowerToolsPreset(Context context, int mode) {
        final String preset;
        switch (mode) {
            case MODE_BATTERY:
                preset = PowerToolsManager.PRESET_BATTERY;
                break;
            case MODE_BALANCED:
                preset = PowerToolsManager.PRESET_BALANCED;
                break;
            case MODE_PERFORMANCE:
                preset = PowerToolsManager.PRESET_PERFORMANCE;
                break;
            default:
                preset = PowerToolsManager.PRESET_STOCK;
                break;
        }
        try {
            PowerToolsManager.applyPreset(context, preset);
        } catch (Throwable ignored) {
        }
    }

    private static void broadcastChanged(Context context) {
        try {
            Intent intent = new Intent(ACTION_MODE_CHANGED);
            intent.setPackage(context.getPackageName());
            context.sendBroadcastAsUser(intent, UserHandle.CURRENT);
        } catch (Throwable ignored) {
        }
    }

    public static String modeLabel(int mode) {
        switch (mode) {
            case MODE_BATTERY:
                return "Battery";
            case MODE_BALANCED:
                return "Balanced";
            case MODE_PERFORMANCE:
                return "Performance";
            default:
                return "None";
        }
    }
}
