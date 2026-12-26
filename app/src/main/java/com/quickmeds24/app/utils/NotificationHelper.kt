package com.quickmeds24.app.utils

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.quickmeds24.app.MainActivity
import com.quickmeds24.app.R
import com.quickmeds24.app.data.model.InAppPushNotification
import com.quickmeds24.app.data.model.PushType

/**
 * NotificationHelper
 * High-priority Android notifications with crisp custom chime (R.raw.order_update_chime)
 * for all order milestones (Order Accepted, Rider Assigned, Handed to Rider / Picked Up, Delivered).
 */
object NotificationHelper {

    private const val CHANNEL_ID = "qm_user_updates_v2"
    private const val CHANNEL_NAME = "Order & Delivery Updates"
    private val shownKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun getChimeUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.order_update_chime}")

    fun initChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Live alerts with sound when pharmacy accepts, rider picks up, or order arrives"
                enableVibration(true)
                enableLights(true)
                vibrationPattern = longArrayOf(0, 220, 120, 220)
                setSound(getChimeUri(context), audioAttrs)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun showSystemNotification(context: Context, push: InAppPushNotification) {
        if (!shownKeys.add(push.id)) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        initChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            push.type.ordinal,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(push.title)
            .setContentText(push.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(push.message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(getChimeUri(context))
            .setVibrate(longArrayOf(0, 220, 120, 220))
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()

        val notifId = when (push.type) {
            PushType.ORDER_CONFIRMED -> if (push.title.contains("Accepted", ignoreCase = true)) 1000 else 1001
            PushType.ORDER_PICKED -> 1002
            PushType.DRIVER_ARRIVED -> 1003
        }
        try {
            manager.notify(notifId, notification)
        } catch (_: SecurityException) {
        }
    }
}
