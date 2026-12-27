/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lineageos.settings.powertools.AppCpuControl
import org.lineageos.settings.touch.ui.components.SegmentedTabBar
import org.lineageos.settings.touch.ui.components.TouchSectionCard
import org.lineageos.settings.touch.ui.components.TouchStatusPill
import org.lineageos.settings.touch.ui.components.TouchSwitchRow

private data class AppEntry(
    val packageName: String,
    val label: String,
    val isGame: Boolean,
    val icon: ImageBitmap?,
)

private fun drawableToBitmap(drawable: Drawable?, sizePx: Int = 96): ImageBitmap? {
    if (drawable == null) return null
    return runCatching {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            drawable.bitmap.asImageBitmap()
        } else {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp.asImageBitmap()
        }
    }.getOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppCpuControlScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(AppCpuControl.isEnabled(context)) }
    var rules by remember { mutableStateOf(AppCpuControl.getAllRules(context)) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var search by remember { mutableStateOf("") }
    var filterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Games, 2=Configured
    var editingApp by remember { mutableStateOf<AppEntry?>(null) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val installed = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            installed
                .filter { info ->
                    pm.getLaunchIntentForPackage(info.packageName) != null &&
                        info.packageName != context.packageName
                }
                .map { info ->
                    val label = runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName)
                    val isGame = info.category == ApplicationInfo.CATEGORY_GAME
                    val icon = runCatching { drawableToBitmap(pm.getApplicationIcon(info)) }.getOrNull()
                    AppEntry(info.packageName, label, isGame, icon)
                }
                .sortedBy { it.label.lowercase() }
        }
        loading = false
    }

    val filtered = remember(apps, rules, search, filterTab) {
        val q = search.trim()
        apps.filter { app ->
            val matchTab = when (filterTab) {
                1 -> app.isGame
                2 -> rules.containsKey(app.packageName)
                else -> true
            }
            val matchQuery = q.isEmpty() ||
                app.label.contains(q, ignoreCase = true) ||
                app.packageName.contains(q, ignoreCase = true)
            matchTab && matchQuery
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Per-App CPU & Threads") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                TouchSectionCard(
                    title = "Hybrid CPU & Thread Control",
                    subtitle = "Per-app cpuset/uclamp profiles + opt-in thread pinning (SM8250: 0-3 Little, 4-6 Big, 7 Prime)",
                    icon = Icons.Rounded.DeveloperBoard,
                ) {
                    TouchSwitchRow(
                        title = "Enable per-app control",
                        summary = "${rules.size} app(s) configured",
                        checked = enabled,
                        icon = Icons.Rounded.Tune,
                        onCheckedChange = {
                            enabled = it
                            AppCpuControl.setEnabled(context, it)
                        },
                    )
                }
            }

            item {
                SegmentedTabBar(
                    tabs = listOf("All", "Games", "Configured (${rules.size})"),
                    selectedIndex = filterTab,
                    onSelect = { filterTab = it },
                )
            }

            item {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Search apps...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                )
            }

            if (loading) {
                item {
                    Text(
                        text = "Loading apps...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else if (filtered.isEmpty()) {
                item {
                    Text(
                        text = "No apps match the current filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                items(filtered, key = { it.packageName }) { app ->
                    val rule = rules[app.packageName]
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { editingApp = app },
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (app.icon != null) {
                                Image(
                                    bitmap = app.icon,
                                    contentDescription = app.label,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp)),
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Memory,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (rule != null && rule.threadPinEnabled) {
                                    Text(
                                        text = "Pin: ${AppCpuControl.formatCoresSummary(rule.targetMask)} • ${rule.threadPatterns}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (rule != null) {
                                Spacer(Modifier.width(8.dp))
                                TouchStatusPill(
                                    label = if (rule.threadPinEnabled && rule.profile == AppCpuControl.PROFILE_DEFAULT) {
                                        "Pinned"
                                    } else {
                                        rule.shortBadge()
                                    },
                                    active = true,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val app = editingApp
    if (app != null) {
        val current = rules[app.packageName] ?: AppCpuControl.AppCpuRule(packageName = app.packageName)
        AppCpuRuleDialog(
            app = app,
            initial = current,
            onDismiss = { editingApp = null },
            onSave = { updated ->
                AppCpuControl.saveRule(context, updated)
                rules = AppCpuControl.getAllRules(context)
                editingApp = null
            },
        )
    }
}

@Composable
private fun AppCpuRuleDialog(
    app: AppEntry,
    initial: AppCpuControl.AppCpuRule,
    onDismiss: () -> Unit,
    onSave: (AppCpuControl.AppCpuRule) -> Unit,
) {
    var profile by remember(initial) { mutableStateOf(initial.profile) }
    var pinEnabled by remember(initial) { mutableStateOf(initial.threadPinEnabled) }
    var selectedCores by remember(initial) { mutableStateOf(AppCpuControl.maskToCores(initial.targetMask)) }
    var workerLittle by remember(initial) { mutableStateOf(initial.workerLittleOnly) }
    var threads by remember(initial) { mutableStateOf(initial.threadPatterns) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = app.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "CPU Profile (Option B — safe default)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        AppCpuControl.PROFILE_DEFAULT to "Default",
                        AppCpuControl.PROFILE_BATTERY to "Battery (0-3)",
                        AppCpuControl.PROFILE_BALANCED to "Balanced (0-6)",
                        AppCpuControl.PROFILE_GAMING to "Gaming (0-7)",
                        AppCpuControl.PROFILE_PERFORMANCE to "Perf (4-7)",
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = profile == key,
                            onClick = { profile = key },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                TouchSwitchRow(
                    title = "Advanced Thread Pinning (Option A)",
                    summary = "Pin matching threads to specific CPU cores",
                    checked = pinEnabled,
                    onCheckedChange = { pinEnabled = it },
                )

                if (pinEnabled) {
                    Text(
                        text = "Core presets (${AppCpuControl.formatCoresSummary(AppCpuControl.coresToMask(selectedCores))})",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "4-7" to AppCpuControl.MASK_BIG_PRIME,
                            "7" to AppCpuControl.MASK_PRIME,
                            "4-6" to AppCpuControl.MASK_BIG,
                            "0-6" to AppCpuControl.MASK_NO_PRIME,
                            "0-3" to AppCpuControl.MASK_LITTLE,
                            "0-7" to AppCpuControl.MASK_ALL,
                        ).forEach { (label, mask) ->
                            val curMask = AppCpuControl.coresToMask(selectedCores)
                            FilterChip(
                                selected = curMask == mask,
                                onClick = { selectedCores = AppCpuControl.maskToCores(mask) },
                                label = { Text(label) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (0..7).forEach { core ->
                            val tag = when (core) {
                                in 0..3 -> "L$core"
                                in 4..6 -> "B$core"
                                else -> "P7"
                            }
                            FilterChip(
                                selected = core in selectedCores,
                                onClick = {
                                    val next = selectedCores.toMutableSet()
                                    if (core in next && next.size > 1) {
                                        next.remove(core)
                                    } else {
                                        next.add(core)
                                    }
                                    selectedCores = next
                                },
                                label = { Text(tag) },
                            )
                        }
                    }

                    Text(
                        text = "Thread presets",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "Game" to AppCpuControl.THREADS_GAME_DEFAULT,
                            "Unity" to AppCpuControl.THREADS_UNITY,
                            "Unreal" to AppCpuControl.THREADS_UNREAL,
                            "All (*)" to AppCpuControl.THREADS_ALL,
                        ).forEach { (label, preset) ->
                            FilterChip(
                                selected = threads == preset,
                                onClick = { threads = preset },
                                label = { Text(label) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = threads,
                        onValueChange = { threads = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Thread names (comma-separated)") },
                        singleLine = true,
                    )

                    TouchSwitchRow(
                        title = "Keep other threads on Little (0-3)",
                        summary = "Can reduce heat, but may hurt FPS if a heavy thread is unmatched",
                        checked = workerLittle,
                        onCheckedChange = { workerLittle = it },
                    )
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        onSave(AppCpuControl.AppCpuRule(packageName = app.packageName))
                    },
                ) {
                    Text("Reset")
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        AppCpuControl.AppCpuRule(
                            packageName = app.packageName,
                            profile = profile,
                            threadPinEnabled = pinEnabled,
                            targetMask = AppCpuControl.coresToMask(selectedCores),
                            workerLittleOnly = workerLittle,
                            threadPatterns = AppCpuControl.sanitizeThreads(threads),
                        ),
                    )
                },
            ) {
                Text("Save")
            }
        },
    )
}
