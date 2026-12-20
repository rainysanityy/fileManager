// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import app.securefiles.ui.OperationCenter

/**
 * Foreground service whose only job is to keep the process alive, with a
 * visible notification, while a long file operation runs in the background.
 *
 * It does no file work itself and takes no data from its intents: the three
 * actions are plain signals. It is not exported, so only this app can send them.
 * The notification deliberately shows no file names, since notifications can be
 * visible on the lock screen.
 */
class OperationService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start must be answered with startForeground, also the stop signal.
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: getString(R.string.notification_working)
        startForeground(NOTIFICATION_ID, notification(title), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        when (intent?.action) {
            ACTION_CANCEL -> OperationCenter.cancel()
            ACTION_STOP -> finish()
            else -> if (!OperationCenter.isActive) finish() // nothing to keep alive (e.g. after a restart)
        }
        return START_NOT_STICKY
    }

    /** Android limits how long a data-sync service may run; stop cleanly when told to. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        finish()
    }

    private fun finish() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(title: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getService(
            this,
            1,
            Intent(this, OperationService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(title)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, getString(R.string.action_cancel), cancel).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "operations"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_CANCEL = "app.securefiles.action.CANCEL"
        private const val ACTION_STOP = "app.securefiles.action.STOP"
        private const val EXTRA_TITLE = "title"

        /** Returns false when the system does not allow starting the service right now. */
        fun start(context: Context, title: String): Boolean = try {
            context.startForegroundService(
                Intent(context, OperationService::class.java).putExtra(EXTRA_TITLE, title),
            )
            true
        } catch (e: RuntimeException) {
            // E.g. the app is already in the background. The operation continues regardless.
            false
        }

        fun stop(context: Context) {
            try {
                context.startService(Intent(context, OperationService::class.java).setAction(ACTION_STOP))
            } catch (e: RuntimeException) {
                context.stopService(Intent(context, OperationService::class.java))
            }
        }
    }
}
