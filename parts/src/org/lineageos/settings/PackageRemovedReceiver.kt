/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.lineageos.settings.charge.ChargeController
import org.lineageos.settings.powertools.AppCpuControl
import org.lineageos.settings.refreshrate.RefreshUtils
import org.lineageos.settings.resolution.SmartResolutionUtils
import org.lineageos.settings.saturation.SaturationController
import org.lineageos.settings.thermal.ThermalUtils
import org.lineageos.settings.touch.TouchPrefs

/**
 * Clears stale per-app overrides across all XiaomiParts modules when a package is
 * fully uninstalled (updates do not send ACTION_PACKAGE_FULLY_REMOVED), preventing
 * a future app reusing the same package name from inheriting old profiles.
 * Adapted from PocoF3Releases/device_xiaomi_sm8250-common.
 */
class PackageRemovedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_PACKAGE_FULLY_REMOVED) return
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg.isEmpty()) return

        runCatching { ThermalUtils(context).clearPackageOverride(pkg) }
        runCatching { RefreshUtils(context).setRateForPackage(pkg, RefreshUtils.RATE_DEFAULT) }
        runCatching {
            TouchPrefs.resetProfile(context, pkg)
            TouchPrefs.removeCustomPackage(context, pkg)
            TouchPrefs.setHtsrAppEnabled(context, pkg, false)
        }
        runCatching { ChargeController.setBypassAppSelected(context, pkg, false) }
        runCatching { SaturationController.setAppDisabled(context, pkg, false) }
        runCatching { SmartResolutionUtils.forgetPackage(context, pkg) }
        runCatching { AppCpuControl.forgetPackage(context, pkg) }
    }
}
