package com.example.pogoda.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.pogoda.MainActivity
import com.example.pogoda.R

object WeatherNotificationHelper {
    const val CHANNEL_ID = "weather_changes_channel"
    const val NOTIFICATION_ID = 1001
    const val PREFS_KEY_ENABLED = "NOTIFICATIONS_ENABLED"
    const val PREFS_KEY_ASKED = "NOTIFICATION_PERMISSION_ASKED"
    private const val TAG = "WeatherNotifications"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val appContext = context.applicationContext
            val channel = NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = appContext.getString(R.string.notification_channel_description)
            }
            val manager = appContext.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
            Log.d(TAG, "Zarejestrowano kanał powiadomień: $CHANNEL_ID")
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        val appContext = context.applicationContext

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.d(TAG, "Brak uprawnienia POST_NOTIFICATIONS")
                return false
            }
        }

        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            Log.d(TAG, "Powiadomienia dla całej aplikacji są wyłączone")
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = appContext.getSystemService(NotificationManager::class.java)
            val channel = manager?.getNotificationChannel(CHANNEL_ID)
            if (channel == null) {
                Log.w(TAG, "Kanał '$CHANNEL_ID' nie istnieje")
                return false
            }
            if (channel.importance == NotificationManager.IMPORTANCE_NONE) {
                Log.d(TAG, "Kanał '$CHANNEL_ID' jest wyłączony w ustawieniach systemowych")
                return false
            }
        }

        return true
    }

    @SuppressLint("MissingPermission")
    fun showWeatherNotification(
        context: Context,
        title: String,
        text: String,
        notificationId: Int = NOTIFICATION_ID
    ): Boolean {
        val appContext = context.applicationContext
        if (!canPostNotifications(appContext)) {
            return false
        }

        val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_weather)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .addAction(
                R.drawable.ic_stat_weather,
                appContext.getString(R.string.notification_open_action),
                pendingIntent
            )
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(appContext).notify(notificationId, notification)
        Log.d(TAG, "Wysłano powiadomienie: $title")
        return true
    }
}
