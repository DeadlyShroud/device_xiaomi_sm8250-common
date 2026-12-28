/*
 * SPDX-FileCopyrightText: 2025-2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import org.lineageos.settings.R
import org.lineageos.settings.powertools.PowerProfileTileService
import org.lineageos.settings.powertools.PowerToolsAutoBatteryService
import org.lineageos.settings.powertools.PowerToolsLiveMonitorService
import org.lineageos.settings.powertools.PowerToolsManager
import org.lineageos.settings.powertools.PowerToolsProfileIO
import org.lineageos.settings.powertools.AppCpuControl
import org.lineageos.settings.powertools.CoreAndFpsMonitor
import org.lineageos.settings.powertools.SessionRecorder
import org.lineageos.settings.touch.ui.components.SegmentedTabBar
import org.lineageos.settings.touch.ui.components.TouchActionTile
import org.lineageos.settings.touch.ui.components.TouchSectionCard
import org.lineageos.settings.touch.ui.components.TouchSliderRow
import org.lineageos.settings.touch.ui.components.TouchStatusPill
import org.lineageos.settings.touch.ui.components.TouchSwitchRow
import org.lineageos.settings.utils.TileUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerToolsScreen(
    amoledBlack: Boolean,
    onToggleAmoled: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { PowerToolsManager.prefs(context) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val listState = rememberLazyListState()
    val showCollapsedTitle by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 }
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Monitor, 1=CPU, 2=GPU, 3=Mem, 4=I/O
    var metrics by remember { mutableStateOf(PowerToolsManager.readLiveMetrics(context)) }
    val gpuHistory = remember { mutableStateListOf<Int>() }
    val cpuHistory = remember { mutableStateListOf<Int>() }
    var showResetDialog by remember { mutableStateOf(false) }
    var showAppCpuControl by remember { mutableStateOf(false) }

    var activePreset by remember { mutableStateOf(prefs.getString(PowerToolsManager.PREF_PRESET, PowerToolsManager.PRESET_BALANCED) ?: PowerToolsManager.PRESET_BALANCED) }
    var applyOnBoot by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_APPLY_ON_BOOT, false)) }
    var autoBattery by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_AUTO_BATTERY, false)) }
    var autoBatteryLevel by remember { mutableIntStateOf(prefs.getInt(PowerToolsManager.PREF_AUTO_BATTERY_LEVEL, 20)) }

    // Live Monitor HUD states
    var hudEnabled by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_ENABLED, false)) }
    var hudShowCpu by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_CPU, true)) }
    var hudShowGpu by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_GPU, true)) }
    var hudShowTemp by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_TEMP, true)) }
    var hudShowPower by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_POWER, true)) }
    var hudShowRam by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_RAM, false)) }
    var hudShowFps by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_FPS, true)) }
    var hudShowCores by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_CORES, false)) }
    var hudShowThreads by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_HUD_SHOW_THREADS, false)) }
    var isRecSession by remember { mutableStateOf(SessionRecorder.isRecording) }
    var lastSummary by remember { mutableStateOf(SessionRecorder.lastSummary) }
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    // CPU tuning state
    val uclampSupported = remember { PowerToolsManager.isUclampSupported() }
    var schedutilProfile by remember { mutableStateOf(prefs.getString(PowerToolsManager.PREF_CPU_SCHEDUTIL_PROFILE, "default") ?: "default") }
    var uclampProfile by remember { mutableStateOf(prefs.getString(PowerToolsManager.PREF_CPU_UCLAMP_PROFILE, "default") ?: "default") }
    var bgCpuset by remember { mutableStateOf(prefs.getString(PowerToolsManager.PREF_CPU_BG_CPUSET, null) ?: PowerToolsManager.getBackgroundCpuset()) }
    var primeOffline by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_CPU_PRIME_OFFLINE, !PowerToolsManager.isPrimeCoreOnline())) }
    var limitPrime by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_CPU_LIMIT_PRIME, false)) }

    val littleFreqs = remember { PowerToolsManager.getCpuFrequenciesKhz(PowerToolsManager.POLICY_LITTLE) }
    val bigFreqs = remember { PowerToolsManager.getCpuFrequenciesKhz(PowerToolsManager.POLICY_BIG) }
    val primeFreqs = remember { PowerToolsManager.getCpuFrequenciesKhz(PowerToolsManager.POLICY_PRIME) }
    val cpuGovs = remember { PowerToolsManager.getCpuGovernors(PowerToolsManager.POLICY_LITTLE).ifEmpty { listOf("schedutil", "performance", "powersave") } }
    var littleGov by remember { mutableStateOf(PowerToolsManager.getCpuCurrentGov(PowerToolsManager.POLICY_LITTLE).ifBlank { "schedutil" }) }
    var littleMin by remember { mutableLongStateOf(PowerToolsManager.getCpuMinKhz(PowerToolsManager.POLICY_LITTLE)) }
    var littleMax by remember { mutableLongStateOf(PowerToolsManager.getCpuMaxKhz(PowerToolsManager.POLICY_LITTLE)) }
    var bigGov by remember { mutableStateOf(PowerToolsManager.getCpuCurrentGov(PowerToolsManager.POLICY_BIG).ifBlank { "schedutil" }) }
    var bigMin by remember { mutableLongStateOf(PowerToolsManager.getCpuMinKhz(PowerToolsManager.POLICY_BIG)) }
    var bigMax by remember { mutableLongStateOf(PowerToolsManager.getCpuMaxKhz(PowerToolsManager.POLICY_BIG)) }
    var primeGov by remember { mutableStateOf(PowerToolsManager.getCpuCurrentGov(PowerToolsManager.POLICY_PRIME).ifBlank { "schedutil" }) }
    var primeMin by remember { mutableLongStateOf(PowerToolsManager.getCpuMinKhz(PowerToolsManager.POLICY_PRIME)) }
    var primeMax by remember { mutableLongStateOf(PowerToolsManager.getCpuMaxKhz(PowerToolsManager.POLICY_PRIME)) }

    // GPU tuning state (Adreno 650 KGSL)
    val gpuFreqs = remember { PowerToolsManager.getGpuFrequenciesHz() }
    val gpuGovs = remember { PowerToolsManager.getGpuGovernors().ifEmpty { listOf("msm-adreno-tz", "performance", "powersave") } }
    val gpuNumPwrlevels = remember { PowerToolsManager.getGpuNumPwrlevels() }
    var gpuGov by remember { mutableStateOf(PowerToolsManager.getGpuCurrentGov().ifBlank { "msm-adreno-tz" }) }
    var gpuMinHz by remember { mutableLongStateOf(PowerToolsManager.getGpuMinHz()) }
    var gpuMaxHz by remember { mutableLongStateOf(PowerToolsManager.getGpuMaxHz()) }
    var gpuIdleTimer by remember { mutableIntStateOf(PowerToolsManager.getGpuIdleTimer().coerceIn(20, 200)) }
    var gpuThermalLevel by remember { mutableIntStateOf(PowerToolsManager.getGpuThermalPwrlevel()) }
    var gpuBusSplit by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_GPU_BUS_SPLIT, PowerToolsManager.isGpuBusSplitEnabled())) }
    var gpuNoNap by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_GPU_NO_NAP, PowerToolsManager.isGpuNoNapEnabled())) }

    // ZRAM & VM state
    val zramAlgos = remember { PowerToolsManager.getZramAlgorithms() }
    var zramAlgo by remember { mutableStateOf(PowerToolsManager.getCurrentZramAlgo()) }
    var zramSizeMb by remember { mutableIntStateOf(PowerToolsManager.getZramSizeMb().let { if (it > 0) it else 4096 }) }
    var swappiness by remember { mutableIntStateOf(PowerToolsManager.getVmSwappiness().coerceIn(0, 200)) }
    var vfsCache by remember { mutableIntStateOf(PowerToolsManager.getVmVfsCache().coerceIn(10, 500)) }
    var pageCluster by remember { mutableIntStateOf(PowerToolsManager.getVmPageCluster().coerceIn(0, 3)) }
    var dirtyProfile by remember { mutableStateOf(prefs.getString(PowerToolsManager.PREF_VM_DIRTY_PROFILE, "default") ?: "default") }
    var watermarkScale by remember { mutableIntStateOf(prefs.getInt(PowerToolsManager.PREF_VM_WATERMARK_SCALE, PowerToolsManager.getVmWatermarkScale())) }

    // I/O & Net state
    val ioSchedulers = remember { PowerToolsManager.getIoSchedulers() }
    var ioSched by remember { mutableStateOf(PowerToolsManager.getCurrentIoScheduler()) }
    var readAheadKb by remember { mutableIntStateOf(PowerToolsManager.getIoReadAheadKb()) }
    var ioStats by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_IO_STATS, PowerToolsManager.isIoStatsEnabled())) }
    var addRandom by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_IO_ADD_RANDOM, PowerToolsManager.isAddRandomEnabled())) }
    val tcpAlgos = remember { PowerToolsManager.getTcpAlgorithms() }
    var tcpAlgo by remember { mutableStateOf(PowerToolsManager.getCurrentTcp().ifBlank { tcpAlgos.firstOrNull() ?: "bbr" }) }
    var qdisc by remember { mutableStateOf(prefs.getString(PowerToolsManager.PREF_NET_QDISC, null) ?: PowerToolsManager.getCurrentQdisc()) }
    var tcpFastOpen by remember { mutableStateOf(PowerToolsManager.isTcpFastOpenEnabled()) }
    var tcpEcn by remember { mutableStateOf(prefs.getBoolean(PowerToolsManager.PREF_NET_TCP_ECN, PowerToolsManager.isTcpEcnEnabled())) }

    fun syncStateFromPrefs() {
        activePreset = prefs.getString(PowerToolsManager.PREF_PRESET, PowerToolsManager.PRESET_BALANCED) ?: PowerToolsManager.PRESET_BALANCED
        applyOnBoot = prefs.getBoolean(PowerToolsManager.PREF_APPLY_ON_BOOT, false)
        autoBattery = prefs.getBoolean(PowerToolsManager.PREF_AUTO_BATTERY, false)
        autoBatteryLevel = prefs.getInt(PowerToolsManager.PREF_AUTO_BATTERY_LEVEL, 20)
        schedutilProfile = prefs.getString(PowerToolsManager.PREF_CPU_SCHEDUTIL_PROFILE, "default") ?: "default"
        uclampProfile = prefs.getString(PowerToolsManager.PREF_CPU_UCLAMP_PROFILE, "default") ?: "default"
        bgCpuset = prefs.getString(PowerToolsManager.PREF_CPU_BG_CPUSET, null) ?: PowerToolsManager.getBackgroundCpuset()
        primeOffline = prefs.getBoolean(PowerToolsManager.PREF_CPU_PRIME_OFFLINE, !PowerToolsManager.isPrimeCoreOnline())
        limitPrime = prefs.getBoolean(PowerToolsManager.PREF_CPU_LIMIT_PRIME, false)
        littleGov = PowerToolsManager.getCpuCurrentGov(PowerToolsManager.POLICY_LITTLE).ifBlank { "schedutil" }
        littleMin = PowerToolsManager.getCpuMinKhz(PowerToolsManager.POLICY_LITTLE)
        littleMax = PowerToolsManager.getCpuMaxKhz(PowerToolsManager.POLICY_LITTLE)
        bigGov = PowerToolsManager.getCpuCurrentGov(PowerToolsManager.POLICY_BIG).ifBlank { "schedutil" }
        bigMin = PowerToolsManager.getCpuMinKhz(PowerToolsManager.POLICY_BIG)
        bigMax = PowerToolsManager.getCpuMaxKhz(PowerToolsManager.POLICY_BIG)
        primeGov = PowerToolsManager.getCpuCurrentGov(PowerToolsManager.POLICY_PRIME).ifBlank { "schedutil" }
        primeMin = PowerToolsManager.getCpuMinKhz(PowerToolsManager.POLICY_PRIME)
        primeMax = PowerToolsManager.getCpuMaxKhz(PowerToolsManager.POLICY_PRIME)
        gpuGov = PowerToolsManager.getGpuCurrentGov().ifBlank { "msm-adreno-tz" }
        gpuMinHz = PowerToolsManager.getGpuMinHz()
        gpuMaxHz = PowerToolsManager.getGpuMaxHz()
        gpuIdleTimer = PowerToolsManager.getGpuIdleTimer().coerceIn(20, 200)
        gpuThermalLevel = PowerToolsManager.getGpuThermalPwrlevel()
        gpuBusSplit = prefs.getBoolean(PowerToolsManager.PREF_GPU_BUS_SPLIT, true)
        gpuNoNap = prefs.getBoolean(PowerToolsManager.PREF_GPU_NO_NAP, false)
        zramAlgo = PowerToolsManager.getCurrentZramAlgo()
        zramSizeMb = PowerToolsManager.getZramSizeMb().let { if (it > 0) it else 4096 }
        swappiness = PowerToolsManager.getVmSwappiness().coerceIn(0, 200)
        vfsCache = PowerToolsManager.getVmVfsCache().coerceIn(10, 500)
        pageCluster = PowerToolsManager.getVmPageCluster().coerceIn(0, 3)
        dirtyProfile = prefs.getString(PowerToolsManager.PREF_VM_DIRTY_PROFILE, "default") ?: "default"
        watermarkScale = prefs.getInt(PowerToolsManager.PREF_VM_WATERMARK_SCALE, PowerToolsManager.getVmWatermarkScale())
        ioSched = PowerToolsManager.getCurrentIoScheduler()
        readAheadKb = PowerToolsManager.getIoReadAheadKb()
        ioStats = prefs.getBoolean(PowerToolsManager.PREF_IO_STATS, true)
        addRandom = prefs.getBoolean(PowerToolsManager.PREF_IO_ADD_RANDOM, true)
        tcpAlgo = PowerToolsManager.getCurrentTcp().ifBlank { tcpAlgos.firstOrNull() ?: "bbr" }
        qdisc = prefs.getString(PowerToolsManager.PREF_NET_QDISC, null) ?: PowerToolsManager.getCurrentQdisc()
        tcpFastOpen = PowerToolsManager.isTcpFastOpenEnabled()
        tcpEcn = prefs.getBoolean(PowerToolsManager.PREF_NET_TCP_ECN, false)
    }

    fun refreshMetrics() {
        Thread {
            val m = PowerToolsManager.readLiveMetrics(context)
            val cpuPct = listOf(
                if (m.littleMaxMhz > 0) m.littleMhz * 100 / m.littleMaxMhz else 0,
                if (m.bigMaxMhz > 0) m.bigMhz * 100 / m.bigMaxMhz else 0,
                if (m.primeOnline && m.primeMaxMhz > 0) m.primeMhz * 100 / m.primeMaxMhz else 0,
            ).average().toInt().coerceIn(0, 100)
            val ov = Settings.canDrawOverlays(context)
            mainHandler.post {
                metrics = m
                canOverlay = ov
                cpuHistory.add(cpuPct)
                if (cpuHistory.size > 36) cpuHistory.removeAt(0)
                gpuHistory.add(m.gpuBusyPct)
                if (gpuHistory.size > 36) gpuHistory.removeAt(0)
            }
        }.start()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val ok = PowerToolsProfileIO.exportToUri(context, uri)
            Toast.makeText(
                context,
                if (ok) "Profile exported" else "Failed to export profile",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val ok = PowerToolsProfileIO.importFromUri(context, uri)
            Toast.makeText(
                context,
                if (ok) "Profile imported & applied" else "Failed to import profile",
                Toast.LENGTH_SHORT,
            ).show()
            if (ok) {
                syncStateFromPrefs()
                refreshMetrics()
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            icon = { Icon(Icons.Rounded.RestartAlt, contentDescription = null) },
            title = { Text("Reset to defaults?") },
            text = { Text("Restores stock CPU, GPU, ZRAM/VM, I/O, and network settings while keeping boot/auto-battery preferences.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        PowerToolsManager.resetDefaults(context)
                        syncStateFromPrefs()
                        refreshMetrics()
                        Toast.makeText(context, "Restored stock defaults", Toast.LENGTH_SHORT).show()
                    },
                ) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            },
        )
    }

    LaunchedEffect(Unit) {
        val ticker = object : Runnable {
            override fun run() {
                refreshMetrics()
                mainHandler.postDelayed(this, 1500L)
            }
        }
        mainHandler.post(ticker)
    }

    DisposableEffect(Unit) {
        onDispose { mainHandler.removeCallbacksAndMessages(null) }
    }

    if (showAppCpuControl) {
        AppCpuControlScreen(onBack = { showAppCpuControl = false })
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    AnimatedVisibility(visible = showCollapsedTitle, enter = fadeIn(), exit = fadeOut()) {
                        Text(
                            text = stringResource(R.string.powertools_title),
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
                    IconButton(onClick = { refreshMetrics() }) {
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
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.powertools_title),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.powertools_subtitle),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Live Sparkline Hero Card
            item {
                PowerToolsHeroCard(
                    metrics = metrics,
                    preset = activePreset,
                    cpuHistory = cpuHistory,
                    gpuHistory = gpuHistory,
                )
            }

            // 5-tab bar
            item {
                SegmentedTabBar(
                    tabs = listOf("Monitor", "CPU", "GPU", "Mem", "I/O"),
                    selectedIndex = selectedTab,
                    onSelect = { selectedTab = it },
                )
            }

            when (selectedTab) {
                // ---------------- TAB 0: LIVE MONITOR & GENERAL ----------------
                0 -> {
                    item {
                        TouchSectionCard(
                            title = stringResource(R.string.powertools_presets_title),
                            subtitle = stringResource(R.string.powertools_presets_summary),
                            icon = Icons.Rounded.AutoAwesome,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    PowerToolsManager.PRESET_STOCK to "Stock",
                                    PowerToolsManager.PRESET_BATTERY to "Battery",
                                    PowerToolsManager.PRESET_BALANCED to "Balanced",
                                    PowerToolsManager.PRESET_PERFORMANCE to "Performance",
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = activePreset == key,
                                        onClick = {
                                            activePreset = key
                                            PowerToolsManager.applyPreset(context, key)
                                            syncStateFromPrefs()
                                            refreshMetrics()
                                        },
                                        label = { Text(label) },
                                    )
                                }
                                if (activePreset == PowerToolsManager.PRESET_CUSTOM) {
                                    FilterChip(selected = true, onClick = {}, label = { Text("Custom") })
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            TouchSwitchRow(
                                title = stringResource(R.string.powertools_apply_boot_title),
                                summary = stringResource(R.string.powertools_apply_boot_summary),
                                checked = applyOnBoot,
                                onCheckedChange = {
                                    applyOnBoot = it
                                    prefs.edit().putBoolean(PowerToolsManager.PREF_APPLY_ON_BOOT, it).apply()
                                },
                            )
                            TouchSwitchRow(
                                title = stringResource(R.string.powertools_auto_battery_title),
                                summary = stringResource(R.string.powertools_auto_battery_summary, autoBatteryLevel),
                                checked = autoBattery,
                                icon = Icons.Rounded.BatterySaver,
                                onCheckedChange = {
                                    autoBattery = it
                                    prefs.edit().putBoolean(PowerToolsManager.PREF_AUTO_BATTERY, it).apply()
                                    PowerToolsAutoBatteryService.syncService(context)
                                },
                            )
                            if (autoBattery) {
                                TouchSliderRow(
                                    title = "Trigger threshold",
                                    summary = "Offline Prime core & apply battery tuning when unplugged at or below $autoBatteryLevel%",
                                    value = autoBatteryLevel,
                                    min = 5,
                                    max = 50,
                                    defaultValue = 20,
                                    onValueChange = {
                                        autoBatteryLevel = it
                                        prefs.edit().putInt(PowerToolsManager.PREF_AUTO_BATTERY_LEVEL, it).apply()
                                    },
                                )
                            }
                        }
                    }

                    // Profile Export / Import / Reset / QS Tile
                    item {
                        TouchSectionCard(
                            title = "Profiles & Backup",
                            subtitle = "Export/import PowerTools Extended JSON configs or add Quick Settings tile",
                            icon = Icons.Rounded.Tune,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = { exportLauncher.launch("xiaomiparts_powertools.json") },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("  Export")
                                }
                                FilledTonalButton(
                                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("  Import")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        TileUtils.requestAddTileService(
                                            context,
                                            PowerProfileTileService::class.java,
                                            R.string.powerprofile_tile_label,
                                            R.drawable.ic_settings_thermal,
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("  QS Tile")
                                }
                                OutlinedButton(
                                    onClick = { showResetDialog = true },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("  Reset")
                                }
                            }
                        }
                    }

                    // Live CPU / GPU / RAM Gauges
                    item {
                        TouchSectionCard(
                            title = stringResource(R.string.powertools_live_gauges_title),
                            subtitle = stringResource(R.string.powertools_live_gauges_summary),
                            icon = Icons.Rounded.Speed,
                        ) {
                            ClockBar("Little (policy0)", metrics.littleMhz, metrics.littleMaxMhz, Color(0xFF4FC3F7))
                            ClockBar("Big (policy4)", metrics.bigMhz, metrics.bigMaxMhz, Color(0xFF66BB6A))
                            ClockBar(
                                "Prime (policy7)",
                                metrics.primeMhz,
                                metrics.primeMaxMhz,
                                Color(0xFFFFA726),
                                if (!metrics.primeOnline) "Offline" else null,
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            ClockBar("Adreno 650 GPU", metrics.gpuMhz, metrics.gpuMaxMhz, Color(0xFFAB47BC), "${metrics.gpuBusyPct}%")
                            MemoryBar("RAM", metrics.ramUsedMb, metrics.ramTotalMb, Color(0xFF26C6DA))
                            if (metrics.zramTotalMb > 0) {
                                val ratioSuffix = metrics.zramStats?.let {
                                    if (it.ratio > 0f) String.format(Locale.US, "%.2fx", it.ratio) else null
                                }
                                MemoryBar("ZRAM", metrics.zramUsedMb, metrics.zramTotalMb, Color(0xFF5C6BC0), ratioSuffix)
                            }
                        }
                    }

                    // Floating Live Monitor HUD Overlay Card
                    item {
                        TouchSectionCard(
                            title = stringResource(R.string.powertools_hud_title),
                            subtitle = stringResource(R.string.powertools_hud_summary),
                            icon = Icons.Rounded.PictureInPictureAlt,
                        ) {
                            if (!canOverlay) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "Overlay permission required",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(
                                            onClick = {
                                                val i = Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${context.packageName}"),
                                                )
                                                context.startActivity(i)
                                            },
                                        ) {
                                            Text("Grant")
                                        }
                                    }
                                }
                            }
                            TouchSwitchRow(
                                title = stringResource(R.string.powertools_hud_enable),
                                summary = stringResource(R.string.powertools_hud_enable_summary),
                                checked = hudEnabled && canOverlay,
                                enabled = canOverlay,
                                onCheckedChange = { enabled ->
                                    hudEnabled = enabled
                                    prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_ENABLED, enabled).apply()
                                    PowerToolsLiveMonitorService.syncService(context)
                                },
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = hudShowFps,
                                    onClick = {
                                        hudShowFps = !hudShowFps
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_FPS, hudShowFps).apply()
                                    },
                                    label = { Text("FPS") },
                                )
                                FilterChip(
                                    selected = hudShowCpu,
                                    onClick = {
                                        hudShowCpu = !hudShowCpu
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_CPU, hudShowCpu).apply()
                                    },
                                    label = { Text("CPU") },
                                )
                                FilterChip(
                                    selected = hudShowCores,
                                    onClick = {
                                        hudShowCores = !hudShowCores
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_CORES, hudShowCores).apply()
                                    },
                                    label = { Text("Cores") },
                                )
                                FilterChip(
                                    selected = hudShowGpu,
                                    onClick = {
                                        hudShowGpu = !hudShowGpu
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_GPU, hudShowGpu).apply()
                                    },
                                    label = { Text("GPU") },
                                )
                                FilterChip(
                                    selected = hudShowTemp,
                                    onClick = {
                                        hudShowTemp = !hudShowTemp
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_TEMP, hudShowTemp).apply()
                                    },
                                    label = { Text("Temp") },
                                )
                                FilterChip(
                                    selected = hudShowPower,
                                    onClick = {
                                        hudShowPower = !hudShowPower
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_POWER, hudShowPower).apply()
                                    },
                                    label = { Text("Power") },
                                )
                                FilterChip(
                                    selected = hudShowRam,
                                    onClick = {
                                        hudShowRam = !hudShowRam
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_RAM, hudShowRam).apply()
                                    },
                                    label = { Text("RAM") },
                                )
                                FilterChip(
                                    selected = hudShowThreads,
                                    onClick = {
                                        hudShowThreads = !hudShowThreads
                                        prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_SHOW_THREADS, hudShowThreads).apply()
                                    },
                                    label = { Text("Threads") },
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        if (SessionRecorder.isRecording) {
                                            lastSummary = SessionRecorder.stop(context)
                                            isRecSession = false
                                            Toast.makeText(
                                                context,
                                                "Session saved (${lastSummary?.sampleCount ?: 0} samples)",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            if (!canOverlay) {
                                                Toast.makeText(
                                                    context,
                                                    "Grant Overlay permission to record in background",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                                return@FilledTonalButton
                                            }
                                            SessionRecorder.start(context)
                                            isRecSession = true
                                            if (!hudEnabled) {
                                                hudEnabled = true
                                                prefs.edit().putBoolean(PowerToolsManager.PREF_HUD_ENABLED, true).apply()
                                            }
                                            PowerToolsLiveMonitorService.syncService(context)
                                            Toast.makeText(context, "Recording started", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = if (isRecSession) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isRecSession) "Stop recording" else "Record session")
                                }
                            }
                            lastSummary?.let { s ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "Last session: ${s.packageName}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = SessionRecorder.formatSummaryText(s),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    cm?.setPrimaryClip(ClipData.newPlainText("session_summary", SessionRecorder.formatSummaryText(s)))
                                                    Toast.makeText(context, "Summary copied", Toast.LENGTH_SHORT).show()
                                                },
                                            ) {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Copy")
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val csv = SessionRecorder.readLastCsv()
                                                    val payload = csv ?: SessionRecorder.formatSummaryText(s)
                                                    val share = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_SUBJECT, "Benchmark_${s.packageName}.csv")
                                                        putExtra(Intent.EXTRA_TEXT, payload)
                                                    }
                                                    runCatching {
                                                        context.startActivity(Intent.createChooser(share, "Share session CSV"))
                                                    }
                                                },
                                            ) {
                                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Share CSV")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------------- TAB 1: CPU ----------------
                1 -> {
                    item {
                        TouchActionTile(
                            title = "Per-App CPU & Thread Control",
                            subtitle = if (AppCpuControl.isEnabled(context)) {
                                "${AppCpuControl.getAllRules(context).size} app(s) configured"
                            } else {
                                "Hybrid cpuset profiles + opt-in thread pinning"
                            },
                            icon = Icons.Rounded.DeveloperBoard,
                            onClick = { showAppCpuControl = true },
                        )
                    }
                    item {
                        TouchSectionCard(
                            title = "Scheduler & Core Controls",
                            subtitle = "SM8250 4.19 schedutil rate-limits, uclamp, cpuset & Prime core",
                            icon = Icons.Rounded.Tune,
                        ) {
                            Text("schedutil profile", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("battery" to "Battery", "default" to "Default", "responsive" to "Responsive").forEach { (k, label) ->
                                    FilterChip(
                                        selected = schedutilProfile == k,
                                        onClick = {
                                            schedutilProfile = k
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setSchedutilProfile(context, k)
                                        },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            if (uclampSupported) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                Text("Top-App Uclamp", style = MaterialTheme.typography.titleSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("battery" to "Battery", "default" to "Default", "performance" to "Performance").forEach { (k, label) ->
                                        FilterChip(
                                            selected = uclampProfile == k,
                                            onClick = {
                                                uclampProfile = k
                                                activePreset = PowerToolsManager.PRESET_CUSTOM
                                                PowerToolsManager.setUclampProfile(context, k)
                                            },
                                            label = { Text(label) },
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            Text("Background cpuset", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "0-3" to "0-3 (Little)",
                                    "0-2" to "0-2 (Balanced)",
                                    "0-1" to "0-1 (Strict)",
                                ).forEach { (cpus, label) ->
                                    FilterChip(
                                        selected = bgCpuset == cpus,
                                        onClick = {
                                            bgCpuset = cpus
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setBackgroundCpuset(context, cpus)
                                        },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            TouchSwitchRow(
                                title = "Offline Prime core (cpu7)",
                                summary = "Park the Cortex-A77 prime core for maximum battery savings & lower heat",
                                checked = primeOffline,
                                onCheckedChange = {
                                    primeOffline = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setPrimeOfflinePref(context, it)
                                    refreshMetrics()
                                },
                            )
                            TouchSwitchRow(
                                title = "Limit Prime core (~55%)",
                                summary = "Cap Cortex-A77 frequency to reduce thermal spikes while staying online",
                                checked = limitPrime,
                                enabled = !primeOffline,
                                onCheckedChange = {
                                    limitPrime = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setLimitPrimePref(context, it)
                                    primeMax = PowerToolsManager.getCpuMaxKhz(PowerToolsManager.POLICY_PRIME)
                                },
                            )
                        }
                    }
                    item {
                        ClusterCard(
                            title = "Little Cluster (policy0)",
                            currentGov = littleGov,
                            currentMinKhz = littleMin,
                            currentMaxKhz = littleMax,
                            govs = cpuGovs,
                            freqsKhz = littleFreqs,
                            onApply = { gov, minKhz, maxKhz ->
                                littleGov = gov
                                minKhz?.let { littleMin = it }
                                maxKhz?.let { littleMax = it }
                                activePreset = PowerToolsManager.PRESET_CUSTOM
                                PowerToolsManager.setCpuCluster(context, "little", minKhz, maxKhz, gov)
                            },
                        )
                    }
                    item {
                        ClusterCard(
                            title = "Big Cluster (policy4)",
                            currentGov = bigGov,
                            currentMinKhz = bigMin,
                            currentMaxKhz = bigMax,
                            govs = cpuGovs,
                            freqsKhz = bigFreqs,
                            onApply = { gov, minKhz, maxKhz ->
                                bigGov = gov
                                minKhz?.let { bigMin = it }
                                maxKhz?.let { bigMax = it }
                                activePreset = PowerToolsManager.PRESET_CUSTOM
                                PowerToolsManager.setCpuCluster(context, "big", minKhz, maxKhz, gov)
                            },
                        )
                    }
                    if (!primeOffline) {
                        item {
                            ClusterCard(
                                title = "Prime Cluster (policy7)",
                                currentGov = primeGov,
                                currentMinKhz = primeMin,
                                currentMaxKhz = primeMax,
                                govs = cpuGovs,
                                freqsKhz = primeFreqs,
                                onApply = { gov, minKhz, maxKhz ->
                                    primeGov = gov
                                    minKhz?.let { primeMin = it }
                                    maxKhz?.let { primeMax = it }
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setCpuCluster(context, "prime", minKhz, maxKhz, gov)
                                },
                            )
                        }
                    }
                }

                // ---------------- TAB 2: GPU ----------------
                2 -> {
                    item {
                        TouchSectionCard(
                            title = "Adreno 650 GPU",
                            subtitle = "Live clock: ${metrics.gpuMhz} MHz  •  Busy: ${metrics.gpuBusyPct}%",
                            icon = Icons.Rounded.DeveloperBoard,
                        ) {
                            Text("Governor", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                gpuGovs.forEach { gov ->
                                    FilterChip(
                                        selected = gpuGov == gov,
                                        onClick = {
                                            gpuGov = gov
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setGpuGov(context, gov)
                                        },
                                        label = { Text(gov) },
                                    )
                                }
                            }
                            if (gpuFreqs.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                Text("Min frequency floor", style = MaterialTheme.typography.titleSmall)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    gpuFreqs.forEach { hz ->
                                        val mhz = (hz / 1_000_000L).toInt()
                                        FilterChip(
                                            selected = gpuMinHz == hz,
                                            onClick = {
                                                gpuMinHz = hz
                                                activePreset = PowerToolsManager.PRESET_CUSTOM
                                                PowerToolsManager.setGpuMinHz(context, hz)
                                            },
                                            label = { Text("$mhz MHz") },
                                        )
                                    }
                                }
                                Text("Max frequency cap", style = MaterialTheme.typography.titleSmall)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    gpuFreqs.forEach { hz ->
                                        val mhz = (hz / 1_000_000L).toInt()
                                        FilterChip(
                                            selected = gpuMaxHz == hz,
                                            onClick = {
                                                gpuMaxHz = hz
                                                activePreset = PowerToolsManager.PRESET_CUSTOM
                                                PowerToolsManager.setGpuMaxHz(context, hz)
                                            },
                                            label = { Text("$mhz MHz") },
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            TouchSliderRow(
                                title = "Idle timer",
                                summary = "Delay before GPU powers down (${gpuIdleTimer} ms)",
                                value = gpuIdleTimer,
                                min = 20,
                                max = 200,
                                defaultValue = 80,
                                onValueChange = {
                                    gpuIdleTimer = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setGpuIdleTimer(context, it)
                                },
                            )
                            if (gpuNumPwrlevels > 1) {
                                TouchSliderRow(
                                    title = "Thermal power level",
                                    summary = "0 = full clock allowed, higher = stricter cap (level $gpuThermalLevel/${gpuNumPwrlevels - 1})",
                                    value = gpuThermalLevel,
                                    min = 0,
                                    max = gpuNumPwrlevels - 1,
                                    defaultValue = 0,
                                    onValueChange = {
                                        gpuThermalLevel = it
                                        activePreset = PowerToolsManager.PRESET_CUSTOM
                                        PowerToolsManager.setGpuThermalPwrlevel(context, it)
                                    },
                                )
                            }
                            TouchSwitchRow(
                                title = "Bus split",
                                summary = "Allow independent GPU memory bus scaling",
                                checked = gpuBusSplit,
                                onCheckedChange = {
                                    gpuBusSplit = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setGpuBusSplit(context, it)
                                },
                            )
                            TouchSwitchRow(
                                title = "No Nap (force clocks & bus on)",
                                summary = "Enables force_no_nap, force_clk_on & force_bus_on for fewer frame drops",
                                checked = gpuNoNap,
                                onCheckedChange = {
                                    gpuNoNap = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setGpuNoNap(context, it)
                                },
                            )
                        }
                    }
                }

                // ---------------- TAB 3: MEMORY (ZRAM & VM) ----------------
                3 -> {
                    item {
                        val zStats = metrics.zramStats
                        TouchSectionCard(
                            title = "ZRAM Swap",
                            subtitle = if (zStats != null && zStats.diskMb > 0) {
                                String.format(
                                    Locale.US,
                                    "%d MB orig → %d MB comp (%.2fx)  •  %s",
                                    zStats.origMb,
                                    zStats.compMb,
                                    zStats.ratio,
                                    zramAlgo.uppercase(Locale.US),
                                )
                            } else {
                                "Active: ${metrics.zramUsedMb} / ${metrics.zramTotalMb} MB  •  ${zramAlgo.uppercase(Locale.US)}"
                            },
                            icon = Icons.Rounded.Memory,
                        ) {
                            Text("Compression algorithm", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                zramAlgos.forEach { algo ->
                                    FilterChip(
                                        selected = zramAlgo == algo,
                                        onClick = { zramAlgo = algo },
                                        label = { Text(algo.uppercase(Locale.US)) },
                                    )
                                }
                            }
                            Text("Disk size", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    0 to "Off",
                                    1024 to "1 GB",
                                    2048 to "2 GB",
                                    3072 to "3 GB",
                                    3584 to "3.5 GB",
                                    4096 to "4 GB",
                                    6144 to "6 GB",
                                    8192 to "8 GB",
                                ).forEach { (mb, label) ->
                                    FilterChip(
                                        selected = zramSizeMb == mb,
                                        onClick = { zramSizeMb = mb },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.applyZram(context, zramSizeMb, zramAlgo)
                                    Toast.makeText(context, "Applying ZRAM configuration…", Toast.LENGTH_SHORT).show()
                                    refreshMetrics()
                                },
                            ) {
                                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("  Apply ZRAM configuration")
                            }
                        }
                    }

                    item {
                        TouchSectionCard(
                            title = "VM Tuning",
                            subtitle = "Fine-tune kernel virtual memory & page reclaim",
                            icon = Icons.Rounded.Tune,
                        ) {
                            TouchSliderRow(
                                title = "Swappiness",
                                summary = "Prefer swapping vs reclaiming file cache",
                                value = swappiness,
                                min = 0,
                                max = 200,
                                defaultValue = 100,
                                onValueChange = {
                                    swappiness = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setVmSwappiness(context, it)
                                },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            TouchSliderRow(
                                title = "VFS cache pressure",
                                summary = "Tendency to reclaim inode/dentry caches",
                                value = vfsCache,
                                min = 10,
                                max = 500,
                                defaultValue = 100,
                                onValueChange = {
                                    vfsCache = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setVmVfsCache(context, it)
                                },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            TouchSliderRow(
                                title = "Page cluster",
                                summary = "Swap read-ahead pages (2^n; 0 is best for LZ4/ZSTD)",
                                value = pageCluster,
                                min = 0,
                                max = 3,
                                defaultValue = 0,
                                onValueChange = {
                                    pageCluster = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setVmPageCluster(context, it)
                                },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            Text("Dirty writeback profile", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    "low" to "Low (10/5)",
                                    "default" to "Default (20/10)",
                                    "balanced" to "Balanced (30/15)",
                                    "throughput" to "Throughput (40/20)",
                                ).forEach { (k, label) ->
                                    FilterChip(
                                        selected = dirtyProfile == k,
                                        onClick = {
                                            dirtyProfile = k
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setDirtyProfile(context, k)
                                        },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            Text("Watermark scale factor", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PowerToolsManager.WATERMARK_OPTIONS.forEach { w ->
                                    FilterChip(
                                        selected = watermarkScale == w,
                                        onClick = {
                                            watermarkScale = w
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setWatermarkScale(context, w)
                                        },
                                        label = { Text(w.toString()) },
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            OutlinedButton(
                                onClick = {
                                    PowerToolsManager.dropCaches()
                                    Toast.makeText(context, "Dropped page, slab & inode caches", Toast.LENGTH_SHORT).show()
                                    refreshMetrics()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("  Drop VM caches now")
                            }
                        }
                    }
                }

                // ---------------- TAB 4: I/O & NETWORK ----------------
                4 -> {
                    item {
                        TouchSectionCard(
                            title = "UFS Storage I/O",
                            subtitle = "Applied across all LUNs (sda–sdf)  •  $ioSched  •  $readAheadKb KB",
                            icon = Icons.Rounded.Storage,
                        ) {
                            Text("I/O Scheduler", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ioSchedulers.forEach { s ->
                                    FilterChip(
                                        selected = ioSched == s,
                                        onClick = {
                                            ioSched = s
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setIoScheduler(context, s)
                                        },
                                        label = { Text(s) },
                                    )
                                }
                            }
                            Text("Read-ahead buffer", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(128, 256, 512, 1024, 2048).forEach { kb ->
                                    FilterChip(
                                        selected = readAheadKb == kb,
                                        onClick = {
                                            readAheadKb = kb
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setIoReadAhead(context, kb)
                                        },
                                        label = { Text("$kb KB") },
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            TouchSwitchRow(
                                title = "I/O statistics (iostats)",
                                summary = "Disable for slightly lower CPU overhead during heavy reads/writes",
                                checked = ioStats,
                                onCheckedChange = {
                                    ioStats = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setIoStats(context, it)
                                },
                            )
                            TouchSwitchRow(
                                title = "Entropy contribution (add_random)",
                                summary = "Use storage I/O timing as kernel RNG entropy",
                                checked = addRandom,
                                onCheckedChange = {
                                    addRandom = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setAddRandom(context, it)
                                },
                            )
                        }
                    }

                    item {
                        TouchSectionCard(
                            title = "Network Stack",
                            subtitle = "TCP: ${tcpAlgo.uppercase(Locale.US)}  •  Qdisc: $qdisc",
                            icon = Icons.Rounded.NetworkCheck,
                        ) {
                            Text("TCP congestion control", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                tcpAlgos.forEach { a ->
                                    FilterChip(
                                        selected = tcpAlgo == a,
                                        onClick = {
                                            tcpAlgo = a
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setTcpAlgorithm(context, a)
                                        },
                                        label = { Text(a.uppercase(Locale.US)) },
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            Text("Default qdisc (kernel-supported)", style = MaterialTheme.typography.titleSmall)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PowerToolsManager.SUPPORTED_QDISCS.forEach { q ->
                                    FilterChip(
                                        selected = qdisc == q,
                                        onClick = {
                                            qdisc = q
                                            activePreset = PowerToolsManager.PRESET_CUSTOM
                                            PowerToolsManager.setQdisc(context, q)
                                        },
                                        label = { Text(q) },
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            TouchSwitchRow(
                                title = "TCP Fast Open",
                                summary = "Enable client + server TFO (3) to cut handshake latency",
                                checked = tcpFastOpen,
                                onCheckedChange = {
                                    tcpFastOpen = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setTcpFastOpen(context, it)
                                },
                            )
                            TouchSwitchRow(
                                title = "TCP ECN",
                                summary = "Explicit Congestion Notification (1 = active, 2 = inbound only)",
                                checked = tcpEcn,
                                onCheckedChange = {
                                    tcpEcn = it
                                    activePreset = PowerToolsManager.PRESET_CUSTOM
                                    PowerToolsManager.setTcpEcn(context, it)
                                },
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun PowerToolsHeroCard(
    metrics: PowerToolsManager.LiveMetrics,
    preset: String,
    cpuHistory: List<Int>,
    gpuHistory: List<Int>,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceLow = MaterialTheme.colorScheme.surfaceContainerLow
    val tempVal = metrics.boardTempC ?: metrics.batteryTempC

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceLow),
        border = BorderStroke(1.dp, primary.copy(alpha = 0.38f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .background(Brush.linearGradient(listOf(primary.copy(alpha = 0.16f), surfaceLow))),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val topY = h * 0.48f
                val botY = h * 0.88f
                fun drawSeries(data: List<Int>, color: Color) {
                    if (data.size < 2) return
                    val path = Path()
                    val step = w / 35f
                    val startX = w - (data.size - 1) * step
                    data.forEachIndexed { idx, pct ->
                        val x = startX + idx * step
                        val y = botY - (pct.coerceIn(0, 100) / 100f) * (botY - topY)
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                }
                drawSeries(cpuHistory, primary.copy(alpha = 0.70f))
                drawSeries(gpuHistory, tertiary.copy(alpha = 0.65f))
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TouchStatusPill(label = preset.replaceFirstChar { it.uppercase() }, active = true)
                    TouchStatusPill(
                        label = String.format(Locale.US, "%.1f°C", tempVal),
                        active = false,
                        warning = tempVal >= 45f,
                    )
                    TouchStatusPill(label = "GPU ${metrics.gpuBusyPct}%", active = false)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val primeLabel = if (metrics.primeOnline) "${metrics.primeMhz}" else "OFF"
                    Text(
                        text = "${metrics.littleMhz} / ${metrics.bigMhz} / $primeLabel MHz",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = String.format(Locale.US, "GPU %d MHz  •  %.1f W  •  RAM %d/%d MB", metrics.gpuMhz, metrics.watts, metrics.ramUsedMb, metrics.ramTotalMb),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ClockBar(label: String, curMhz: Int, maxMhz: Int, color: Color, suffix: String? = null) {
    val pct = if (maxMhz > 0) (curMhz.toFloat() / maxMhz.toFloat()).coerceIn(0f, 1f) else 0f
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "$curMhz / $maxMhz MHz" + (suffix?.let { "  •  $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
            )
        }
        LinearProgressIndicator(
            progress = { pct },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
        )
    }
}

@Composable
private fun MemoryBar(label: String, usedMb: Int, totalMb: Int, color: Color, suffix: String? = null) {
    val pct = if (totalMb > 0) (usedMb.toFloat() / totalMb.toFloat()).coerceIn(0f, 1f) else 0f
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "$usedMb / $totalMb MB (${(pct * 100).toInt()}%)" + (suffix?.let { "  •  $it" } ?: ""),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
            )
        }
        LinearProgressIndicator(
            progress = { pct },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
        )
    }
}

@Composable
private fun ClusterCard(
    title: String,
    currentGov: String,
    currentMinKhz: Long,
    currentMaxKhz: Long,
    govs: List<String>,
    freqsKhz: List<Long>,
    onApply: (gov: String, minKhz: Long?, maxKhz: Long?) -> Unit,
) {
    TouchSectionCard(title = title, icon = Icons.Rounded.DeveloperBoard) {
        Text("Governor", style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            govs.forEach { g ->
                FilterChip(
                    selected = currentGov == g,
                    onClick = { onApply(g, null, null) },
                    label = { Text(g) },
                )
            }
        }
        if (freqsKhz.isNotEmpty()) {
            Text("Min frequency floor", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                freqsKhz.forEach { khz ->
                    FilterChip(
                        selected = currentMinKhz == khz,
                        onClick = { onApply(currentGov, khz, null) },
                        label = { Text("${khz / 1000} MHz") },
                    )
                }
            }
            Text("Max frequency cap", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                freqsKhz.forEach { khz ->
                    FilterChip(
                        selected = currentMaxKhz == khz,
                        onClick = { onApply(currentGov, null, khz) },
                        label = { Text("${khz / 1000} MHz") },
                    )
                }
            }
        }
    }
}
