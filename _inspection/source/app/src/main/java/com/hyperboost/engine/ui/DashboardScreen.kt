// app/src/main/java/com/hyperboost/engine/ui/DashboardScreen.kt
package com.hyperboost.engine.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.content.Intent
import com.hyperboost.engine.ads.AdManager
import com.hyperboost.engine.ads.UnityBanner
import com.hyperboost.engine.ads.findActivity
import kotlinx.coroutines.launch
import com.hyperboost.engine.core.PerformanceEngine
import com.hyperboost.engine.core.ShizukuManager
import com.hyperboost.engine.telemetry.CapabilityReporter
import com.hyperboost.engine.ui.components.HbCard
import com.hyperboost.engine.ui.components.HbIconBadge
import com.hyperboost.engine.ui.components.HbSwitch
import com.hyperboost.engine.ui.components.SectionHeader
import com.hyperboost.engine.ui.components.StatChip
import com.hyperboost.engine.ui.components.StatTile
import com.hyperboost.engine.ui.theme.DangerRed
import com.hyperboost.engine.ui.theme.DarkBackground
import com.hyperboost.engine.ui.theme.ElectricOrange
import com.hyperboost.engine.ui.theme.NeonCyan
import com.hyperboost.engine.ui.theme.NeonCyanVariant
import com.hyperboost.engine.ui.theme.NeonGreen
import com.hyperboost.engine.ui.theme.TextMuted
import com.hyperboost.engine.ui.theme.TextPrimary
import com.hyperboost.engine.ui.theme.TextSecondary

/** Top-level sections of the dashboard. Each tab shows a focused set of cards. */
private enum class DashTab(val label: String, val icon: ImageVector) {
    Boost("性能", Icons.Default.Bolt),
    Monitor("监控", Icons.Default.Monitor),
    Tools("工具", Icons.Default.Build),
    Games("游戏", Icons.Default.SportsEsports),
    Snapdragon("骁龙 7 Gen 3", Icons.Default.Memory)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onCheckForUpdates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shizukuStatus by viewModel.shizukuStatus.collectAsState()
    val shizukuVersion by viewModel.shizukuVersion.collectAsState()
    val telemetry by viewModel.telemetryState.collectAsState()
    val games by viewModel.installedGames.collectAsState()
    val isHudRunning by viewModel.isHudRunning.collectAsState()
    val isCrosshairActive by viewModel.isCrosshairActive.collectAsState()
    val isAccessibilityActive by viewModel.isAccessibilityActive.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val isSnapdragonProfileActive by viewModel.isSnapdragonProfileActive.collectAsState()
    val chipsetName = viewModel.chipsetName
    val isSnapdragon7Gen3 = viewModel.isSnapdragon7Gen3

    // Easy Enable States
    val isMasterTurboActive by viewModel.isMasterTurboActive.collectAsState()
    val isTouchBoostActive by viewModel.isTouchBoostActive.collectAsState()
    val isZeroAnimationActive by viewModel.isZeroAnimationActive.collectAsState()
    val isWifiGamingActive by viewModel.isWifiGamingActive.collectAsState()
    val isCachedFreezerActive by viewModel.isCachedFreezerActive.collectAsState()
    val isAdaptiveBrightnessOff by viewModel.isAdaptiveBrightnessOff.collectAsState()
    val isShowRefreshRateActive by viewModel.isShowRefreshRateActive.collectAsState()
    val selectedRefreshRate by viewModel.selectedRefreshRate.collectAsState()
    val supportedRefreshRates by viewModel.supportedRefreshRates.collectAsState()
    val isGlobalHighRefreshActive by viewModel.isGlobalHighRefreshActive.collectAsState()
    val selectedDns by viewModel.selectedDns.collectAsState()
    val xzActiveModulesCount by viewModel.xzActiveModulesCount.collectAsState()
    val isSustainedPerfActive by viewModel.isSustainedPerfActive.collectAsState()
    val isGameDndActive by viewModel.isGameDndActive.collectAsState()
    val isPhantomProtectionActive by viewModel.isPhantomProtectionActive.collectAsState()
    val isBatteryThrottleOff by viewModel.isBatteryThrottleOff.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val adContext = LocalContext.current
    val adScope = rememberCoroutineScope()
    val isAdFree by AdManager.isAdFree.collectAsState()
    var showCrosshairDialog by remember { mutableStateOf(false) }
    var showAdbGuideDialog by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var configuringModeGame by remember { mutableStateOf<MainViewModel.GameProfile?>(null) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val currentTab = DashTab.entries[selectedTab]
    val shizukuAuthorized = shizukuStatus == ShizukuManager.ShizukuStatus.AUTHORIZED

    LaunchedEffect(Unit) {
        viewModel.userFeedbackMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B1622), MaterialTheme.colorScheme.background)
                )
            ),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                UnityBanner()
                HorizontalDivider(color = Color(0x14FFFFFF), thickness = 1.dp)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    DashTab.entries.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = index == selectedTab,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NeonCyan,
                                selectedTextColor = TextPrimary,
                                indicatorColor = NeonCyan.copy(alpha = 0.14f),
                                unselectedIconColor = TextMuted,
                                unselectedTextColor = TextMuted
                            )
                        )
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = com.hyperboost.engine.R.drawable.hyperboost_launcher_icon),
                            contentDescription = "HyperBoost icon",
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column {
                            Text(
                                text = "HyperBoost",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.3.sp
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "游戏性能中心",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 1.1.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    StatChip(
                        label = if (shizukuAuthorized) "SHIZUKU" else "NO ADB",
                        color = if (shizukuAuthorized) NeonGreen else DangerRed
                    )
                    IconButton(
                        onClick = onCheckForUpdates,
                        modifier = Modifier.testTag("check_updates_button")
                    ) {
                        Icon(
                            Icons.Default.SystemUpdate,
                            contentDescription = "检查更新",
                            tint = NeonCyan
                        )
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "更多操作",
                                tint = TextSecondary
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("意见反馈") },
                                leadingIcon = { Icon(Icons.Default.Feedback, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showFeedbackDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("刷新授权状态") },
                                leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                modifier = Modifier.testTag("refresh_status_button"),
                                onClick = {
                                    showOverflowMenu = false
                                    viewModel.reevaluateShizuku()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("设置指南") },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    showAdbGuideDialog = true
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = TextPrimary,
                    actionIconContentColor = TextSecondary
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)
        ) {
            // Shizuku status stays visible on every tab.
            item(key = "shizuku_status") {
                ShizukuStatusBanner(
                    status = shizukuStatus,
                    version = shizukuVersion,
                    onRequestPermission = { viewModel.requestShizukuPermission() },
                    onOpenGuide = { showAdbGuideDialog = true }
                )
            }

            when (currentTab) {
                DashTab.Boost -> {
                    item(key = "snapdragon_7_gen_3_profile") {
                        Snapdragon7Gen3ProfileCard(
                            chipsetName = chipsetName,
                            isSupported = isSnapdragon7Gen3,
                            isActive = isSnapdragonProfileActive,
                            isBusy = isBusy,
                            onApply = {
                                viewModel.applySnapdragon7Gen3Profile()
                                AdManager.onBoostAction(adContext.findActivity())
                            }
                        )
                    }
                    item(key = "xz_mode") {
                        XzModeHeroCard(
                            isActive = isMasterTurboActive,
                            activeCount = xzActiveModulesCount,
                            totalCount = MainViewModel.XZ_MODE_STEPS,
                            isBusy = isBusy,
                            onToggle = {
                                viewModel.toggleXzMode()
                                AdManager.onBoostAction(adContext.findActivity())
                            },
                            onBoost = {
                                viewModel.activateOneTapBoost()
                                AdManager.onBoostAction(adContext.findActivity())
                            }
                        )
                    }
                    item(key = "easy_enable") {
                        EasyEnableOptimizationSection(
                            isTouchBoostActive = isTouchBoostActive,
                            onToggleTouch = { viewModel.toggleTouchBoost() },
                            isZeroAnimationActive = isZeroAnimationActive,
                            onToggleAnimations = { viewModel.toggleZeroAnimations() },
                            isWifiGamingActive = isWifiGamingActive,
                            onToggleWifi = { viewModel.toggleWifiGaming() },
                            isGlobalHighRefreshActive = isGlobalHighRefreshActive,
                            onToggleGlobalHighRefresh = { viewModel.toggleGlobalHighRefresh() },
                            selectedRefreshRate = selectedRefreshRate,
                            supportedRefreshRates = supportedRefreshRates,
                            onSelectRefreshRate = { viewModel.setRefreshRate(it) },
                            selectedDns = selectedDns,
                            onSelectDns = { viewModel.setPrivateDns(it) },
                            onTrimCaches = { viewModel.trimCaches(); AdManager.onFeatureUsed(adContext.findActivity()) }
                        )
                    }
                    item(key = "gaming_tuning") {
                        GamingTuningSection(
                            isCachedFreezerActive = isCachedFreezerActive,
                            onToggleFreezer = { viewModel.toggleCachedAppsFreezer() },
                            isAdaptiveBrightnessOff = isAdaptiveBrightnessOff,
                            onToggleAdaptiveBrightness = { viewModel.toggleAdaptiveBrightness() },
                            isShowRefreshRateActive = isShowRefreshRateActive,
                            onToggleShowRefreshRate = { viewModel.toggleShowRefreshRate() }
                        )
                    }
                    item(key = "advanced_tuning") {
                        AdvancedTuningSection(
                            isSustainedPerfActive = isSustainedPerfActive,
                            onToggleSustainedPerf = { viewModel.toggleFixedPerformanceMode() },
                            isGameDndActive = isGameDndActive,
                            onToggleGameDnd = { viewModel.toggleGameDnd() },
                            isPhantomProtectionActive = isPhantomProtectionActive,
                            onTogglePhantom = { viewModel.togglePhantomProtection() },
                            isBatteryThrottleOff = isBatteryThrottleOff,
                            onToggleBattery = { viewModel.toggleBatteryThrottle() },
                            onKillBackground = { viewModel.killBackgroundApps(); AdManager.onFeatureUsed(adContext.findActivity()) },
                            onStorageMaintenance = { viewModel.runStorageMaintenance(); AdManager.onFeatureUsed(adContext.findActivity()) },
                            onRestoreDefaults = { viewModel.restoreDefaults() }
                        )
                    }
                    item(key = "ad_tile") {
                        ActionTile(
                            modifier = Modifier.fillMaxWidth(),
                            title = if (isAdFree) "Ads are off for now" else "Go ad-free for 1 hour",
                            subtitle = if (isAdFree) "感谢你支持 HyperBoost！" else "观看一段短视频，可暂时隐藏广告。",
                            icon = Icons.Default.Favorite,
                            tint = NeonGreen,
                            onClick = {
                                AdManager.showRewarded(adContext.findActivity()) { msg ->
                                    adScope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            }
                        )
                    }
                }

                DashTab.Monitor -> {
                    item(key = "telemetry") {
                        LiveTelemetrySection(telemetry = telemetry)
                    }
                }

                DashTab.Tools -> {
                    item(key = "more_tools") {
                        ExtraTweaksSection(viewModel = viewModel)
                    }
                    item(key = "advanced_tweaks") {
                        AdvancedTweaksSection(viewModel = viewModel)
                    }
                    item(key = "hud_controls") {
                        HudControlsCard(
                            isHudRunning = isHudRunning,
                            isCrosshairActive = isCrosshairActive,
                            isAccessibilityActive = isAccessibilityActive,
                            onToggleHud = { viewModel.toggleHudOverlay() },
                            onToggleCrosshair = { viewModel.toggleCrosshair() },
                            onConfigureCrosshair = { showCrosshairDialog = true },
                            onOpenOverlaySettings = onOpenOverlaySettings,
                            onOpenAccessibilitySettings = onOpenAccessibilitySettings
                        )
                    }
                }

                DashTab.Games -> {
                    item(key = "games") {
                        GameLauncherSection(
                            games = games,
                            onLaunchGame = { viewModel.launchGame(it) },
                            onToggleGameOpt = { viewModel.toggleGameOptimization(it) },
                            onCompileShaders = { viewModel.compileGameShaders(it) },
                            onConfigureGameMode = { configuringModeGame = it }
                        )
                    }
                }

                DashTab.Snapdragon -> {
                    item(key = "snapdragon_7_gen_3_center") {
                        Snapdragon7Gen3PerformancePage(
                            chipsetName = chipsetName,
                            isSupported = isSnapdragon7Gen3,
                            isProfileActive = isSnapdragonProfileActive,
                            isBusy = isBusy,
                            telemetry = telemetry,
                            games = games,
                            onToggleProfile = {
                                if (isSnapdragonProfileActive) viewModel.disableSnapdragon7Gen3Profile()
                                else viewModel.applySnapdragon7Gen3Profile()
                            },
                            onToggleWhitelist = { viewModel.toggleGameOptimization(it) },
                            onSetPerformanceMode = { viewModel.setGameMode(it.packageName, "performance") },
                            onCompileAppProfile = { viewModel.compileGameShaders(it) }
                        )
                    }
                }
            }
        }
    }

    if (showCrosshairDialog) {
        CrosshairConfigDialog(
            viewModel = viewModel,
            onDismiss = { showCrosshairDialog = false }
        )
    }

    if (showAdbGuideDialog) {
        AdbGuideDialog(onDismiss = { showAdbGuideDialog = false })
    }
    if (showFeedbackDialog) {
        FeedbackDialog(
            onDismiss = { showFeedbackDialog = false },
            onSubmit = { category, message -> FeedbackRepository.submit(adContext, category, message) },
            onGitHubFallback = { category, message -> FeedbackRepository.issueUrl(adContext, category, message) },
            onResult = { sent ->
                if (sent) showFeedbackDialog = false
                adScope.launch {
                    snackbarHostState.showSnackbar(
                        if (sent) "Thanks, your feedback was sent."
                        else "Feedback was not sent. You can still send it from GitHub."
                    )
                }
            }
        )
    }
    configuringModeGame?.let { game ->
        GameModeDialog(
            game = game,
            onDismiss = { configuringModeGame = null },
            onSelect = { mode -> viewModel.setGameMode(game.packageName, mode) }
        )
    }
}

@Composable
private fun FeedbackDialog(
    onDismiss: () -> Unit,
    onSubmit: suspend (String, String) -> Result<Unit>,
    onGitHubFallback: (String, String) -> String,
    onResult: (Boolean) -> Unit
) {
    var category by rememberSaveable { mutableStateOf("Idea") }
    var message by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shareCapability by remember { mutableStateOf(CapabilityReporter.isEnabled(context)) }

    fun openOnGitHub() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(onGitHubFallback(category, message.trim())))
            )
            onDismiss()
        }.onFailure { error = "Couldn't open the browser. The repository is github.com/A-124/hyperboost-engine-pro." }
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("Send feedback") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Tell us what you think. Your message includes the app version, Android version, and device model, but no account or contact details.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Idea", "Bug", "Other").forEach { option ->
                        FilterChip(selected = category == option, onClick = { category = option }, label = { Text(option) })
                    }
                }
                OutlinedTextField(
                    value = message,
                    onValueChange = { if (it.length <= 2000) message = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("你的反馈") },
                    placeholder = { Text("请写下你遇到的问题或建议。") },
                    minLines = 4,
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    supportingText = { Text("${message.length}/2000") }
                )

                // Shown only after a failed attempt: the real reason, plus a path that always works.
                error?.let { reason ->
                    Text(reason, style = MaterialTheme.typography.bodySmall, color = DangerRed)
                    TextButton(
                        onClick = { openOnGitHub() },
                        enabled = message.isNotBlank(),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("改为在 GitHub 提交") }
                }

                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("分享设备兼容性信息", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Anonymous. Records which settings your device accepts or rejects — never values, app names or messages.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HbSwitch(
                        checked = shareCapability,
                        onCheckedChange = { enabled ->
                            shareCapability = enabled
                            CapabilityReporter.setEnabled(context, enabled)
                            if (enabled) CapabilityReporter.flush()
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = message.isNotBlank() && !submitting,
                onClick = {
                    submitting = true
                    error = null
                    scope.launch {
                        val result = runCatching { onSubmit(category, message.trim()) }
                            .getOrElse { Result.failure(it) }
                        submitting = false
                        if (result.isSuccess) {
                            onResult(true)
                        } else {
                            // Surface the actual reason instead of blaming the connection.
                            error = result.exceptionOrNull()?.message?.take(200)
                                ?: "Feedback could not be sent."
                            onResult(false)
                        }
                    }
                }
            ) { if (submitting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Send") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !submitting) { Text("Cancel") } }
    )
}

/**
 * XZ mode card: one tap applies the supported rootless modules. Shows verified module count
 * and state, and the whole card is tappable (the switch stays as a precise control).
 */
@Composable
fun XzModeHeroCard(
    isActive: Boolean,
    activeCount: Int,
    totalCount: Int,
    isBusy: Boolean,
    onToggle: () -> Unit,
    onBoost: () -> Unit
) {
    val safeTotal = if (totalCount <= 0) 1 else totalCount
    val shownCount = activeCount.coerceIn(0, safeTotal)
    val targetProgress = (shownCount.toFloat() / safeTotal).coerceIn(0f, 1f)
    val progress by animateFloatAsState(targetValue = targetProgress, label = "xz_mode_progress")
    val statusLabel = when {
        isBusy -> "WORKING"
        isActive && shownCount >= safeTotal -> "ENGAGED"
        isActive -> "PARTIAL"
        else -> "STANDBY"
    }

    HbCard(
        modifier = Modifier.testTag("xz_mode_card"),
        accent = if (isActive) NeonCyan else null,
        onClick = if (isBusy) null else onToggle
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            HbIconBadge(
                icon = Icons.Default.Bolt,
                active = isActive,
                tint = NeonCyan,
                size = 56.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "XZ 模式",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.3.sp
                        ),
                        color = TextPrimary
                    )
                    if (isActive || isBusy) {
                        StatChip(
                            label = when {
                                isBusy -> "WORKING"
                                shownCount >= safeTotal -> "ACTIVE"
                                else -> "PARTIAL"
                            },
                            color = if (isBusy) NeonCyan else if (shownCount >= safeTotal) NeonGreen else ElectricOrange
                        )
                    }
                }
                Text(
                    text = if (isActive) "已启用 $shownCount/$safeTotal 个设备支持的优化模块" else "一键应用设备支持的优化；不支持的项目会跳过并反馈",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            HbSwitch(
                checked = isActive,
                onCheckedChange = { onToggle() },
                enabled = !isBusy,
                modifier = Modifier.testTag("switch_xz_mode")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatTile(
                label = "Modules",
                value = "$shownCount/$totalCount",
                valueColor = NeonCyan,
                modifier = Modifier.weight(1f)
            )
            StatTile(
                label = "Status",
                value = statusLabel,
                valueColor = when (statusLabel) {
                    "ENGAGED" -> NeonGreen
                    "WORKING" -> NeonCyan
                    "PARTIAL" -> ElectricOrange
                    else -> TextSecondary
                },
                modifier = Modifier.weight(1f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0x1FFFFFFF))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(NeonCyan, NeonGreen)))
            )
        }
        Button(
            onClick = onBoost,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = NeonCyan,
                contentColor = DarkBackground,
                disabledContainerColor = NeonCyan.copy(alpha = 0.25f)
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Bolt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isBusy) "正在应用…" else "一键性能拉满", fontWeight = FontWeight.Bold)
        }
        Text(
            "应用设备支持的 XZ 调度，并为当前识别到的游戏请求 Performance 模式；不突破芯片频率或固件温控限制。",
            color = TextMuted,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun Snapdragon7Gen3ProfileCard(
    chipsetName: String,
    isSupported: Boolean,
    isActive: Boolean,
    isBusy: Boolean,
    onApply: () -> Unit
) {
    HbCard(accent = if (isActive) NeonGreen else NeonCyan) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HbIconBadge(
                icon = Icons.Default.Memory,
                active = isActive,
                tint = NeonCyan,
                size = 48.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("骁龙 7 Gen 3 专属优化", color = TextPrimary, fontWeight = FontWeight.Bold)
                Text(
                    text = if (isSupported) chipsetName else "SoC：$chipsetName · 未匹配专属配置",
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
            if (isActive) StatChip(label = "ACTIVE", color = NeonGreen)
        }
        Text(
            text = if (isSupported) {
                "只对游戏白名单中的游戏应用芯片策略；使用系统 Game Mode 与动态温控，不修改全局图形或频率。"
            } else {
                "当前设备未识别为骁龙 7 Gen 3（SM7550），不会套用不匹配的芯片参数。"
            },
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall
        )
        Button(
            onClick = onApply,
            enabled = isSupported && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = NeonGreen,
                contentColor = DarkBackground,
                disabledContainerColor = NeonGreen.copy(alpha = 0.18f)
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Tune, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isActive) "重新应用骁龙配置" else "启用骁龙专属配置", fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Easy Enable Optimization Section: Clear, interactive toggles for all modules.
 */
@Composable
fun EasyEnableOptimizationSection(
    isTouchBoostActive: Boolean,
    onToggleTouch: () -> Unit,
    isZeroAnimationActive: Boolean,
    onToggleAnimations: () -> Unit,
    isWifiGamingActive: Boolean,
    onToggleWifi: () -> Unit,
    isGlobalHighRefreshActive: Boolean,
    onToggleGlobalHighRefresh: () -> Unit,
    selectedRefreshRate: Int,
    supportedRefreshRates: List<Int>,
    onSelectRefreshRate: (Int) -> Unit,
    selectedDns: String?,
    onSelectDns: (String?) -> Unit,
    onTrimCaches: () -> Unit
) {
    val activeCount = listOf(
        isTouchBoostActive,
        isZeroAnimationActive,
        isWifiGamingActive
    ).count { it }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "快捷性能模块",
            trailing = "已启用 $activeCount/3 项"
        )

        // 1. Touch Prediction Card
        EasyToggleCard(
            title = "触控响应优化（系统级）",
            description = "Enables the supported Android touch-prediction setting; unverified debounce and long-press overrides are intentionally left untouched.",
            icon = Icons.Default.TouchApp,
            isActive = isTouchBoostActive,
            onToggle = onToggleTouch,
            tag = "toggle_touch_boost",
            status = if (isTouchBoostActive) "Verified on this device" else null
        )

        // 2. Zero Window Animations Card
        EasyToggleCard(
            title = "关闭窗口动画（0 倍）",
            description = "Eliminates UI transition latency for instantaneous app & game response",
            icon = Icons.Default.Speed,
            isActive = isZeroAnimationActive,
            onToggle = onToggleAnimations,
            tag = "toggle_zero_animations"
        )

        // 3. Wi-Fi Gaming Low-Latency Card
        EasyToggleCard(
            title = "Wi-Fi 低延迟模式（系统级）",
            description = "Reduces power-save Wi-Fi stalls where the device supports it",
            icon = Icons.Default.Wifi,
            isActive = isWifiGamingActive,
            onToggle = onToggleWifi,
            tag = "toggle_wifi_gaming",
            status = if (isWifiGamingActive) "Verified on this device" else null
        )

        HbCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "视频播放兼容性保护",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    "Global Vulkan and SurfaceFlinger overrides are disabled because they affect the whole display pipeline, including video players. Automatic game profiles use per-app Android Game Mode and Doze allowlisting; XZ's general touch, animation, Wi-Fi and power controls remain system-wide.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }

        EasyToggleCard(
            title = "全局高刷 · 持续请求 120Hz",
            description = "将系统 peak/min 刷新率请求锁定在面板支持的 120Hz 档；没有该档位时使用最接近的可用高刷。它不保证游戏渲染达到 120 FPS，系统与固件仍保留最终控制权。",
            icon = Icons.Default.Speed,
            isActive = isGlobalHighRefreshActive,
            onToggle = onToggleGlobalHighRefresh,
            tag = "toggle_global_high_refresh",
            status = if (isGlobalHighRefreshActive) "GLOBAL REQUEST ACTIVE · ${selectedRefreshRate}Hz" else "OFF"
        )

        // Refresh Rate Selector Card
        HbCard(contentPadding = PaddingValues(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(NeonCyan.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(19.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Refresh rate lock",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        if (isGlobalHighRefreshActive) "Global high refresh owns this setting; disable it to choose manually" else "Choose a rate reported as supported by this device",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                }
                StatChip(label = "${selectedRefreshRate}Hz", color = NeonGreen)
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                supportedRefreshRates.forEach { hz ->
                    val isSelected = selectedRefreshRate == hz
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectRefreshRate(hz) },
                        enabled = !isGlobalHighRefreshActive,
                        label = { Text("${hz}Hz") },
                        modifier = Modifier.testTag("btn_hz_$hz"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeonCyan.copy(alpha = 0.16f),
                            selectedLabelColor = NeonCyan,
                            labelColor = TextMuted
                        )
                    )
                }
            }
        }

        // DNS & Cache Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // DNS Selector Card
            Card(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable {
                        when (selectedDns) {
                            null -> onSelectDns(PerformanceEngine.DNS_CLOUDFLARE)
                            PerformanceEngine.DNS_CLOUDFLARE -> onSelectDns(PerformanceEngine.DNS_GOOGLE)
                            else -> onSelectDns(null)
                        }
                    },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, Color(0x12FFFFFF))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Dns, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Text("Gaming DNS", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    }
                    Text(
                        text = when (selectedDns) {
                            PerformanceEngine.DNS_CLOUDFLARE -> "Cloudflare 1.1.1.1"
                            PerformanceEngine.DNS_GOOGLE -> "Google DNS"
                            else -> "系统默认（点击切换）"
                        },
                        fontSize = 11.sp,
                        color = if (selectedDns != null) NeonGreen else TextSecondary,
                        maxLines = 1
                    )
                }
            }

            // Cache Trim Button Card
            Card(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onTrimCaches() },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, Color(0x12FFFFFF))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, tint = ElectricOrange, modifier = Modifier.size(16.dp))
                        Text("整理缓存", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    }
                    Text(
                        text = "Trim app caches (up to 5 GB)",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Resolution presets plus the extra gaming tuning toggles. */
@Composable
fun GamingTuningSection(
    isCachedFreezerActive: Boolean,
    onToggleFreezer: () -> Unit,
    isAdaptiveBrightnessOff: Boolean,
    onToggleAdaptiveBrightness: () -> Unit,
    isShowRefreshRateActive: Boolean,
    onToggleShowRefreshRate: () -> Unit
) {
    val activeCount = listOf(
        isCachedFreezerActive,
        isAdaptiveBrightnessOff,
        isShowRefreshRateActive
    ).count { it }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "更多游戏相关设置",
            trailing = "已启用 $activeCount/3 项"
        )

        EasyToggleCard(
            title = "缓存应用冻结",
            description = "Freezes cached apps more aggressively (Android 11+)",
            icon = Icons.Default.AcUnit,
            isActive = isCachedFreezerActive,
            onToggle = onToggleFreezer,
            tag = "toggle_cached_freezer",
            status = if (isCachedFreezerActive) "Verified on this device" else null
        )

        EasyToggleCard(
            title = "关闭自动亮度",
            description = "Keeps the screen brightness fixed during a session",
            icon = Icons.Default.WbSunny,
            isActive = isAdaptiveBrightnessOff,
            onToggle = onToggleAdaptiveBrightness,
            tag = "toggle_adaptive_brightness",
            status = if (isAdaptiveBrightnessOff) "Verified on this device" else null
        )

        EasyToggleCard(
            title = "显示屏幕刷新率",
            description = "Adds Android's refresh-rate overlay",
            icon = Icons.Default.Speed,
            isActive = isShowRefreshRateActive,
            onToggle = onToggleShowRefreshRate,
            tag = "toggle_show_refresh_rate",
            status = if (isShowRefreshRateActive) "Verified on this device" else null
        )
    }
}

/**
 * Advanced rootless tuning: power / thermal / background-process / storage tweaks plus a
 * one-tap "restore my original settings" panic button.
 */
@Composable
fun AdvancedTuningSection(
    isSustainedPerfActive: Boolean,
    onToggleSustainedPerf: () -> Unit,
    isGameDndActive: Boolean,
    onToggleGameDnd: () -> Unit,
    isPhantomProtectionActive: Boolean,
    onTogglePhantom: () -> Unit,
    isBatteryThrottleOff: Boolean,
    onToggleBattery: () -> Unit,
    onKillBackground: () -> Unit,
    onStorageMaintenance: () -> Unit,
    onRestoreDefaults: () -> Unit
) {
    val activeCount = listOf(
        isSustainedPerfActive,
        isGameDndActive,
        isPhantomProtectionActive,
        isBatteryThrottleOff
    ).count { it }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "高级系统调节",
            trailing = "$activeCount/4 active"
        )

        EasyToggleCard(
            title = "设备全局固定性能模式",
            description = "Requests the device-selected fixed CPU/GPU operating point. It is not a max-clock lock and may still heat up; firmware thermal protection stays active (Android 11+)",
            icon = Icons.Default.Bolt,
            isActive = isSustainedPerfActive,
            onToggle = onToggleSustainedPerf,
            tag = "toggle_sustained_perf"
        )

        EasyToggleCard(
            title = "后台进程策略（实验性）",
            description = "Advanced only; may allow more background processes and increase memory pressure. Not included in XZ mode.",
            icon = Icons.Default.Shield,
            isActive = isPhantomProtectionActive,
            onToggle = onTogglePhantom,
            tag = "toggle_phantom_shield"
        )

        EasyToggleCard(
            title = "关闭省电模式限制（系统级）",
            description = "Disables Battery Saver and Adaptive Battery policies only; does not set CPU clocks or thermal limits",
            icon = Icons.Default.BatteryChargingFull,
            isActive = isBatteryThrottleOff,
            onToggle = onToggleBattery,
            tag = "toggle_battery_throttle"
        )

        EasyToggleCard(
            title = "游戏勿扰模式",
            description = "Priority-only DND: no popups or heads-up banners mid-match",
            icon = Icons.Default.NotificationsOff,
            isActive = isGameDndActive,
            onToggle = onToggleGameDnd,
            tag = "toggle_game_dnd"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActionTile(
                modifier = Modifier.weight(1f),
                title = "清理后台应用",
                subtitle = "Kill cached apps",
                icon = Icons.Default.Memory,
                tint = NeonCyan,
                onClick = onKillBackground,
                compact = true
            )
            ActionTile(
                modifier = Modifier.weight(1f),
                title = "存储维护",
                subtitle = "TRIM + dexopt",
                icon = Icons.Default.Storage,
                tint = ElectricOrange,
                onClick = onStorageMaintenance,
                compact = true
            )
        }

        ActionTile(
            modifier = Modifier.fillMaxWidth(),
            title = "恢复原始设置",
            subtitle = "Undo every tweak back to the exact values you had before",
            icon = Icons.Default.RestartAlt,
            tint = DangerRed,
            onClick = onRestoreDefaults
        )
    }
}

@Composable
fun ActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Card(
        modifier = modifier
            .then(if (compact) Modifier.heightIn(min = 88.dp) else Modifier)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0x12FFFFFF))
    ) {
        if (compact) {
            Column(
                modifier = Modifier.padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(tint.copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
                    }
                    Text(
                        title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                }
                Text(
                    subtitle,
                    fontSize = 10.5.sp,
                    color = TextMuted,
                    maxLines = 2
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(tint.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 2
                    )
                }
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Reusable Easy-Toggle Card with description, icon, and switch.
 */
@Composable
fun EasyToggleCard(
    title: String,
    description: String,
    icon: ImageVector,
    isActive: Boolean,
    onToggle: () -> Unit,
    tag: String,
    status: String? = null
) {
    HbCard(
        accent = if (isActive) NeonCyan else null,
        onClick = onToggle,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HbIconBadge(
                icon = icon,
                active = isActive,
                tint = NeonCyan,
                size = 42.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    fontSize = 11.sp
                )
                if (status != null) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) NeonGreen else TextMuted,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            HbSwitch(
                checked = isActive,
                onCheckedChange = { onToggle() },
                modifier = Modifier.testTag(tag)
            )
        }
    }
}

@Composable
fun ShizukuStatusBanner(
    status: ShizukuManager.ShizukuStatus,
    version: Int,
    onRequestPermission: () -> Unit,
    onOpenGuide: () -> Unit
) {
    val isAuthorized = status == ShizukuManager.ShizukuStatus.AUTHORIZED
    val isRunning = status != ShizukuManager.ShizukuStatus.NOT_RUNNING
    val accent = if (isAuthorized) NeonGreen else DangerRed
    val title = when (status) {
        ShizukuManager.ShizukuStatus.AUTHORIZED -> "Shizuku 已连接"
        ShizukuManager.ShizukuStatus.UNAUTHORIZED -> "需要 Shizuku 授权"
        ShizukuManager.ShizukuStatus.NOT_RUNNING -> "Shizuku 尚未运行"
    }
    val subtitle = if (isAuthorized) {
        "ADB-level privileges active · API v$version"
    } else {
        "Start Shizuku and authorize HyperBoost to use system tuning"
    }

    HbCard(
        accent = accent,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HbIconBadge(
                icon = if (isAuthorized) Icons.Default.CheckCircle else Icons.Default.Warning,
                active = isAuthorized,
                tint = accent,
                size = 42.dp
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            StatChip(
                label = if (isAuthorized) "ACTIVE" else "ACTION",
                color = accent
            )
        }

        if (!isAuthorized) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isRunning) {
                    Button(
                        onClick = onRequestPermission,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_request_shizuku"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = DarkBackground
                        )
                    ) {
                        Text("授予权限", fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = onOpenGuide,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_shizuku_guide")
                ) {
                    Text("设置指南")
                }
            }
        }
    }
}

@Composable
fun LiveTelemetrySection(telemetry: MainViewModel.TelemetryState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "实时设备性能数据",
            trailing = telemetry.fps?.let { "${it.toInt()} FPS" } ?: "暂无帧率数据"
        )

        val fps = telemetry.fps
        val hz = telemetry.refreshRateHz
        val fpsColor = when {
            fps == null -> TextSecondary
            fps >= hz * 0.9f -> NeonGreen
            fps >= hz * 0.5f -> Color(0xFFFFD54F)
            else -> ElectricOrange
        }
        val jank = telemetry.jankPercentage
        val grey = TextSecondary

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryCard(Modifier.weight(1f), 125.dp, "LIVE FPS", Icons.Default.Speed, NeonCyan) {
                Text(
                    text = fps?.let { "${it.toInt()}" } ?: "--",
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = fpsColor
                )
                Text(
                    text = if (fps != null)
                        "1% low ${telemetry.onePercentLowFps?.toInt() ?: "--"} · ${hz}Hz panel"
                    else telemetry.statusNote ?: "No data",
                    fontSize = 10.sp,
                    color = grey,
                    maxLines = 2
                )
            }
            TelemetryCard(Modifier.weight(1f), 125.dp, "FRAMETIME", Icons.Default.Timeline, NeonCyan) {
                Text(
                    text = telemetry.frametimeMs?.let { "$it ms" } ?: "--",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = TextPrimary
                )
                Text(
                    text = jank?.let { "Jank: $it%" } ?: "Jank: --",
                    fontSize = 11.sp,
                    color = when {
                        jank == null -> grey
                        jank < 5f -> NeonGreen
                        else -> DangerRed
                    }
                )
                Text(
                    text = if (fps != null) "via ${telemetry.frameSource}" else "not measuring",
                    fontSize = 10.sp,
                    color = grey
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryCard(Modifier.weight(1f), 120.dp, "CPU / GPU", Icons.Default.Memory, NeonCyan) {
                Text(
                    text = telemetry.cpuUsagePct?.let { "${it.toInt()}% load" } ?: "-- load",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = TextPrimary
                )
                val cpuT = telemetry.cpuTempCelsius?.let { "${it.toInt()}°" } ?: "--"
                val gpuT = telemetry.gpuTempCelsius?.let { "${it.toInt()}°" } ?: "--"
                Text("CPU $cpuT · GPU $gpuT", fontSize = 11.sp, color = grey)
                Text(
                    text = telemetry.cpuFrequencySummary?.let { "READ-ONLY CLK $it" } ?: "CPU clock: unavailable",
                    fontSize = 9.sp,
                    color = grey,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TelemetryCard(Modifier.weight(1f), 120.dp, "MEMORY", Icons.Default.Memory, NeonCyan) {
                Text(
                    text = "${telemetry.ramUsedMb} / ${telemetry.ramTotalMb} MB",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = TextPrimary
                )
                val ramFrac = if (telemetry.ramTotalMb > 0)
                    (telemetry.ramUsedMb.toFloat() / telemetry.ramTotalMb.toFloat()).coerceIn(0f, 1f)
                else 0f
                LinearProgressIndicator(
                    progress = { ramFrac },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = if (ramFrac < 0.8f) NeonCyan else DangerRed,
                    trackColor = Color(0x33FFFFFF)
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TelemetryCard(Modifier.weight(1f), 105.dp, "BATTERY / POWER", Icons.Default.DeviceThermostat, ElectricOrange) {
                val bt = telemetry.batteryTempCelsius
                Text(
                    text = bt?.let { "$it°C" } ?: "--",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = if (bt == null) grey else if (bt < 40f) NeonGreen else DangerRed
                )
                val pw = telemetry.powerDrainMw
                Text(
                    text = when {
                        pw == null -> "功耗不可读取"
                        telemetry.isCharging -> "charging +$pw mW"
                        else -> "drawing $pw mW"
                    },
                    fontSize = 10.sp,
                    color = grey
                )
            }
            TelemetryCard(Modifier.weight(1f), 105.dp, "DISPLAY", Icons.Default.Speed, NeonCyan) {
                Text(
                    text = "${hz}Hz",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = TextPrimary
                )
                Text(text = telemetry.displayResolution, fontSize = 10.sp, color = grey, maxLines = 1)
            }
        }
    }
}

@Composable
private fun TelemetryCard(
    modifier: Modifier,
    height: androidx.compose.ui.unit.Dp,
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.height(height),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0x12FFFFFF))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 0.7.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = TextMuted
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tint.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                }
            }
            content()
        }
    }
}

@Composable
fun HudControlsCard(
    isHudRunning: Boolean,
    isCrosshairActive: Boolean,
    isAccessibilityActive: Boolean,
    onToggleHud: () -> Unit,
    onToggleCrosshair: () -> Unit,
    onConfigureCrosshair: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    HbCard(contentPadding = PaddingValues(16.dp)) {
            SectionHeader(title = "Floating overlay & services")

            // Telemetry HUD Toggle Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Floating Telemetry HUD", fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("Live draggable FPS, frametime curve, and temp", fontSize = 12.sp, color = TextMuted)
                }
                HbSwitch(
                    checked = isHudRunning,
                    onCheckedChange = { onToggleHud() },
                    modifier = Modifier.testTag("switch_hud_overlay")
                )
            }

            HorizontalDivider(color = Color(0x1FFFFFFF))

            // Crosshair Toggle Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Screen Center Crosshair", fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("Hardware crosshair overlay for shooter games", fontSize = 12.sp, color = TextMuted)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = onConfigureCrosshair,
                        modifier = Modifier.testTag("btn_configure_crosshair")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "Crosshair Settings", tint = MaterialTheme.colorScheme.primary)
                    }
                    HbSwitch(
                        checked = isCrosshairActive,
                        onCheckedChange = { onToggleCrosshair() },
                        modifier = Modifier.testTag("switch_crosshair")
                    )
                }
            }

            HorizontalDivider(color = Color(0x1FFFFFFF))

            // Permissions helper buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenOverlaySettings,
                    modifier = Modifier.weight(1f).testTag("btn_overlay_permission")
                ) {
                    Text("Overlay Perms", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.weight(1f).testTag("btn_accessibility_service")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isAccessibilityActive) NeonGreen else DangerRed)
                        )
                        Text("游戏识别服务", fontSize = 12.sp)
                    }
                }
            }
        }
}

@Composable
fun GameLauncherSection(
    games: List<MainViewModel.GameProfile>,
    onLaunchGame: (MainViewModel.GameProfile) -> Unit,
    onToggleGameOpt: (MainViewModel.GameProfile) -> Unit,
    onCompileShaders: (MainViewModel.GameProfile) -> Unit,
    onConfigureGameMode: (MainViewModel.GameProfile) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            title = "游戏档案",
            trailing = "${games.size} apps"
        )

        if (games.isEmpty()) {
            HbCard(contentPadding = PaddingValues(24.dp)) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("此设备尚未识别到游戏。", color = TextSecondary)
                }
            }
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(games) { game ->
                    GameCard(
                        game = game,
                        onLaunch = { onLaunchGame(game) },
                        onToggleOpt = { onToggleGameOpt(game) },
                        onCompile = { onCompileShaders(game) },
                        onConfigureGameMode = { onConfigureGameMode(game) }
                    )
                }
            }
        }
    }
}

@Composable
fun GameCard(
    game: MainViewModel.GameProfile,
    onLaunch: () -> Unit,
    onToggleOpt: () -> Unit,
    onCompile: () -> Unit,
    onConfigureGameMode: () -> Unit
) {
    val modeLabel = when (game.gameMode) {
        "performance" -> "性能优先"
        "standard" -> "标准"
        "battery" -> "省电"
        else -> "系统默认"
    }
    val statusText = when {
        game.isCompiled -> "应用代码预编译完成"
        game.isOptimized -> "已加入游戏白名单"
        else -> "普通配置"
    }
    val statusColor = when {
        game.isCompiled -> NeonGreen
        game.isOptimized -> NeonCyan
        else -> TextSecondary
    }
    Card(
        modifier = Modifier
            .width(176.dp)
            .height(218.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (game.isOptimized) {
            BorderStroke(1.dp, Brush.verticalGradient(listOf(NeonCyan.copy(alpha = 0.75f), NeonGreen.copy(alpha = 0.45f))))
        } else {
            BorderStroke(1.dp, Color(0x12FFFFFF))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                if (game.icon != null) {
                    val bitmap = remember(game.icon) {
                        game.icon.toBitmap(96, 96).asImageBitmap()
                    }
                    Image(
                        bitmap = bitmap,
                        contentDescription = game.appName,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, Color(0x10FFFFFF), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = TextSecondary)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onConfigureGameMode,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Default.Tune,
                            contentDescription = "游戏性能模式",
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    HbSwitch(
                        checked = game.isOptimized,
                        onCheckedChange = { onToggleOpt() }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = game.appName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    color = TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = "$statusText · $modeLabel",
                        fontSize = 10.sp,
                        color = statusColor,
                        maxLines = 1
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onCompile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(0.dp),
                    border = BorderStroke(1.dp, Color(0x1FFFFFFF))
                ) {
                    Text("预编译应用代码", fontSize = 10.sp, color = TextSecondary)
                }

                Button(
                    onClick = onLaunch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonCyan,
                        contentColor = DarkBackground
                    )
                ) {
                    Text("启动游戏", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GameModeDialog(
    game: MainViewModel.GameProfile,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val modes = listOf(
        "performance" to "性能优先",
        "standard" to "标准",
        "battery" to "省电"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("游戏性能模式") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(game.appName, fontWeight = FontWeight.Bold)
                Text(
                    "需要安卓 12 或更新版本。仅当该游戏加入白名单并进入前台时应用；实际支持情况取决于设备厂商。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    modes.forEach { (id, label) ->
                        FilterChip(
                            selected = game.gameMode == id,
                            onClick = {
                                onSelect(id)
                                onDismiss()
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun CrosshairConfigDialog(
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val currentColorHex by viewModel.crosshairColorHex.collectAsState()
    val currentSize by viewModel.crosshairSizeDp.collectAsState()
    val currentStroke by viewModel.crosshairStrokeDp.collectAsState()

    var selectedColor by remember { mutableStateOf(currentColorHex) }
    var selectedSize by remember { mutableStateOf(currentSize) }
    var selectedStroke by remember { mutableStateOf(currentStroke) }

    val presetColors = listOf(
        0xFF00E5FF.toInt(), // Cyan
        0xFF00E676.toInt(), // Green
        0xFFFF5252.toInt(), // Red
        0xFFFFD600.toInt(), // Yellow
        0xFFFFFFFF.toInt()  // White
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("准星悬浮窗设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Color Picker Row
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("准星颜色", fontSize = 12.sp, color = TextMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        presetColors.forEach { color ->
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(color))
                                    .border(
                                        width = if (selectedColor == color) 3.dp else 1.dp,
                                        color = if (selectedColor == color) TextPrimary else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = color }
                            )
                        }
                    }
                }

                // Size Slider
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Reticle Size: ${selectedSize}dp", fontSize = 12.sp, color = TextMuted)
                    Slider(
                        value = selectedSize.toFloat(),
                        onValueChange = { selectedSize = it.toInt() },
                        valueRange = 16f..48f,
                        steps = 7
                    )
                }

                // Stroke Slider
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Stroke Thickness: ${selectedStroke}dp", fontSize = 12.sp, color = TextMuted)
                    Slider(
                        value = selectedStroke.toFloat(),
                        onValueChange = { selectedStroke = it.toInt() },
                        valueRange = 1f..6f,
                        steps = 4
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.updateCrosshairSettings(selectedColor, selectedSize, selectedStroke)
                    onDismiss()
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AdbGuideDialog(onDismiss: () -> Unit) {
    val steps = listOf(
        "1. 从应用商店或 Shizuku 官方页面安装 Shizuku。",
        "2. 打开系统设置中的“关于手机”，连续点击“版本号”以开启开发者选项。",
        "3. 进入开发者选项，开启无线调试，并保持 Wi-Fi 连接。",
        "4. 打开 Shizuku，按照无线调试页面的步骤使用配对码完成配对。",
        "5. 在 Shizuku 中通过无线调试启动服务。",
        "6. 返回本应用，点击顶部刷新按钮，再点击“授予权限”。"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Shizuku 快速设置指南") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "需要安卓 11 或更新版本，无需电脑。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NeonCyan
                )
                steps.forEach { step ->
                    Text(step, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Text(
                    "手机重启后，可能需要重新启动 Shizuku 服务。",
                    style = MaterialTheme.typography.bodySmall,
                    color = NeonGreen
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("知道了")
            }
        }
    )
}