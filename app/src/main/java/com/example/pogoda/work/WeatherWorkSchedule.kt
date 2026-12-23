package com.example.pogoda.work

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object WeatherWorkScheduler {
    const val PERIODIC_WORK_NAME = "weather_periodic_refresh"
    const val ONE_TIME_WORK_NAME = "weather_one_time_refresh"
    private const val REPEAT_INTERVAL_MINUTES = 15L
    private const val TAG = "WeatherWorker"

    private fun networkConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun schedulePeriodicWeatherCheck(context: Context) {
        val appContext = context.applicationContext
        val request = PeriodicWorkRequestBuilder<WeatherWorker>(
            REPEAT_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        )
            .setConstraints(networkConstraints())
            .build()

        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
        Log.d(TAG, "Zaplanowano unikalną pracę cykliczną co $REPEAT_INTERVAL_MINUTES min")
    }

    fun cancelPeriodicWeatherCheck(context: Context) {
        val appContext = context.applicationContext
        WorkManager.getInstance(appContext).cancelUniqueWork(PERIODIC_WORK_NAME)
        Log.d(TAG, "Odwołano pracę cykliczną '$PERIODIC_WORK_NAME'")
    }

    fun runOneTimeWeatherCheck(context: Context) {
        val appContext = context.applicationContext
        val request = OneTimeWorkRequestBuilder<WeatherWorker>()
            .setConstraints(networkConstraints())
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
        Log.d(TAG, "Uruchomiono jednorazowe zadanie w tle")
    }
}
