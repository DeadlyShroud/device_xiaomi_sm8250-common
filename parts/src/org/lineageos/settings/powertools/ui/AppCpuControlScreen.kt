/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.Toast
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.lineageos.settings.powertools.AppCpuControl
import org.lineageos.settings.powertools.ThreadMonitor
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
    var showImportDialog by remember { mutableStateOf(false) }
    var monitoringPkg by remember { mutableStateOf<Pair<String, String>?>(null) } // label to pkg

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
                    title = "CPU & Thread Control",
                    subtitle = "Per-app cpuset/uclamp profiles + per-thread CPU core rules (0-3 Little, 4-6 Big, 7 Prime)",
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
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showImportDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            Icons.Rounded.Upload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Import config (pkg{Thread*}=cores)")
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            val fg = ThreadMonitor.getForegroundPackage(excludePackage = context.packageName)
                            if (fg != null) {
                                val label = apps.firstOrNull { it.packageName == fg }?.label ?: fg
                                monitoringPkg = label to fg
                            } else {
                                Toast.makeText(
                                    context,
                                    "Tap an app below to inspect its live threads",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            Icons.Rounded.Insights,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Live threads (foreground app)")
                    }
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
                                        text = "${rule.threadRules.size} rule(s) • ${rule.summaryLine()}",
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

    val monTarget = monitoringPkg
    if (monTarget != null) {
        LiveThreadsDialog(
            appLabel = monTarget.first,
            packageName = monTarget.second,
            onDismiss = { monitoringPkg = null },
            onPinThread = { t ->
                val existing = AppCpuControl.getRule(context, monTarget.second)
                val next = existing.threadRules.toMutableList()
                val pat = AppCpuControl.sanitizePattern(t.name)
                if (pat.isNotEmpty() && next.size < AppCpuControl.MAX_THREAD_RULES) {
                    val idx = next.indexOfFirst { it.pattern.equals(pat, ignoreCase = true) }
                    val newRule = AppCpuControl.ThreadRule(pat, ThreadMonitor.coreToMask(t.core))
                    if (idx >= 0) next[idx] = newRule else next.add(0, newRule)
                    AppCpuControl.saveRule(
                        context,
                        existing.copy(threadPinEnabled = true, threadRules = next),
                    )
                    rules = AppCpuControl.getAllRules(context)
                    Toast.makeText(
                        context,
                        "Pinned $pat to C${t.core} (${monTarget.first})",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }

    if (showImportDialog) {
        ConfigImportDialog(
            defaultPkg = null,
            onDismiss = { showImportDialog = false },
            onImport = { text ->
                val res = AppCpuControl.importConfigLines(context, text, defaultPkg = null)
                if (res.appsUpdated > 0) {
                    rules = AppCpuControl.getAllRules(context)
                    val msg = buildString {
                        append("Imported ${res.rulesImported} rule(s) for ${res.appsUpdated} app(s)")
                        if (res.skippedLines > 0) append(" (${res.skippedLines} skipped)")
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "No valid rules found", Toast.LENGTH_SHORT).show()
                }
                showImportDialog = false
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
    val context = LocalContext.current
    var profile by remember(initial) { mutableStateOf(initial.profile) }
    var pinEnabled by remember(initial) { mutableStateOf(initial.threadPinEnabled) }
    var threadRules by remember(initial) { mutableStateOf(initial.threadRules) }
    var workerLittle by remember(initial) { mutableStateOf(initial.workerLittleOnly) }
    var editingRuleIndex by remember(initial) { mutableStateOf<Int?>(null) } // -1 = new rule
    var showAppImport by remember(initial) { mutableStateOf(false) }
    var showLiveThreads by remember(initial) { mutableStateOf(false) }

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
                    text = "CPU Profile (Recommended)",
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
                    title = "Advanced Thread Pinning",
                    summary = "Map different thread names to different CPU cores (first match wins)",
                    checked = pinEnabled,
                    onCheckedChange = { pinEnabled = it },
                )

                if (pinEnabled) {
                    Text(
                        text = "Quick templates",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "Game" to AppCpuControl.TEMPLATE_GAME,
                            "Unity" to AppCpuControl.TEMPLATE_UNITY,
                            "Unreal" to AppCpuControl.TEMPLATE_UNREAL,
                            "All → 4-7" to AppCpuControl.TEMPLATE_ALL_BIG_PRIME,
                        ).forEach { (label, template) ->
                            FilterChip(
                                selected = threadRules == template,
                                onClick = { threadRules = template },
                                label = { Text(label) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Thread rules (${threadRules.size}/${AppCpuControl.MAX_THREAD_RULES})",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Row {
                            IconButton(
                                onClick = { showLiveThreads = true },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Insights,
                                    contentDescription = "Live threads",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { showAppImport = true },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Upload,
                                    contentDescription = "Paste config",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    val exported = AppCpuControl.exportRuleLines(
                                        initial.copy(threadRules = threadRules),
                                    )
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("cpu_rules", exported))
                                    Toast.makeText(context, "Copied ${threadRules.size} rule(s)", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy config",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    threadRules.forEachIndexed { idx, rule ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { editingRuleIndex = idx },
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rule.pattern,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "CPU cores ${AppCpuControl.formatCoresSummary(rule.mask)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        threadRules = threadRules.filterIndexed { i, _ -> i != idx }
                                    },
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove rule",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (threadRules.size < AppCpuControl.MAX_THREAD_RULES) {
                        OutlinedButton(
                            onClick = { editingRuleIndex = -1 },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Add thread rule")
                        }
                    }

                    TouchSwitchRow(
                        title = "Other threads on Little (0-3)",
                        summary = "Fallback for unmatched threads (may hurt FPS if a heavy thread isn't listed)",
                        checked = workerLittle,
                        onCheckedChange = { workerLittle = it },
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            onSave(AppCpuControl.AppCpuRule(packageName = app.packageName))
                        },
                    ) {
                        Text("Reset")
                    }
                    Row {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                        TextButton(
                            onClick = {
                                onSave(
                                    AppCpuControl.AppCpuRule(
                                        packageName = app.packageName,
                                        profile = profile,
                                        threadPinEnabled = pinEnabled,
                                        threadRules = threadRules,
                                        workerLittleOnly = workerLittle,
                                    ),
                                )
                            },
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        },
        confirmButton = {},
    )

    if (showLiveThreads) {
        LiveThreadsDialog(
            appLabel = app.label,
            packageName = app.packageName,
            onDismiss = { showLiveThreads = false },
            onPinThread = { t ->
                val pat = AppCpuControl.sanitizePattern(t.name)
                if (pat.isNotEmpty() && threadRules.size < AppCpuControl.MAX_THREAD_RULES) {
                    val next = threadRules.toMutableList()
                    val idx = next.indexOfFirst { it.pattern.equals(pat, ignoreCase = true) }
                    val newRule = AppCpuControl.ThreadRule(pat, ThreadMonitor.coreToMask(t.core))
                    if (idx >= 0) next[idx] = newRule else next.add(0, newRule)
                    threadRules = next
                    pinEnabled = true
                    Toast.makeText(
                        context,
                        "Added $pat → C${t.core} (tap Save to apply)",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }

    val ruleIdx = editingRuleIndex
    if (ruleIdx != null) {
        val existing = if (ruleIdx >= 0 && ruleIdx < threadRules.size) {
            threadRules[ruleIdx]
        } else {
            AppCpuControl.ThreadRule(pattern = "", mask = AppCpuControl.MASK_BIG_PRIME)
        }
        ThreadRuleEditorDialog(
            isNew = ruleIdx < 0,
            initial = existing,
            onDismiss = { editingRuleIndex = null },
            onSave = { updated ->
                val list = threadRules.toMutableList()
                if (ruleIdx >= 0 && ruleIdx < list.size) {
                    list[ruleIdx] = updated
                } else if (list.size < AppCpuControl.MAX_THREAD_RULES) {
                    list.add(updated)
                }
                threadRules = list
                editingRuleIndex = null
            },
        )
    }

    if (showAppImport) {
        ConfigImportDialog(
            defaultPkg = app.packageName,
            onDismiss = { showAppImport = false },
            onImport = { text ->
                val parsed = AppCpuControl.parseConfigLines(text, defaultPkg = app.packageName)
                val imported = parsed.rulesByPkg[app.packageName]
                    ?: parsed.rulesByPkg.values.flatten().take(AppCpuControl.MAX_THREAD_RULES)
                if (imported.isNotEmpty()) {
                    threadRules = imported.take(AppCpuControl.MAX_THREAD_RULES)
                    pinEnabled = true
                    Toast.makeText(context, "Loaded ${threadRules.size} rule(s)", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "No valid rules found", Toast.LENGTH_SHORT).show()
                }
                showAppImport = false
            },
        )
    }
}

@Composable
private fun ConfigImportDialog(
    defaultPkg: String?,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val preview = remember(text, defaultPkg) {
        if (text.isBlank()) null else AppCpuControl.parseConfigLines(text, defaultPkg)
    }
    val validCount = preview?.rulesByPkg?.values?.sumOf { it.size } ?: 0
    val appCount = preview?.rulesByPkg?.size ?: 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Thread Config") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (defaultPkg == null) {
                        "Paste lines like:\ncom.pubg.imobile{Thread-*}=6-7\ncom.pubg.imobile{RenderThread*}=5-6"
                    } else {
                        "Paste lines for $defaultPkg:\n{RenderThread*}=5-6  or  RenderThread*=5-6"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Config lines") },
                    minLines = 5,
                    maxLines = 10,
                )
                if (preview != null) {
                    val skipped = preview.skippedLines
                    Text(
                        text = buildString {
                            append("Detected $validCount rule(s) across $appCount app(s)")
                            if (skipped > 0) append(" • $skipped invalid line(s)")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (validCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            TextButton(
                enabled = validCount > 0,
                onClick = { onImport(text) },
            ) {
                Text("Import")
            }
        },
    )
}

@Composable
private fun ThreadRuleEditorDialog(
    isNew: Boolean,
    initial: AppCpuControl.ThreadRule,
    onDismiss: () -> Unit,
    onSave: (AppCpuControl.ThreadRule) -> Unit,
) {
    var pattern by remember(initial) { mutableStateOf(initial.pattern) }
    var selectedCores by remember(initial) { mutableStateOf(AppCpuControl.maskToCores(initial.mask)) }
    val curMask = AppCpuControl.coresToMask(selectedCores)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Add Thread Rule" else "Edit Thread Rule") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Thread name(s), comma-separated") },
                    placeholder = { Text("e.g. UnityMain,GameThread") },
                    singleLine = true,
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "UnityMain",
                        "GameThread",
                        "RenderThread",
                        "RHIThread",
                        "Job.Worker",
                        "AudioTrack",
                        "*",
                    ).forEach { chip ->
                        FilterChip(
                            selected = pattern.split(",").map { it.trim() }.contains(chip),
                            onClick = {
                                if (chip == "*") {
                                    pattern = "*"
                                } else {
                                    val parts = pattern.split(",")
                                        .map { it.trim() }
                                        .filter { it.isNotEmpty() && it != "*" }
                                        .toMutableList()
                                    if (chip in parts) parts.remove(chip) else parts.add(chip)
                                    pattern = parts.joinToString(",")
                                }
                            },
                            label = { Text(chip) },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                Text(
                    text = "CPU cores (${AppCpuControl.formatCoresSummary(curMask)})",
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
                        FilterChip(
                            selected = curMask == mask,
                            onClick = { selectedCores = AppCpuControl.maskToCores(mask) },
                            label = { Text(label) },
                        )
                    }
                }

                CoreClusterRow(
                    label = "Little",
                    cores = listOf(0, 1, 2, 3),
                    selectedCores = selectedCores,
                    onToggle = { core ->
                        val next = selectedCores.toMutableSet()
                        if (core in next && next.size > 1) next.remove(core) else next.add(core)
                        selectedCores = next
                    },
                )
                CoreClusterRow(
                    label = "Big",
                    cores = listOf(4, 5, 6),
                    selectedCores = selectedCores,
                    onToggle = { core ->
                        val next = selectedCores.toMutableSet()
                        if (core in next && next.size > 1) next.remove(core) else next.add(core)
                        selectedCores = next
                    },
                )
                CoreClusterRow(
                    label = "Prime",
                    cores = listOf(7),
                    selectedCores = selectedCores,
                    onToggle = { core ->
                        val next = selectedCores.toMutableSet()
                        if (core in next && next.size > 1) next.remove(core) else next.add(core)
                        selectedCores = next
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            TextButton(
                enabled = AppCpuControl.sanitizePattern(pattern).isNotEmpty(),
                onClick = {
                    val cleaned = AppCpuControl.sanitizePattern(pattern)
                    if (cleaned.isNotEmpty()) {
                        onSave(AppCpuControl.ThreadRule(pattern = cleaned, mask = curMask))
                    }
                },
            ) {
                Text("Save")
            }
        },
    )
}

@Composable
private fun CoreClusterRow(
    label: String,
    cores: List<Int>,
    selectedCores: Set<Int>,
    onToggle: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(42.dp),
        )
        cores.forEach { core ->
            FilterChip(
                selected = core in selectedCores,
                onClick = { onToggle(core) },
                label = { Text("$core") },
            )
        }
    }
}

@Composable
private fun LiveThreadsDialog(
    appLabel: String,
    packageName: String,
    onDismiss: () -> Unit,
    onPinThread: (ThreadMonitor.ThreadInfo) -> Unit,
) {
    var snapshot by remember(packageName) {
        mutableStateOf(ThreadMonitor.Snapshot(packageName, 0, 0L, emptyList()))
    }

    LaunchedEffect(packageName) {
        while (true) {
            withContext(Dispatchers.IO) {
                ThreadMonitor.requestRefresh(packageName)
            }
            delay(350L)
            snapshot = withContext(Dispatchers.IO) {
                ThreadMonitor.readSnapshot(packageName)
            }
            delay(900L)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = appLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (snapshot.pid > 0) {
                        "$packageName • PID ${snapshot.pid}"
                    } else {
                        packageName
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (snapshot.threads.isEmpty()) {
                    Text(
                        text = if (snapshot.pid <= 0) {
                            "App is not currently running. Launch it first (or enable Live Monitor HUD → Threads while playing)."
                        } else {
                            "Sampling threads…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "Top ${snapshot.threads.size} threads • live core, mask & CPU% (tap + Pin to lock)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    snapshot.threads.forEach { t ->
                        val coreContainer = when (t.core) {
                            7 -> MaterialTheme.colorScheme.errorContainer
                            in 4..6 -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        }
                        val coreContent = when (t.core) {
                            7 -> MaterialTheme.colorScheme.onErrorContainer
                            in 4..6 -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSecondaryContainer
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    color = coreContainer,
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = "C${t.core}${ThreadMonitor.clusterTag(t.core)}",
                                        color = coreContent,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = t.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "TID %d • mask [%s] (%s) • %.1f%%",
                                            t.tid,
                                            t.mask,
                                            AppCpuControl.formatCoresSummary(t.mask),
                                            t.cpuPct,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(onClick = { onPinThread(t) }) {
                                    Text("+ Pin")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
