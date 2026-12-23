package com.example.pogoda.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.pogoda.R
import com.example.pogoda.network.NetworkMonitor
import com.example.pogoda.network.WeatherApiClient
import com.example.pogoda.network.WeatherInfo
import com.example.pogoda.network.toWeatherInfo
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

data class WeatherScreenState(
    val cityQuery: String,
    val weatherData: WeatherInfo? = null,
    val isInitialLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    @StringRes val errorMessageResId: Int? = null,
    val isOnline: Boolean = true,
    val lastUpdatedText: String? = null,
    val lastUpdatedMillis: Long? = null,
    val dataAgeMinutes: Long = 0L
)

class WeatherViewModel(
    application: Application,
    private val city: String,
    private val latitude: Double? = null,
    private val longitude: Double? = null
) : AndroidViewModel(application) {


    private val networkMonitor = NetworkMonitor(application)

    private val _uiState = MutableStateFlow(
        WeatherScreenState(
            cityQuery = city,
            isOnline = networkMonitor.isCurrentlyOnline()
        )
    )
    val uiState: StateFlow<WeatherScreenState> = _uiState.asStateFlow()

    private val isForeground = MutableStateFlow(true)
    private var remainingAutoRefreshMillis = AUTO_REFRESH_INTERVAL_MS

    init {
        observeNetworkChanges()
        startAutoRefreshTimer()

        if (city.isNotBlank() || (latitude != null && longitude != null)) {
            loadWeather(isManualRefresh = false)
        }
    }

    fun setForeground(foreground: Boolean) {
        isForeground.value = foreground
    }

    fun refresh() {
        if (!_uiState.value.isOnline || _uiState.value.isRefreshing) return
        remainingAutoRefreshMillis = AUTO_REFRESH_INTERVAL_MS
        loadWeather(isManualRefresh = true)
    }

    private fun observeNetworkChanges() {
        viewModelScope.launch {
            networkMonitor.isOnlineFlow.collect { online ->
                _uiState.update { current ->
                    val updatedAge = current.lastUpdatedMillis?.let {
                        ((System.currentTimeMillis() - it) / 60_000L).coerceAtLeast(0L)
                    } ?: 0L
                    current.copy(
                        isOnline = online,
                        dataAgeMinutes = updatedAge
                    )
                }
            }
        }
    }

    private fun startAutoRefreshTimer() {
        viewModelScope.launch {
            while (isActive) {
                delay(1_000L)

                val state = _uiState.value
                state.lastUpdatedMillis?.let { savedMillis ->
                    val ageMinutes = ((System.currentTimeMillis() - savedMillis) / 60_000L).coerceAtLeast(0L)
                    if (ageMinutes != state.dataAgeMinutes) {
                        _uiState.update { it.copy(dataAgeMinutes = ageMinutes) }
                    }
                }

                if (isForeground.value && state.isOnline && !state.isRefreshing && !state.isInitialLoading) {
                    remainingAutoRefreshMillis -= 1_000L
                    if (remainingAutoRefreshMillis <= 0L) {
                        remainingAutoRefreshMillis = AUTO_REFRESH_INTERVAL_MS
                        val target = if (latitude != null && longitude != null) "($latitude, $longitude)" else city
                        Log.d("WeatherAutoRefresh", "Automatyczne odświeżenie po 5 minutach dla: $target")

                        loadWeather(isManualRefresh = false)
                    }
                }
            }
        }
    }

    private fun loadWeather(isManualRefresh: Boolean) {
        viewModelScope.launch {
            _uiState.update { current ->
                current.copy(
                    isInitialLoading = current.weatherData == null,
                    isRefreshing = isManualRefresh && current.weatherData != null,
                    errorMessageResId = null
                )
            }

            try {
                val timestamp = SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pl-PL")).format(Date())
                val lat = latitude
                val lon = longitude
                val isByCoordinates = lat != null && lon != null

                val response = if (lat != null && lon != null) {
                    Log.d("WeatherHTTP", "[$timestamp] Wysyłanie zapytania Retrofit dla współrzędnych: lat=$lat, lon=$lon")
                    WeatherApiClient.api.getCurrentWeatherByCoordinates(
                        latitude = lat,
                        longitude = lon
                    )
                } else {
                    Log.d("WeatherHTTP", "[$timestamp] Wysyłanie zapytania Retrofit dla miasta: $city")
                    WeatherApiClient.api.getCurrentWeather(cityQuery = "$city,pl")
                }
                val info = response.toWeatherInfo()

                val nowMillis = System.currentTimeMillis()
                val formattedTime = SimpleDateFormat("HH:mm", Locale.forLanguageTag("pl-PL")).format(Date(nowMillis))

                if (!isByCoordinates) {
                    saveLastValidCity(info.cityName)
                }

                remainingAutoRefreshMillis = AUTO_REFRESH_INTERVAL_MS

                _uiState.update { current ->
                    current.copy(
                        weatherData = info,
                        isInitialLoading = false,
                        isRefreshing = false,
                        errorMessageResId = null,
                        lastUpdatedText = formattedTime,
                        lastUpdatedMillis = nowMillis,
                        dataAgeMinutes = 0L
                    )
                }
            } catch (e: HttpException) {
                val errorRes = when (e.code()) {
                    404 -> {
                        Log.w("WeatherHTTP", "Nie znaleziono miasta (404): $city")
                        R.string.error_city_not_found
                    }
                    401 -> {
                        Log.e("WeatherHTTP", "Odrzucony klucz API (401)")
                        R.string.error_invalid_api_key
                    }
                    else -> {
                        Log.e("WeatherHTTP", "Błąd HTTP ${e.code()}")
                        R.string.error_unexpected_response
                    }
                }
                _uiState.update { current ->
                    current.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        errorMessageResId = errorRes
                    )
                }
            } catch (e: IOException) {
                Log.e("WeatherHTTP", "Brak sieci lub przekroczony czas: ${e.message}", e)
                _uiState.update { current ->
                    current.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        errorMessageResId = R.string.error_no_network
                    )
                }
            } catch (e: SerializationException) {
                Log.e("WeatherHTTP", "Błąd rozbioru JSON: ${e.message}", e)
                _uiState.update { current ->
                    current.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        errorMessageResId = R.string.error_unexpected_response
                    )
                }
            } catch (e: Exception) {
                Log.e("WeatherHTTP", "Nieoczekiwany błąd: ${e.message}", e)
                _uiState.update { current ->
                    current.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        errorMessageResId = R.string.error_unexpected_response
                    )
                }
            }
        }
    }

    private fun saveLastValidCity(validCity: String) {
        val prefs = getApplication<Application>()
            .getSharedPreferences("weather_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("LAST_CITY", validCity)
            .apply()
    }

    companion object {
        private const val AUTO_REFRESH_INTERVAL_MS = 5 * 60 * 1000L

        fun provideFactory(
            application: Application,
            city: String,
            latitude: Double? = null,
            longitude: Double? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return WeatherViewModel(application, city, latitude, longitude) as T
            }
        }

    }
}
