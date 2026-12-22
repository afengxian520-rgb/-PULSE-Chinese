// app/src/main/java/com/hyperboost/engine/MainActivity.kt
package com.hyperboost.engine

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.ComponentActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.hyperboost.engine.update.CompatibilityResult
import com.hyperboost.engine.update.UpdateInfo
import com.hyperboost.engine.update.UpdateManager
import com.hyperboost.engine.update.UpdatePolicy
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.hyperboost.engine.ads.AdManager
import com.hyperboost.engine.ui.DashboardScreen
import com.hyperboost.engine.ui.MainViewModel
import com.hyperboost.engine.ui.theme.HyperBoostTheme
import java.io.File

/**
 * Main Activity of HyperBoost Engine Pro.
 * Configures edge-to-edge Compose container, binds permissions, and launches the dashboard.
 */
@Composable
private fun HyperBoostStartupScreen(onFinished: () -> Unit) {
    val latestOnFinished by androidx.compose.runtime.rememberUpdatedState(onFinished)
    val activity = androidx.compose.ui.platform.LocalContext.current as? ComponentActivity
    var completed by rememberSaveable { mutableStateOf(false) }
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    var isPrepared by remember { mutableStateOf(false) }
    var shouldResume by remember { mutableStateOf(false) }

    // Hide system bars only while the intro video is on screen, then restore them.
    DisposableEffect(activity?.window) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        val previousBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (previousBehavior != null) controller.systemBarsBehavior = previousBehavior
        }
    }

    // A local startup video must not continue playing audio after the user leaves the app.
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    videoView?.let { playerView ->
                        if (playerView.isPlaying) {
                            playerView.pause()
                            shouldResume = true
                        }
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (shouldResume && isPrepared && !completed) {
                        videoView?.start()
                        shouldResume = false
                    }
                }
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
            videoView?.stopPlayback()
            videoView = null
            isPrepared = false
            shouldResume = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                VideoView(context).apply {
                    videoView = this
                    setVideoURI(
                        Uri.parse("android.resource://${context.packageName}/${com.hyperboost.engine.R.raw.xz_startup}")
                    )
                    setOnCompletionListener {
                        if (!completed) {
                            completed = true
                            latestOnFinished()
                        }
                    }
                    setOnErrorListener { _, _, _ ->
                        if (!completed) {
                            completed = true
                            latestOnFinished()
                        }
                        true
                    }
                    setOnPreparedListener { player ->
                        isPrepared = true
                        player.isLooping = false
                        val activityStarted = activity?.lifecycle?.currentState
                            ?.isAtLeast(Lifecycle.State.STARTED) ?: true
                        if (activityStarted && !completed) {
                            start()
                        } else {
                            shouldResume = true
                        }
                    }
                }
            },
            onRelease = { releasedView ->
                if (videoView === releasedView) videoView = null
                releasedView.stopPlayback()
                isPrepared = false
                shouldResume = false
            }
        )
    }
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private var pendingUpdate: UpdateInfo? = null
    private var pendingInstallDialogShown = false
    private var updateCheckInFlight = false

    /** Where to send the user when the in-app updater cannot finish. Overridden by `update.json`. */
    private var downloadPage: String = UpdateManager.DEFAULT_DOWNLOAD_PAGE

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            // Notification permission handled
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        checkPostNotificationPermission()
        AdManager.init(this)

        setContent {
            HyperBoostTheme {
                var showStartup by rememberSaveable { mutableStateOf(savedInstanceState == null) }
                Crossfade(
                    targetState = showStartup,
                    animationSpec = tween(durationMillis = 260),
                    label = "xz_original_video_startup_transition"
                ) { showIntro ->
                    if (showIntro) {
                        HyperBoostStartupScreen(onFinished = { showStartup = false })
                    } else {
                        DashboardScreen(
                            viewModel = viewModel,
                            onOpenOverlaySettings = { openOverlaySettings() },
                            onOpenAccessibilitySettings = { openAccessibilitySettings() },
                            onCheckForUpdates = { lifecycleScope.launch { checkForUpdates(manual = true) } },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
        checkPendingInstall()
    }

    override fun onStart() {
        super.onStart()
        viewModel.setUiVisible(true)
    }

    override fun onStop() {
        viewModel.setUiVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        viewModel.reevaluateShizuku()
        viewModel.refreshDisplayConfig()

        // Runs on every foreground return, throttled inside. A session that stays open for days
        // would otherwise never learn about a mandatory update.
        lifecycleScope.launch { checkForUpdates(manual = false) }

        // If the user was redirected to settings to grant package install permission,
        // automatically resume the update download once they return.
        val pending = pendingUpdate
        if (pending != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())) {
            pendingUpdate = null
            startUpdateDownload(pending)
        }
        checkPendingInstall()
    }

    private suspend fun checkForUpdates(manual: Boolean) {
        if (updateCheckInFlight) return
        val prefs = getSharedPreferences("hyperboost_updates", Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong("last_check_timestamp", 0L)
        val now = System.currentTimeMillis()

        // Throttle automatic checks to once every 6 hours to avoid GitHub API 403 rate limits
        if (!manual && (now - lastCheck < 6 * 3600 * 1000L)) {
            return
        }

        updateCheckInFlight = true
        // Record the attempt, not the success: a check that fails on every resume would otherwise
        // hammer the API and re-prompt the user each time they come back to the app.
        prefs.edit().putLong("last_check_timestamp", now).apply()

        try {
            // The policy file is read first and independently of the release API. It is the only
            // channel that still works when the updater itself is the thing that is broken.
            val policy = UpdateManager.fetchPolicy()
            downloadPage = policy.downloadPage

            val packageInfo = packageManager.getPackageInfo(packageName, 0)
            val currentName = packageInfo.versionName ?: "0.0.0"
            val currentCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }

            if (UpdateManager.isBlocked(currentName, currentCode, policy)) {
                showBlockedBuildDialog(currentName)
                return
            }

            // Shown after the blocked check so the two dialogs never stack on top of each other.
            showNoticeOnce(policy)

            val update = UpdateManager.fetchLatest()
            val mandatory = UpdateManager.compareVersions(currentName, update.minimumSupportedVersion) < 0
            val available = UpdateManager.isNewer(currentCode, currentName, update)

            if (!mandatory && !available) {
                if (manual) AlertDialog.Builder(this)
                    .setTitle("当前已是最新版本")
                    .setMessage("XZ 模式 $currentName is the latest version.")
                    .setPositiveButton("确定", null)
                    .show()
                return
            }

            // A non-mandatory update the user already declined is not shown again for the same
            // build. Mandatory and blocked updates always re-prompt.
            if (!manual && !mandatory && prefs.getInt("dismissed_code", 0) == update.versionCode) return

            val notes = UpdateManager.formatReleaseNotes(update.notes).take(1200)
            val builder = AlertDialog.Builder(this)
                .setTitle(if (mandatory) "需要更新" else "发现新版本")
                .setMessage("XZ 模式 ${update.version} is available." +
                    (if (mandatory) "\n\n当前安装的版本已停止支持，请更新后继续使用。" else "") +
                    (if (notes.isNotBlank()) "\n\n$notes" else ""))
                .setPositiveButton("下载并安装", null)
                .setCancelable(!mandatory)
            if (!mandatory) builder.setNegativeButton("稍后", null)

            val dialog = builder.create()
            dialog.setOnShowListener {
                if (!mandatory) {
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                        prefs.edit().putInt("dismissed_code", update.versionCode).apply()
                        dialog.dismiss()
                    }
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    dialog.dismiss()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                        pendingUpdate = update
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("需要权限")
                            .setMessage("要安装更新，请在系统设置中允许 XZ 模式安装未知应用。")
                            .setPositiveButton("打开设置") { _, _ ->
                                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                            }
                            .setNegativeButton("取消", null)
                            .show()
                        return@setOnClickListener
                    }
                    startUpdateDownload(update)
                }
            }
            dialog.show()
        } catch (_: Exception) {
            // Keep JSON/API/HTTP internals out of messages shown to ordinary users.
            if (manual) AlertDialog.Builder(this)
                .setTitle("暂时无法检查更新")
                .setMessage(
                    "暂时无法检查更新，请检查网络连接后重试。" +
                        "当前安装的版本未发生变化。"
                )
                .setPositiveButton("确定", null)
                // The check can fail because of the network, a rate limit, or a broken build.
                // Whatever the cause, the user must always be able to reach a download page.
                .setNeutralButton("打开下载页面") { _, _ -> openDownloadPage() }
                .show()
        } finally {
            updateCheckInFlight = false
        }
    }

    /**
     * A build listed in `blockedVersions` (or below the supported floor) is not allowed to keep
     * running. It is shown before the release API is queried, so it still works when the release
     * itself is the problem.
     */
    private fun showBlockedBuildDialog(currentName: String) {
        AlertDialog.Builder(this)
            .setTitle("需要更新")
            .setMessage(
                "XZ 模式 $currentName can no longer be used. " +
                    "请安装当前版本后继续使用。\n\n" +
                    "若应用内更新失败，请打开下载页面并手动安装 APK。"
            )
            .setCancelable(false)
            .setPositiveButton("下载并安装") { _, _ ->
                lifecycleScope.launch {
                    runCatching { UpdateManager.fetchLatest() }
                        .onSuccess { startUpdateDownload(it) }
                        .onFailure { openDownloadPage() }
                }
            }
            .setNeutralButton("打开下载页面") { _, _ -> openDownloadPage() }
            .show()
    }

    /** Shows an advisory from `update.json` once per install. */
    private fun showNoticeOnce(policy: UpdatePolicy) {
        val notice = policy.notice ?: return
        val prefs = getSharedPreferences("hyperboost_updates", Context.MODE_PRIVATE)
        if (prefs.getInt("notice_hash", 0) == notice.hashCode()) return
        prefs.edit().putInt("notice_hash", notice.hashCode()).apply()
        AlertDialog.Builder(this)
            .setTitle("应用提示")
            .setMessage(notice)
            .setPositiveButton("确定", null)
            .setNeutralButton("打开下载页面") { _, _ -> openDownloadPage() }
            .show()
    }

    /** Last resort for every update path: the browser always works, even when the updater cannot. */
    private fun openDownloadPage() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadPage)))
        } catch (_: Exception) {
            AlertDialog.Builder(this)
                .setTitle("无法打开浏览器")
                .setMessage("请手动打开以下地址：\n\n$downloadPage")
                .setPositiveButton("确定", null)
                .show()
        }
    }

    private fun startUpdateDownload(update: UpdateInfo) {
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progress = 0
        }
        val statusText = TextView(this).apply {
            text = "正在准备下载……"
            setPadding(0, 24, 0, 0)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(60, 40, 60, 20)
            addView(progressBar)
            addView(statusText)
        }
        val progressDialog = AlertDialog.Builder(this)
            .setTitle("正在下载 XZ 模式 ${update.version}")
            .setView(layout)
            .setCancelable(false)
            .create()
        progressDialog.show()

        lifecycleScope.launch {
            try {
                val apkFile = UpdateManager.downloadAndInstall(this@MainActivity, update) { bytesDownloaded, totalBytes, percent ->
                    progressBar.progress = percent
                    statusText.text = UpdateManager.formatDownloadProgress(percent, bytesDownloaded, totalBytes)
                }
                progressDialog.dismiss()
                handleDownloadedApk(apkFile, update)
            } catch (e: Exception) {
                progressDialog.dismiss()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("更新失败")
                    .setMessage(
                        (e.message ?: "无法下载或验证更新文件。") +
                            "\n\n你可以从版本发布页面下载 APK 并手动安装。"
                    )
                    .setPositiveButton("确定", null)
                    .setNeutralButton("打开下载页面") { _, _ -> openDownloadPage() }
                    .show()
            }
        }
    }

    private fun handleDownloadedApk(apkFile: File, update: UpdateInfo) {
        val compatibility = UpdateManager.checkSignatureCompatibility(this, apkFile)
        when (compatibility) {
            is CompatibilityResult.Incompatible -> {
                // If signatures differ, Android will reject the install with "Package conflicts with an existing package".
                val savedApk = UpdateManager.saveApkToDownloads(this, apkFile, update.version)
                val location = savedApk?.label
                val message = buildString {
                    append("由于更新包使用了不同的签名证书，无法直接覆盖当前应用。")
                    append("（本地调试版本与正式发布版本之间更新时可能出现此情况。）\n\n")
                    if (location != null) {
                        append("更新文件已保存到：\n$location\n\n")
                        append("安装步骤：\n1. 卸载当前 XZ 模式应用。\n2. 打开下载目录并点击 APK 文件。\n\n")
                    } else {
                        append("更新文件已保存在应用存储空间。\n\n")
                        append("安装步骤：\n1. 卸载当前 XZ 模式应用。\n2. 点击“分享安装包”，并将 APK 保存到可访问的位置。\n\n")
                    }
                    append("分享安装包不会自动完成安装。")
                }

                AlertDialog.Builder(this)
                    .setTitle("检测到安装包冲突")
                    .setMessage(message)
                    .setPositiveButton("卸载当前应用") { _, _ ->
                        startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
                    }
                    .setNeutralButton("分享安装包") { _, _ ->
                        shareApk(apkFile, update.version)
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            else -> {
                markPendingInstall(apkFile, update)
                try {
                    UpdateManager.launchInstallIntent(this, apkFile)
                } catch (e: Exception) {
                    clearPendingInstall()
                    AlertDialog.Builder(this)
                        .setTitle("无法打开安装程序")
                        .setMessage(
                            "无法打开安卓安装程序（${e.message}）。" +
                                "你可以分享 APK 文件并手动完成安装。"
                        )
                        .setPositiveButton("分享安装包") { _, _ -> shareApk(apkFile, update.version) }
                        .setNeutralButton("下载页面") { _, _ -> openDownloadPage() }
                        .setNegativeButton("取消", null)
                        .show()
                }
            }
        }
    }

    private fun markPendingInstall(apk: File, update: UpdateInfo) {
        val targetCode = if (update.versionCode > 0) {
            update.versionCode
        } else {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info?.longVersionCode?.toInt() ?: 0
            } else {
                info?.versionCode ?: 0
            }
        }
        markPendingInstall(apk, targetCode, update.version)
    }

    private fun markPendingInstall(apk: File, targetCode: Int, version: String) {
        pendingInstallDialogShown = false
        getSharedPreferences("hyperboost_updates", Context.MODE_PRIVATE).edit()
            .putInt("pending_install_code", targetCode)
            .putString("pending_install_path", apk.absolutePath)
            .putString("pending_install_version", version)
            .apply()
    }

    private fun clearPendingInstall() {
        getSharedPreferences("hyperboost_updates", Context.MODE_PRIVATE).edit()
            .remove("pending_install_code")
            .remove("pending_install_path")
            .remove("pending_install_version")
            .apply()
    }

    /**
     * The system installer does not report back to us. If the installed versionCode did not reach
     * the target after opening it, offer the APK again instead of leaving the user stuck.
     */
    private fun checkPendingInstall() {
        if (pendingInstallDialogShown) return
        val prefs = getSharedPreferences("hyperboost_updates", Context.MODE_PRIVATE)
        val targetCode = prefs.getInt("pending_install_code", 0)
        if (targetCode <= 0) return

        val info = try {
            packageManager.getPackageInfo(packageName, 0)
        } catch (_: Exception) {
            return
        }
        val currentCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        if (currentCode >= targetCode) {
            clearPendingInstall()
            return
        }

        val path = prefs.getString("pending_install_path", null)
        val apk = path?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L }
        val version = prefs.getString("pending_install_version", "update") ?: "update"
        pendingInstallDialogShown = true

        val builder = AlertDialog.Builder(this)
            .setTitle("更新未完成")
            .setMessage(
                "安卓安装程序未能完成更新至 $version. " +
                    "你可以重新打开已保存的 APK、分享安装包，或再次检查更新。"
            )
            .setOnDismissListener { pendingInstallDialogShown = false }
            .setOnCancelListener {
                pendingInstallDialogShown = false
                clearPendingInstall()
            }

        if (apk != null) {
            builder.setPositiveButton("打开安装包") { _, _ ->
                try {
                    UpdateManager.launchInstallIntent(this, apk)
                    markPendingInstall(apk, targetCode, version)
                } catch (e: Exception) {
                    clearPendingInstall()
                    AlertDialog.Builder(this)
                        .setTitle("无法打开安装程序")
                        .setMessage(e.message ?: "分享 APK 文件并手动安装。")
                        .setPositiveButton("分享安装包") { _, _ -> shareApk(apk, version) }
                        .setNegativeButton("取消", null)
                        .show()
                }
            }
            builder.setNeutralButton("分享安装包") { _, _ ->
                clearPendingInstall()
                shareApk(apk, version)
            }
        } else {
            builder.setPositiveButton("重新检查") { _, _ ->
                clearPendingInstall()
                lifecycleScope.launch { checkForUpdates(manual = true) }
            }
        }
        builder.setNegativeButton("关闭") { _, _ -> clearPendingInstall() }
        builder.show()
    }

    private fun shareApk(apk: File, version: String) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "分享 XZ 模式 $version APK"))
        } catch (e: Exception) {
            AlertDialog.Builder(this)
                .setTitle("无法分享安装包")
                .setMessage(e.message ?: "更新文件仍保存在应用存储空间。")
                .setPositiveButton("确定", null)
                .show()
        }
    }

    private fun checkPostNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun openOverlaySettings() {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (ex: Exception) {
                // Fallback
            }
        }
    }

    private fun openAccessibilitySettings() {
        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
        } catch (e: Exception) {
            // Fallback
        }
    }
}
