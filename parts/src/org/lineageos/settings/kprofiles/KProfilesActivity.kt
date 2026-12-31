/*
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.kprofiles

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.lineageos.settings.kprofiles.ui.KProfilesScreen
import org.lineageos.settings.touch.TouchPrefs
import org.lineageos.settings.touch.ui.theme.TouchControlTheme

/**
 * Modern Material 3 Expressive UI for KProfiles 3.0.0 on SM8250 (munch).
 */
class KProfilesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var amoledBlack by remember { mutableStateOf(TouchPrefs.isAmoledBlackEnabled(this)) }
            TouchControlTheme(amoledBlack = amoledBlack) {
                KProfilesScreen(
                    amoledBlack = amoledBlack,
                    onToggleAmoled = { enabled ->
                        amoledBlack = enabled
                        TouchPrefs.setAmoledBlackEnabled(this, enabled)
                    },
                    onBack = { finish() },
                )
            }
        }
    }
}
