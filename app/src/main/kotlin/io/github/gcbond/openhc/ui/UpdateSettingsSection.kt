package io.github.gcbond.openhc.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.gcbond.openhc.BuildConfig
import io.github.gcbond.openhc.R
import io.github.gcbond.openhc.platform.log.Log
import io.github.gcbond.openhc.update.GitHubReleases
import io.github.gcbond.openhc.update.ReleaseApk
import io.github.gcbond.openhc.update.ReleaseVersion
import io.github.gcbond.openhc.update.UpdateFailure
import io.github.gcbond.openhc.update.UpdateHttpFailure
import io.github.gcbond.openhc.update.UpdateInstaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.net.ssl.SSLException

@Composable
internal fun UpdateSettingsSection() {
    var showing by remember { mutableStateOf(false) }
    SettingsGroup(stringResource(R.string.update_title)) {
        GroupRow(spacing = 8.dp) {
            RowHeader(
                stringResource(R.string.update_installed, BuildConfig.VERSION_NAME),
                stringResource(R.string.update_source),
            )
            ActionButton(stringResource(R.string.update_check), onClick = { showing = true })
        }
    }
    if (showing) UpdateDialog { showing = false }
}

@Composable
private fun UpdateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val repository = remember(app) { GitHubReleases(app) }
    val installed = remember { ReleaseVersion.parse(BuildConfig.VERSION_NAME) }
    var releases by remember { mutableStateOf(emptyList<ReleaseApk>()) }
    var selected by remember { mutableStateOf<ReleaseApk?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf(false) }

    fun setStatus(text: String?, warn: Boolean = false) {
        status = text
        warning = warn
    }

    fun checkForUpdates() {
        if (busy) return
        busy = true
        releases = emptyList()
        selected = null
        setStatus(context.getString(R.string.update_checking))
        scope.launch {
            try {
                releases = withContext(Dispatchers.IO) { repository.list() }
                selected = releases.firstOrNull()
                val message = when {
                    releases.isEmpty() -> R.string.update_empty
                    installed != null && releases.first().version <= installed -> R.string.update_up_to_date
                    else -> null
                }
                setStatus(message?.let { context.getString(it) })
            } catch (error: Exception) {
                setStatus(updateMessage(context, error), warn = true)
            } finally {
                busy = false
            }
        }
    }

    fun install(apk: ReleaseApk) {
        if (busy) return
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val permission = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", app.packageName, null))
            val opened = runCatching { context.startActivity(permission) }.isSuccess
            setStatus(context.getString(if (opened) R.string.update_allow_install else R.string.update_install_failed), warn = !opened)
            return
        }
        busy = true
        progress = 0
        setStatus(null)
        scope.launch {
            var sessionId: Int? = null
            try {
                withContext(Dispatchers.IO) {
                    val temporary = File.createTempFile("openhc-update-", ".apk", app.cacheDir)
                    try {
                        repository.download(apk, temporary) { progress = it }
                        sessionId = UpdateInstaller.prepare(app, temporary)
                    } finally {
                        temporary.delete()
                    }
                }
                ensureActive()
                UpdateInstaller.commit(app, checkNotNull(sessionId))
                sessionId = null
                setStatus(context.getString(R.string.update_confirm_system))
            } catch (error: Exception) {
                setStatus(updateMessage(context, error), warn = true)
            } finally {
                sessionId?.let { UpdateInstaller.abandon(app, it) }
                progress = null
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { checkForUpdates() }
    UpdatePage(
        releases = releases,
        selected = selected,
        installed = installed,
        busy = busy,
        progress = progress,
        status = status,
        warning = warning,
        onDismiss = {
            scope.cancel()
            onDismiss()
        },
        onRefresh = ::checkForUpdates,
        onChoose = { apk ->
            selected = apk
            setStatus(null)
        },
        onInstall = ::install,
    )
}

@Composable
private fun UpdatePage(
    releases: List<ReleaseApk>,
    selected: ReleaseApk?,
    installed: ReleaseVersion?,
    busy: Boolean,
    progress: Int?,
    status: String?,
    warning: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onChoose: (ReleaseApk) -> Unit,
    onInstall: (ReleaseApk) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val compact = LocalCompact.current
        Box(Modifier.fillMaxWidth().fillMaxHeight().padding(14.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(0.94f)
                    .clip(RoundedCornerShape(Dimens.CardRadius)).background(Palette.Raised).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.update_title), style = UiType.status, color = Palette.Text)
                    ActionButton(stringResource(if (busy) R.string.update_cancel else R.string.update_close), onClick = onDismiss)
                }
                Text(stringResource(R.string.update_installed, BuildConfig.VERSION_NAME), style = UiType.rowTitle(compact), color = Palette.Text)
                if (selected != null) {
                    Text(
                        stringResource(R.string.update_latest, releases.first().tag),
                        style = UiType.rowSummary(compact), color = Palette.Muted,
                    )
                    VersionMenu(releases, selected, installed, busy, onChoose)
                }
                Column(Modifier.weight(1f)) {
                    if (selected != null) key(selected.tag) { ReleaseDetails(selected) }
                }
                status?.let { RowNote(it, warn = warning) }
                progress?.let {
                    val text = if (it == 100) stringResource(R.string.update_verifying)
                        else stringResource(R.string.update_downloading, it)
                    RowNote(text, warn = false)
                }
                if (selected != null) {
                    val action = when {
                        installed != null && selected.version < installed -> R.string.update_install_older
                        selected.version == installed -> R.string.update_reinstall
                        selected == releases.first() -> R.string.update_install_latest
                        else -> R.string.update_install_selected
                    }
                    ActionButton(
                        stringResource(action, selected.tag),
                        onClick = { onInstall(selected) },
                        modifier = Modifier.fillMaxWidth(),
                        kind = ActionKind.PRIMARY,
                        enabled = !busy,
                    )
                } else if (!busy) {
                    ActionButton(stringResource(R.string.update_check), onClick = onRefresh)
                }
            }
        }
    }
}

@Composable
private fun VersionMenu(
    releases: List<ReleaseApk>,
    selected: ReleaseApk,
    installed: ReleaseVersion?,
    busy: Boolean,
    onChoose: (ReleaseApk) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        ActionButton(
            stringResource(R.string.update_choose_version, selected.tag),
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
        )
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 300.dp)) {
            releases.forEach { apk ->
                val label = when {
                    installed != null && apk.version < installed -> stringResource(R.string.update_older_label, apk.tag)
                    apk.version == installed -> stringResource(R.string.update_current_label, apk.tag)
                    else -> apk.tag
                }
                DropdownMenuItem(
                    text = { Text(label, style = UiType.rowTitle(LocalCompact.current), color = Palette.Text) },
                    onClick = {
                        expanded = false
                        onChoose(apk)
                    },
                )
            }
        }
    }
}

@Composable
private fun ReleaseDetails(apk: ReleaseApk) {
    val compact = LocalCompact.current
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(apk.title.ifBlank { apk.tag }, style = UiType.status, color = Palette.Text)
        if (apk.publishedAt.isNotBlank()) {
            Text(
                stringResource(R.string.update_published, apk.publishedAt.substringBefore('T')),
                style = UiType.rowSummary(compact), color = Palette.Muted,
            )
        }
        Text(
            stringResource(R.string.update_apk_info, apk.name, apk.size / (1024.0 * 1024.0)),
            style = UiType.rowSummary(compact), color = Palette.Muted,
        )
        Text(stringResource(R.string.update_notes), style = UiType.rowTitle(compact), color = Palette.Text)
        Text(
            apk.notes.ifBlank { stringResource(R.string.update_no_notes) },
            style = UiType.rowDesc(compact), color = Palette.Text,
        )
    }
}

private fun updateMessage(context: Context, error: Exception): String {
    // 取消应由协程处理。网络异常不记录完整错误文本，避免输出带签名的 CDN 地址。
    if (error is CancellationException) throw error
    Log.w("OpenHC-Update", error.javaClass.simpleName)
    return when (error) {
        is UpdateFailure -> context.getString(error.reason)
        is UpdateHttpFailure -> context.getString(R.string.update_http_error, error.status)
        is SSLException -> context.getString(R.string.update_tls_error)
        else -> context.getString(R.string.update_error)
    }
}
