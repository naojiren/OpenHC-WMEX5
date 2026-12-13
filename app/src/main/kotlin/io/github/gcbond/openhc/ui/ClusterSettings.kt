package io.github.gcbond.openhc.ui

import android.content.ActivityNotFoundException
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.gcbond.openhc.R
import io.github.gcbond.openhc.core.session.NavigationInputStatus
import io.github.gcbond.openhc.projection.WmCluster
import io.github.gcbond.openhc.startup.BootStart

@Composable
internal fun ClusterSettings(cluster: WmCluster) {
    val context = LocalContext.current
    var overlay by remember(context) { mutableStateOf(BootStart.canDrawOverlays(context)) }
    var previewAfterPermission by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        overlay = BootStart.canDrawOverlays(context)
        if (previewAfterPermission) cluster.showPreview()
        previewAfterPermission = false
    }
    val openPermission = { preview: Boolean ->
        previewAfterPermission = preview
        try {
            permission.launch(BootStart.overlaySettingsIntent(context))
        } catch (_: ActivityNotFoundException) {
            previewAfterPermission = false
            Toast.makeText(context, R.string.settings_boot_no_settings_page, Toast.LENGTH_LONG).show()
            if (preview) cluster.showPreview()
        }
    }
    SwitchRow(
        title = stringResource(R.string.wm_cluster_title),
        summary = stringResource(R.string.wm_cluster_summary),
        checked = cluster.enabled,
        description = stringResource(R.string.wm_cluster_hint),
        onCheckedChange = cluster::changeEnabled,
    )
    if (cluster.enabled) {
        val status = when (cluster.inputStatus) {
            NavigationInputStatus.REQUESTING -> R.string.wm_cluster_data_requesting
            NavigationInputStatus.NO_REPLY -> R.string.wm_cluster_data_no_reply
            NavigationInputStatus.NOT_SHARED -> R.string.wm_cluster_data_not_shared
            NavigationInputStatus.WAITING_FOR_GUIDANCE -> R.string.wm_cluster_data_waiting
            NavigationInputStatus.UNREADABLE -> R.string.wm_cluster_data_unreadable
            NavigationInputStatus.RECEIVING -> R.string.wm_cluster_data_received
            NavigationInputStatus.CLOSED -> R.string.wm_cluster_data_closed
            null -> R.string.wm_cluster_data_disconnected
        }
        GroupRow {
            RowDescription(stringResource(R.string.wm_cluster_data_status, stringResource(status)))
        }
    }
    val targets = cluster.targets
    if (targets.isEmpty()) {
        GroupRow {
            RowDescription(stringResource(R.string.wm_cluster_no_display))
        }
    } else {
        val saved = cluster.selection
        val choices = if (saved != null && targets.none { it.key == saved }) {
            listOf(null) + targets.map { it.key } + saved
        } else {
            listOf(null) + targets.map { it.key }
        }
        ChoiceRow(
            title = stringResource(R.string.wm_cluster_display),
            summary = stringResource(R.string.wm_cluster_display_summary),
            options = choices.map { key ->
                if (key == null) stringResource(R.string.settings_choice_auto)
                else targets.firstOrNull { it.key == key }?.label ?: stringResource(R.string.wm_cluster_no_display)
            },
            selected = choices.indexOf(saved),
        ) { cluster.select(choices[it]) }
        val needsPermission = Build.VERSION.SDK_INT == Build.VERSION_CODES.M && !overlay
        if (needsPermission) {
            GroupRow(spacing = 8.dp) {
                RowDescription(stringResource(R.string.wm_cluster_overlay_hint))
                ActionButton(text = stringResource(R.string.wm_cluster_overlay), onClick = { openPermission(false) })
            }
        }
        GroupRow {
            ActionButton(text = stringResource(R.string.wm_cluster_preview), onClick = {
                if (needsPermission) openPermission(true) else cluster.showPreview()
            })
        }
    }
}
