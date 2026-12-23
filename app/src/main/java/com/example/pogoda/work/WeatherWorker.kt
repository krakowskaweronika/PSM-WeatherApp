package com.example.pogoda.work

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.pogoda.R
import com.example.pogoda.location.LocationHelper
import com.example.pogoda.location.LocationResult
import com.example.pogoda.network.WeatherApiClient
import com.example.pogoda.notifications.WeatherNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt

class WeatherWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        Log.d(TAG, "Start zadania w tle (próba #${runAttemptCount + 1})")

        // Próbujemy pobrać bieżące położenie; w tle bez zgody na lokalizację w tle
        // system może je zablokować, więc wtedy wracamy do ostatniego zapisanego miasta.
        val locationResult = try {
            LocationHelper(applicationContext).getCurrentLocation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się odczytać położenia w tle: ${e.message}")
            LocationResult.Unavailable
        }

        val lastCity = prefs.getString(KEY_LAST_CITY, "")?.trim().orEmpty()

        val response = try {
            when (locationResult) {
                is LocationResult.Success -> {
                    Log.d(
                        TAG,
                        "Pobieranie pogody dla współrzędnych: " +
                                "lat=${locationResult.latitude}, lon=${locationResult.longitude}"
                    )
                    WeatherApiClient.api.getCurrentWeatherByCoordinates(
                        latitude = locationResult.latitude,
                        longitude = locationResult.longitude
                    )
                }
                else -> {
                    if (lastCity.isEmpty()) {
                        Log.w(TAG, "Brak lokalizacji i brak zapisanego miasta — przerywam zadanie")
                        return Result.failure()
                    }
                    Log.d(TAG, "Pobieranie pogody dla zapisanego miasta: $lastCity")
                    WeatherApiClient.api.getCurrentWeather(cityQuery = "$lastCity,pl")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Błąd sieci (${e.message}) — zlecam WorkManagerowi ponowienie")
            return Result.retry()
        } catch (e: HttpException) {
            return if (e.code() >= 500 || e.code() == 429) {
                Log.w(TAG, "Tymczasowy błąd HTTP ${e.code()} — zlecam ponowienie")
                Result.retry()
            } else {
                Log.e(TAG, "Trwały błąd HTTP ${e.code()} — kończę niepowodzeniem")
                Result.failure()
            }
        } catch (e: SerializationException) {
            Log.e(TAG, "Błąd parsowania JSON: ${e.message}")
            return Result.failure()
        } catch (e: Exception) {
            Log.e(TAG, "Nieoczekiwany błąd: ${e.message}", e)
            return Result.failure()
        }

        val currentCity = response.name.trim()
        val currentTemp = response.main.temp
        val currentDesc = response.weather.firstOrNull()?.description?.trim().orEmpty()
        Log.d(TAG, "Odczytano pogodę: miasto=$currentCity, temp=$currentTemp°C, opis='$currentDesc'")

        if (!prefs.contains(KEY_PREV_TEMP)) {
            saveBaseline(prefs, currentCity, currentTemp, currentDesc)
            Log.d(TAG, "Zapisano pierwszy odczyt jako punkt odniesienia — bez powiadomienia")
            return Result.success()
        }

        val prevCity = prefs.getString(KEY_PREV_CITY, "").orEmpty()
        val prevTemp = prefs.getFloat(KEY_PREV_TEMP, currentTemp.toFloat()).toDouble()
        val prevDesc = prefs.getString(KEY_PREV_DESC, "").orEmpty()

        val tempDiff = abs(currentTemp - prevTemp)
        val cityChanged = prevCity.isNotEmpty() && !prevCity.equals(currentCity, ignoreCase = true)
        val descChanged = prevDesc.isNotEmpty() && !prevDesc.equals(currentDesc, ignoreCase = true)
        val isSignificantChange = cityChanged || tempDiff >= TEMP_CHANGE_THRESHOLD_C || descChanged

        if (!isSignificantChange) {
            Log.d(
                TAG,
                "Brak zauważalnej zmiany (baza: $prevCity, ${prevTemp.roundToInt()}°C, '$prevDesc'; " +
                        "różnica: ${"%.1f".format(tempDiff)}°C) — nie wysyłam powiadomienia"
            )
            return Result.success()
        }

        val notificationsEnabled = prefs.getBoolean(
            WeatherNotificationHelper.PREFS_KEY_ENABLED,
            false
        )
        if (!notificationsEnabled) {
            Log.d(TAG, "Powiadomienia są wyłączone — aktualizuję bazę bez wysyłki")
            saveBaseline(prefs, currentCity, currentTemp, currentDesc)
            return Result.success()
        }

        val title = applicationContext.getString(
            R.string.notification_weather_changed_title,
            currentCity
        )
        val prevRounded = prevTemp.roundToInt()
        val currRounded = currentTemp.roundToInt()
        val text = when {
            cityChanged -> applicationContext.getString(
                R.string.notification_weather_changed_city_text,
                prevCity,
                prevRounded,
                currentCity,
                currRounded
            )
            tempDiff >= TEMP_CHANGE_THRESHOLD_C -> applicationContext.getString(
                R.string.notification_weather_changed_temp_text,
                prevRounded,
                currRounded,
                currentDesc.ifEmpty { "-" }
            )
            else -> applicationContext.getString(
                R.string.notification_weather_changed_desc_text,
                prevDesc,
                currentDesc,
                currRounded
            )
        }

        val sent = WeatherNotificationHelper.showWeatherNotification(
            context = applicationContext,
            title = title,
            text = text
        )
        if (sent) {
            saveBaseline(prefs, currentCity, currentTemp, currentDesc)
        } else {
            Log.w(TAG, "Nie wysłano powiadomienia (uprawnienie lub kanał wyłączone)")
        }

        return Result.success()
    }

    private fun saveBaseline(
        prefs: SharedPreferences,
        city: String,
        temp: Double,
        desc: String
    ) {
        prefs.edit()
            .putString(KEY_PREV_CITY, city)
            .putFloat(KEY_PREV_TEMP, temp.toFloat())
            .putString(KEY_PREV_DESC, desc)
            .apply()
    }

    companion object {
        const val TAG = "WeatherWorker"
        private const val PREFS_NAME = "weather_prefs"
        private const val KEY_LAST_CITY = "LAST_CITY"
        private const val KEY_PREV_CITY = "LAST_BG_CITY"
        private const val KEY_PREV_TEMP = "LAST_BG_TEMP"
        private const val KEY_PREV_DESC = "LAST_BG_DESC"
        private const val TEMP_CHANGE_THRESHOLD_C = 2.0
    }
}
