/*
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.kprofiles.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.lineageos.settings.R
import org.lineageos.settings.kprofiles.KProfilesManager
import org.lineageos.settings.kprofiles.KProfilesSnapshot
import org.lineageos.settings.touch.ui.components.TouchSectionCard
import org.lineageos.settings.touch.ui.components.TouchStatusPill
import org.lineageos.settings.touch.ui.components.expressiveBounce

private data class ModeOption(
    val mode: Int,
    val title: String,
    val shortDesc: String,
    val detail: String,
    val icon: ImageVector,
    val accent: Color,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KProfilesScreen(
    amoledBlack: Boolean,
    onToggleAmoled: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val listState = rememberLazyListState()
    val showCollapsedTitle by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 }
    }

    var snap: KProfilesSnapshot by remember { mutableStateOf(KProfilesManager.readSnapshot(context)) }

    fun refresh() {
        Thread {
            val s = KProfilesManager.readSnapshot(context)
            mainHandler.post { snap = s }
        }.start()
    }

    fun selectMode(mode: Int) {
        KProfilesManager.setMode(context, mode)
        snap = snap.withActiveMode(mode)
        mainHandler.postDelayed({ refresh() }, 250L)
    }

    fun toggleAuto(enabled: Boolean) {
        KProfilesManager.setAutoEnabled(context, enabled)
        snap = snap.withAutoEnabled(enabled)
        mainHandler.postDelayed({ refresh() }, 250L)
    }

    fun toggleSync(enabled: Boolean) {
        KProfilesManager.setSyncPowerToolsEnabled(context, enabled)
        snap = snap.withSyncPowerTools(enabled)
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                refresh()
            }
        }
        val filter = IntentFilter(KProfilesManager.ACTION_MODE_CHANGED)
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            mainHandler.removeCallbacksAndMessages(null)
        }
    }

    LaunchedEffect(Unit) {
        val ticker = object : Runnable {
            override fun run() {
                refresh()
                mainHandler.postDelayed(this, 2000L)
            }
        }
        mainHandler.post(ticker)
    }

    val options = remember {
        listOf(
            ModeOption(
                mode = KProfilesManager.MODE_NONE,
                title = "None",
                shortDesc = "Kernel defaults",
                detail = "Leaves CPU frequencies and DDR devfreq boosts at stock kernel defaults.",
                icon = Icons.Rounded.PowerSettingsNew,
                accent = Color(0xFF78909C),
            ),
            ModeOption(
                mode = KProfilesManager.MODE_BATTERY,
                title = "Battery",
                shortDesc = "70% CPU cap",
                detail = "Caps LITTLE, BIG, and PRIME clusters to 70% max frequency and skips DDR devfreq input/wake boosts.",
                icon = Icons.Rounded.BatterySaver,
                accent = Color(0xFF66BB6A),
            ),
            ModeOption(
                mode = KProfilesManager.MODE_BALANCED,
                title = "Balanced",
                shortDesc = "Everyday tuning",
                detail = "Full cluster frequency headroom with balanced DDR bandwidth boost (3879) and default durations.",
                icon = Icons.Rounded.Balance,
                accent = Color(0xFF42A5F5),
            ),
            ModeOption(
                mode = KProfilesManager.MODE_PERFORMANCE,
                title = "Performance",
                shortDesc = "Max DDR boost",
                detail = "Full CPU headroom with max DDR bandwidth boost frequency and 1.5x longer boost duration.",
                icon = Icons.Rounded.Bolt,
                accent = Color(0xFFFF7043),
            ),
        )
    }

    val currentOption = options.firstOrNull { it.mode == snap.activeMode } ?: options.first()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    AnimatedVisibility(
                        visible = showCollapsedTitle,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Text(
                            text = stringResource(R.string.kprofiles_title),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = stringResource(R.string.touch_back))
                    }
                },
                actions = {
                    IconButton(onClick = { refresh() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.touch_refresh))
                    }
                    IconButton(onClick = { onToggleAmoled(!amoledBlack) }) {
                        Icon(
                            Icons.Rounded.Contrast,
                            contentDescription = stringResource(R.string.touch_toggle_amoled),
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
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.kprofiles_title), style = MaterialTheme.typography.displaySmall)
                    Text(
                        stringResource(R.string.kprofiles_summary),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                HeroModeCard(
                    option = currentOption,
                    supported = snap.supported,
                )
            }

            item {
                TouchSectionCard(
                    title = stringResource(R.string.kprofiles_modes_title),
                    subtitle = if (snap.supported) {
                        "Tap a profile to apply immediately"
                    } else {
                        stringResource(R.string.kprofiles_not_supported)
                    },
                    icon = Icons.Rounded.Tune,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        options.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { item ->
                                    ModeTileCard(
                                        option = item,
                                        selected = snap.activeMode == item.mode,
                                        enabled = snap.supported,
                                        modifier = Modifier.weight(1f),
                                        onClick = { selectMode(item.mode) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                TouchSectionCard(
                    title = "Behavior & Integration",
                    subtitle = "Automatic screen-state switching and preset sync",
                    icon = Icons.Rounded.Sync,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ToggleRow(
                            title = stringResource(R.string.kprofiles_auto_title),
                            subtitle = stringResource(R.string.kprofiles_auto_summary),
                            checked = snap.autoEnabled,
                            enabled = snap.autoSupported,
                            onCheckedChange = { toggleAuto(it) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        ToggleRow(
                            title = stringResource(R.string.kprofiles_sync_pt_title),
                            subtitle = stringResource(R.string.kprofiles_sync_pt_summary),
                            checked = snap.syncPowerTools,
                            enabled = snap.supported,
                            onCheckedChange = { toggleSync(it) },
                        )
                    }
                }
            }

            item {
                TouchSectionCard(
                    title = "Live Kernel Telemetry",
                    subtitle = "Active cluster ceilings & sysfs readback",
                    icon = Icons.Rounded.Memory,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TelemetryRow("mode", if (snap.supported) "${snap.activeMode} (${currentOption.title})" else "Unavailable")
                        TelemetryRow("auto_kprofiles", if (snap.autoSupported) if (snap.autoEnabled) "Y" else "N" else "Unavailable")
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        TelemetryRow("LITTLE max (policy0)", formatMhz(snap.littleMaxMhz))
                        TelemetryRow("BIG max (policy4)", formatMhz(snap.bigMaxMhz))
                        TelemetryRow("PRIME max (policy7)", formatMhz(snap.primeMaxMhz))
                    }
                }
            }

            item {
                TouchSectionCard(
                    title = "About powerhint.json",
                    icon = Icons.Rounded.Info,
                ) {
                    Text(
                        text = stringResource(R.string.kprofiles_powerhint_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun HeroModeCard(option: ModeOption, supported: Boolean) {
    val accentBg by animateColorAsState(
        targetValue = if (supported) option.accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.errorContainer,
        label = "kp_hero_bg",
    )
    val accentFg by animateColorAsState(
        targetValue = if (supported) option.accent else MaterialTheme.colorScheme.error,
        label = "kp_hero_fg",
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, accentFg.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(accentBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = option.icon,
                        contentDescription = null,
                        tint = accentFg,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (supported) option.title else "Not Supported",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (supported) option.shortDesc else "Kernel lacks /sys/module/kprofiles",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TouchStatusPill(
                    label = if (supported) "Active" else "Missing",
                    active = supported && option.mode != KProfilesManager.MODE_NONE,
                    warning = !supported,
                )
            }
            Text(
                text = if (supported) option.detail else stringResource(R.string.kprofiles_not_supported),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ModeTileCard(
    option: ModeOption,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) option.accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer,
        label = "kp_tile_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) option.accent.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
        label = "kp_tile_border",
    )
    val iconTint = if (selected) option.accent else MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = modifier
            .expressiveBounce(0.96f)
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = option.icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = option.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = option.shortDesc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

private fun formatMhz(mhz: Int): String =
    if (mhz > 0) "$mhz MHz" else "—"

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}
