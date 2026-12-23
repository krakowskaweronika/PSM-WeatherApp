package com.example.pogoda

import android.app.Application
import com.example.pogoda.notifications.WeatherNotificationHelper

class PogodaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WeatherNotificationHelper.createNotificationChannel(this)
    }
}
