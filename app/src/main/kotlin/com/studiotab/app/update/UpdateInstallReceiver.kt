package com.studiotab.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import com.studiotab.app.StudioTabApp

/** Reçoit les réponses d'Android pendant l'installation de la mise à jour. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = (context.applicationContext as StudioTabApp).container.updater
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android demande la confirmation de l'utilisateur (fenêtre « Mettre à jour cette appli ? »).
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirm)
                } else {
                    updater.installFailed("Android n'a pas affiché la confirmation d'installation")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // l'appli est remplacée et redémarrera
            PackageInstaller.STATUS_FAILURE_ABORTED -> updater.installFailed("installation annulée")
            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                updater.installFailed("installation refusée (code $status) $detail".trim())
            }
        }
    }
}
