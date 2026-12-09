package com.nimaa.hidara.data.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import com.nimaa.hidara.graph

/** Android's answer to an install handed over by [Updater.install]. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = context.graph.updater
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> updater.confirm(
                context,
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java),
                intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
            )
            // Installed: this process ends now and the new version takes over (UpdatedReceiver)
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> updater.notInstalled(cancelled = true, message = null)
            else -> updater.notInstalled(cancelled = false, message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }

    companion object {
        const val VERSION = "version"
    }
}

/** Runs in the new version right after an update was installed. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) context.graph.updater.updated(context)
    }
}
