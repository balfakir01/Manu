package com.manu.dataguard.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import com.manu.dataguard.R
import com.manu.dataguard.data.AppInfo
import com.manu.dataguard.data.AppResolver
import com.manu.dataguard.data.Rules
import com.manu.dataguard.data.Tracker
import com.manu.dataguard.ui.AppDetailActivity

/**
 * "PC Optimum just contacted LexisNexis ThreatMetrix" — raised the first time an app reaches a
 * tracking company, with a one-tap Block. One notification per app, updated in place.
 */
class TrackerAlerts(private val ctx: Context) {

    companion object {
        private const val CHANNEL = "tracker_alerts"
        private const val ID_BASE = 1000
        fun notificationId(pkg: String) = ID_BASE + (pkg.hashCode() and 0xFFFFF)
    }

    private val rules = Rules.get(ctx)
    private val nm = ctx.getSystemService(NotificationManager::class.java).apply {
        createNotificationChannel(
            NotificationChannel(CHANNEL, "New tracker alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When an app contacts a tracking company for the first time"
            }
        )
    }

    /** Call for every allowed lookup of a known tracker. */
    fun onTrackerContacted(app: AppInfo, tracker: Tracker) {
        if (app.pkg == AppResolver.UNKNOWN || app.pkg.startsWith("uid:")) return
        if (!rules.markTrackerSeen(app.pkg, tracker.company)) return     // not new for this app
        if (!rules.alertNewTrackers || rules.inQuietPeriod()) return       // remembered, but silent
        show(app, tracker)
    }

    private fun show(app: AppInfo, tracker: Tracker) {
        val id = notificationId(app.pkg)
        val open = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, AppDetailActivity::class.java)
                .putExtra(AppDetailActivity.EXTRA_PKG, app.pkg)
                .putExtra(AppDetailActivity.EXTRA_LABEL, app.label)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val block = PendingIntent.getBroadcast(
            ctx, id,
            Intent(ctx, BlockReceiver::class.java)
                .putExtra(BlockReceiver.EXTRA_PKG, app.pkg)
                .putExtra(BlockReceiver.EXTRA_DOMAIN, tracker.domain)
                .putExtra(BlockReceiver.EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("${app.label} contacted ${tracker.company}")
            .setContentText("${tracker.category} · ${tracker.domain}")
            .setStyle(
                Notification.BigTextStyle().bigText(
                    "${tracker.category} company, first time this app has reached it (${tracker.domain}). " +
                        "Block it to stop ${app.label} sending it data."
                )
            )
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(null as Icon?, "Block ${tracker.company}", block).build())
            .build()
        try {
            nm.notify(id, n)
        } catch (_: SecurityException) {
            // Notifications not allowed; the event is still in the app's history.
        }
    }
}

/** Handles the notification's "Block" button: blocks that tracker for that app only. */
class BlockReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_DOMAIN = "domain"
        const val EXTRA_ID = "id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(EXTRA_PKG) ?: return
        val domain = intent.getStringExtra(EXTRA_DOMAIN) ?: return
        Rules.get(context).blockForApp(pkg, domain)
        context.getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra(EXTRA_ID, 0))
    }
}
