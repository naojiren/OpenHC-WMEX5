package io.github.gcbond.openhc.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.content.pm.PackageInfoCompat
import io.github.gcbond.openhc.R
import io.github.gcbond.openhc.platform.log.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

internal object UpdateInstaller {
    const val ACTION_STATUS = "io.github.gcbond.openhc.UPDATE_INSTALL_STATUS"
    private const val INSTALL_ALLOW_DOWNGRADE = 0x80 // Android 6 PackageManager.INSTALL_ALLOW_DOWNGRADE

    // Android 6 支持 v1 签名。升级包沿用当前应用的签名证书。
    @Suppress("DEPRECATION")
    suspend fun prepare(context: Context, apk: File): Int {
        val coroutine = currentCoroutineContext()
        val pm = context.packageManager
        val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        val candidate = pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNATURES)
        val signers = installed.signatures.orEmpty().toSet()
        if (candidate == null || candidate.packageName != installed.packageName ||
            signers.isEmpty() || signers != candidate.signatures.orEmpty().toSet()
        ) throw UpdateFailure(R.string.update_bad_package)
        val downgrade = PackageInfoCompat.getLongVersionCode(candidate) < PackageInfoCompat.getLongVersionCode(installed)
        coroutine.ensureActive()

        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            if (downgrade && Build.VERSION.SDK_INT == Build.VERSION_CODES.M) requestMarshmallowDowngrade(this)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutine.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                        session.fsync(output)
                    }
                }
            }
            return id
        } catch (error: Exception) {
            abandon(context, id)
            throw error
        }
    }

    private fun requestMarshmallowDowngrade(params: PackageInstaller.SessionParams) {
        // API 23 的安装会话接受此标志，但当时没有公开 setter。系统安装器仍会要求确认并校验 APK。
        try {
            val field = PackageInstaller.SessionParams::class.java.getField("installFlags")
            field.setInt(params, field.getInt(params) or INSTALL_ALLOW_DOWNGRADE)
        } catch (error: ReflectiveOperationException) {
            Log.w("OpenHC-Update", "车机未提供 Android 6 降级安装标志，交由系统安装器处理")
        } catch (error: SecurityException) {
            Log.w("OpenHC-Update", "车机限制了安装标志访问，交由系统安装器处理")
        }
    }

    fun commit(context: Context, id: Int) {
        val callback = callback(context, id)
        try {
            context.packageManager.packageInstaller.openSession(id).use { it.commit(callback.intentSender) }
        } catch (error: Exception) {
            callback.cancel()
            throw error
        }
    }

    fun abandon(context: Context, id: Int) {
        runCatching { context.packageManager.packageInstaller.abandonSession(id) }
    }

    @Suppress("UnspecifiedImmutableFlag") // 安装服务需要填入状态和系统确认 Intent。
    fun callback(context: Context, id: Int): PendingIntent {
        val intent = Intent(context, UpdateInstallReceiver::class.java).setAction(ACTION_STATUS)
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, id, intent, flags)
    }
}

/** 只有安装服务能通过显式 PendingIntent 提交安装结果。 */
class UpdateInstallReceiver : BroadcastReceiver() {
    private companion object {
        const val EXTRA_LEGACY_STATUS = "android.content.pm.extra.LEGACY_STATUS"
        const val INSTALL_FAILED_VERSION_DOWNGRADE = -25
    }

    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateInstaller.ACTION_STATUS) return
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (id < 0) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null && runCatching {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess) return
                UpdateInstaller.abandon(context, id)
                showInstallFailure(context)
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> {
                val legacyStatus = intent.getIntExtra(EXTRA_LEGACY_STATUS, 0)
                Log.w("OpenHC-Update", "系统安装返回状态 $legacyStatus")
                if (legacyStatus == INSTALL_FAILED_VERSION_DOWNGRADE) {
                    Toast.makeText(context, R.string.update_system_downgrade_rejected, Toast.LENGTH_LONG).show()
                } else {
                    showInstallFailure(context)
                }
            }
        }
        UpdateInstaller.callback(context, id).cancel()
    }

    private fun showInstallFailure(context: Context) {
        Toast.makeText(context, R.string.update_install_failed, Toast.LENGTH_LONG).show()
    }
}
