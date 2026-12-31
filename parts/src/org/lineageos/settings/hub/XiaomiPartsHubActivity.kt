/*
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.hub

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.lineageos.settings.alarm.PowerOffAlarmActivity
import org.lineageos.settings.battery.BatteryHealthActivity
import org.lineageos.settings.charge.ChargeActivity
import org.lineageos.settings.dirac.DiracActivity
import org.lineageos.settings.display.DcDimmingSettingsActivity
import org.lineageos.settings.hbm.HBMActivity
import org.lineageos.settings.kcal.KcalActivity
import org.lineageos.settings.kprofiles.KProfilesActivity
import org.lineageos.settings.pocket.PocketModeActivity
import org.lineageos.settings.powertools.PowerToolsActivity
import org.lineageos.settings.refreshrate.RefreshActivity
import org.lineageos.settings.resolution.SmartResolutionActivity
import org.lineageos.settings.saturation.SaturationActivity
import org.lineageos.settings.speaker.ClearSpeakerActivity
import org.lineageos.settings.thermal.ThermalActivity
import org.lineageos.settings.thermaleditor.ThermalConfigViewerActivity
import org.lineageos.settings.touch.TouchControlActivity
import org.lineageos.settings.touch.TouchPrefs
import org.lineageos.settings.touch.ui.components.expressiveBounce
import org.lineageos.settings.touch.ui.theme.TouchControlTheme
import org.lineageos.settings.vpp.VppSettingsActivity

private data class HubItem(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val target: Class<*>,
)

/**
 * Unified modern dashboard for all XiaomiParts device features on POCO F4 (munch).
 */
class XiaomiPartsHubActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var amoledBlack by remember { mutableStateOf(TouchPrefs.isAmoledBlackEnabled(this)) }
            TouchControlTheme(amoledBlack = amoledBlack) {
                XiaomiPartsHubScreen(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XiaomiPartsHubScreen(
    amoledBlack: Boolean,
    onToggleAmoled: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current

    val performance = listOf(
        HubItem("Touch Control", "HTSR boost, Game Mode tuning & polling test", Icons.Rounded.TouchApp, Color(0xFF4FC3F7), TouchControlActivity::class.java),
        HubItem("Thermal Profiles", "Dynamic thermal-map, auto-classify & telemetry", Icons.Rounded.Thermostat, Color(0xFFFF7043), ThermalActivity::class.java),
        HubItem("Power Tools", "CPU/GPU, ZRAM, I/O, TCP & Live Monitor HUD", Icons.Rounded.Speed, Color(0xFFAB47BC), PowerToolsActivity::class.java),
        HubItem("KProfiles", "Kernel profiles, auto screen-off & live caps", Icons.Rounded.Memory, Color(0xFF42A5F5), KProfilesActivity::class.java),
        HubItem("Thermal Config Viewer", "Decrypt & inspect vendor thermal-*.conf files", Icons.Rounded.Description, Color(0xFF78909C), ThermalConfigViewerActivity::class.java),
    )
    val battery = listOf(
        HubItem("Charging Control", "Speed limit, Charge Boost & Bypass charging", Icons.Rounded.BatteryChargingFull, Color(0xFF66BB6A), ChargeActivity::class.java),
        HubItem("Battery Health & Stats", "Fuel-gauge SOH, cycles & live power draw", Icons.Rounded.Favorite, Color(0xFFEF5350), BatteryHealthActivity::class.java),
    )
    val display = listOf(
        HubItem("Per-app Refresh Rate", "Dynamic 60 / 120 Hz & landscape rules", Icons.Rounded.Tune, Color(0xFF26C6DA), RefreshActivity::class.java),
        HubItem("Smart Resolution", "Per-app downscaling via PlatformCompat", Icons.Rounded.AspectRatio, Color(0xFF7E57C2), SmartResolutionActivity::class.java),
        HubItem("Color Calibration (KCAL)", "RGB, saturation, contrast & hue tuning", Icons.Rounded.ColorLens, Color(0xFFFFA726), KcalActivity::class.java),
        HubItem("Saturation", "Adjust display color saturation", Icons.Rounded.Palette, Color(0xFFEC407A), SaturationActivity::class.java),
        HubItem("DC Dimming", "Reduce OLED flicker at low brightness", Icons.Rounded.Contrast, Color(0xFF5C6BC0), DcDimmingSettingsActivity::class.java),
        HubItem("High Brightness Mode", "Boost peak brightness in direct sunlight", Icons.Rounded.BrightnessHigh, Color(0xFFFFCA28), HBMActivity::class.java),
        HubItem("AI Master Picture Engine", "Video HDR enhancement & MEMC", Icons.Rounded.Movie, Color(0xFF42A5F5), VppSettingsActivity::class.java),
    )
    val audio = listOf(
        HubItem("Dirac Sound Enhancer", "Audio presets, EQ & Hi-Fi enhancements", Icons.Rounded.Headphones, Color(0xFF26A69A), DiracActivity::class.java),
        HubItem("Clear Speaker", "Play cleaning tone to eject dust/water", Icons.Rounded.Speaker, Color(0xFF8D6E63), ClearSpeakerActivity::class.java),
        HubItem("Power-off Alarm", "Opt-in wake before alarm when off", Icons.Rounded.Alarm, Color(0xFF546E7A), PowerOffAlarmActivity::class.java),
        HubItem("Pocket Mode", "Prevent accidental lockscreen touches in pocket", Icons.Rounded.PhonelinkLock, Color(0xFF26A69A), PocketModeActivity::class.java),
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { onToggleAmoled(!amoledBlack) }) {
                        Icon(
                            Icons.Rounded.Contrast,
                            contentDescription = "Toggle AMOLED black",
                            tint = if (amoledBlack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Xiaomi Parts", style = MaterialTheme.typography.displaySmall)
                    Text(
                        "POCO F4 device tuning, telemetry & enhancements",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { SectionLabel("Performance & Thermals") }
            performance.forEach { item ->
                item(key = item.title) {
                    HubCard(item) { context.startActivity(Intent(context, item.target)) }
                }
            }

            item { SectionLabel("Battery & Charging") }
            battery.forEach { item ->
                item(key = item.title) {
                    HubCard(item) { context.startActivity(Intent(context, item.target)) }
                }
            }

            item { SectionLabel("Display") }
            display.forEach { item ->
                item(key = item.title) {
                    HubCard(item) { context.startActivity(Intent(context, item.target)) }
                }
            }

            item { SectionLabel("Audio & Extras") }
            audio.forEach { item ->
                item(key = item.title) {
                    HubCard(item) { context.startActivity(Intent(context, item.target)) }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun HubCard(item: HubItem, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .expressiveBounce(0.98f)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(item.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(item.icon, contentDescription = null, tint = item.accent, modifier = Modifier.size(22.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
