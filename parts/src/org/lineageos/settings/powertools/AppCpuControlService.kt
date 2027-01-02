/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import android.app.ActivityTaskManager
import android.app.IActivityTaskManager
import android.app.Service
import android.app.TaskStackListener
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Monitors foreground app transitions and applies PowerTools per-app CPU core
 * control (top-app cpuset + uclamp) and opt-in thread pinning via init helper.
 */
class AppCpuControlService : Service() {

    private var atm: IActivityTaskManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastPkg: String = ""
    private var activeRule: AppCpuControl.AppCpuRule? = null

    private val reapplyRunnable = object : Runnable {
        override fun run() {
            val rule = activeRule ?: return
            if (!AppCpuControl.isEnabled(this@AppCpuControlService)) {
                stopSelf()
                return
            }
            if (rule.profile != AppCpuControl.PROFILE_DEFAULT) {
                AppCpuControl.applyOptionB(this@AppCpuControlService, rule)
            }
            if (rule.threadPinEnabled) {
                AppCpuControl.applyThreadPinning(rule)
            }
            handler.postDelayed(this, REAPPLY_INTERVAL_MS)
        }
    }

    private val taskListener = object : TaskStackListener() {
        override fun onTaskStackChanged() {
            handler.post { applyForForeground() }
        }
    }

    private fun applyForForeground() {
        if (!AppCpuControl.isEnabled(this)) {
            stopSelf()
            return
        }
        val focused = runCatching { atm?.focusedRootTaskInfo }.getOrNull()
        val pkg = focused?.topActivity?.packageName ?: return
        if (pkg == lastPkg) return
        lastPkg = pkg

        cancelPendingReapply()

        val rule = AppCpuControl.getAllRules(this)[pkg]
        if (rule == null || rule.isDefault()) {
            AppCpuControl.restoreGlobal(this)
            return
        }

        activeRule = rule

        // Option B: apply top-app cpuset + uclamp immediately
        if (rule.profile != AppCpuControl.PROFILE_DEFAULT) {
            AppCpuControl.applyOptionB(this, rule)
        } else {
            AppCpuControl.restoreGlobal(this)
        }

        // Option A: pin matching threads now + re-apply for late-spawning game threads
        if (rule.threadPinEnabled) {
            AppCpuControl.applyThreadPinning(rule)
            handler.postDelayed({ applyIfStillActive(pkg, rule) }, 1500L)
            handler.postDelayed({ applyIfStillActive(pkg, rule) }, 5000L)
        }

        // Keep cpuset/uclamp and thread affinity enforced while the app stays foreground
        handler.postDelayed(reapplyRunnable, REAPPLY_INTERVAL_MS)
    }

    private fun applyIfStillActive(pkg: String, rule: AppCpuControl.AppCpuRule) {
        if (lastPkg == pkg && activeRule != null && AppCpuControl.isEnabled(this)) {
            if (rule.profile != AppCpuControl.PROFILE_DEFAULT) {
                AppCpuControl.applyOptionB(this, rule)
            }
            if (rule.threadPinEnabled) {
                AppCpuControl.applyThreadPinning(rule)
            }
        }
    }

    private fun cancelPendingReapply() {
        activeRule = null
        handler.removeCallbacksAndMessages(null)
    }

    override fun onCreate() {
        super.onCreate()
        atm = runCatching { ActivityTaskManager.getService() }.getOrNull()
        runCatching { atm?.registerTaskStackListener(taskListener) }
        applyForForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!AppCpuControl.isEnabled(this) || AppCpuControl.getAllRules(this).isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        lastPkg = ""
        applyForForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        cancelPendingReapply()
        runCatching { atm?.unregisterTaskStackListener(taskListener) }
        AppCpuControl.restoreGlobal(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val REAPPLY_INTERVAL_MS = 5_000L
    }
}
