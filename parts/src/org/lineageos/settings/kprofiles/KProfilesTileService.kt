/*
 * SPDX-FileCopyrightText: 2022 CannedShroud
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.kprofiles

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.lineageos.settings.R

/**
 * Quick Settings tile to cycle kernel KProfiles modes:
 * None -> Battery -> Balanced -> Performance -> None.
 */
class KProfilesTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        if (!KProfilesManager.isSupported()) {
            updateTile()
            return
        }
        KProfilesManager.cycleMode(this)
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val supported = KProfilesManager.isSupported()
        tile.label = getString(R.string.kprofiles_title)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_kprofiles)

        if (!supported) {
            tile.subtitle = getString(R.string.kprofiles_unsupported_short)
            tile.state = Tile.STATE_UNAVAILABLE
            tile.updateTile()
            return
        }

        val mode = KProfilesManager.getActiveMode(this)
        tile.subtitle = KProfilesManager.modeLabel(mode)
        tile.state = if (mode == KProfilesManager.MODE_NONE) {
            Tile.STATE_INACTIVE
        } else {
            Tile.STATE_ACTIVE
        }
        tile.updateTile()
    }

    companion object {
        @JvmStatic
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, KProfilesTileService::class.java),
                )
            }
        }
    }
}
