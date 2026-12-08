package com.example.pogoda

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.pogoda.ui.theme.PogodaTheme
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import android.content.Context

data class WeatherInfo(
    val cityName: String,
    val description: String,
    val temp: Double,
    val feelsLike: Double,
    val humidity: Int,
    val pressure: Int,
    val windSpeed: Double
)

sealed interface WeatherUiState {
    data object Loading : WeatherUiState
    data class Success(val data: WeatherInfo) : WeatherUiState
    data class Error(@StringRes val messageResId: Int) : WeatherUiState
}
class WeatherActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val cityName = intent.getStringExtra("CITY_NAME") ?: ""

        setContent {
            PogodaTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    WeatherScreen(
                        city = cityName,
                        onErrorResult = { errorText ->
                            if (!isFinishing) {
                                val resultIntent = Intent().apply {
                                    putExtra("ERROR_MESSAGE", errorText)
                                }
                                setResult(Activity.RESULT_CANCELED, resultIntent)
                                finish()
                            }
                        },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}


suspend fun fetchWeatherData(city: String): WeatherUiState = withContext(Dispatchers.IO) {
    var connection: HttpURLConnection? = null
    try {
        val encodedCity = URLEncoder.encode(city, "UTF-8")
        val urlString = "https://api.openweathermap.org/data/2.5/weather" +
                "?q=$encodedCity,pl&appid=${BuildConfig.OPENWEATHER_API_KEY}&units=metric&lang=pl"

        connection = URI.create(urlString).toURL().openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 5000
        connection.readTimeout = 5000

        val responseCode = connection.responseCode
        Log.d("WeatherHTTP", "Kod odpowiedzi HTTP: $responseCode")

        when (responseCode) {
            HttpURLConnection.HTTP_OK -> {
                val rawResponse = connection.inputStream.bufferedReader().use { it.readText() }
                Log.d("WeatherHTTP", "Surowa odpowiedź JSON: $rawResponse")

                val root = JSONObject(rawResponse)
                val name = root.getString("name")

                val weatherArray = root.getJSONArray("weather")
                val rawDescription = weatherArray.getJSONObject(0).getString("description")
                val formattedDescription = rawDescription.replaceFirstChar { it.uppercase() }

                val mainObj = root.getJSONObject("main")
                val temp = mainObj.getDouble("temp")
                val feelsLike = mainObj.getDouble("feels_like")
                val pressure = mainObj.getInt("pressure")
                val humidity = mainObj.getInt("humidity")

                val windObj = root.getJSONObject("wind")
                val windSpeed = windObj.getDouble("speed")

                WeatherUiState.Success(
                    WeatherInfo(
                        cityName = name,
                        description = formattedDescription,
                        temp = temp,
                        feelsLike = feelsLike,
                        humidity = humidity,
                        pressure = pressure,
                        windSpeed = windSpeed
                    )
                )
            }
            HttpURLConnection.HTTP_NOT_FOUND -> {
                Log.w("WeatherHTTP", "Nie znaleziono miasta (404): $city")
                WeatherUiState.Error(R.string.error_city_not_found)
            }
            HttpURLConnection.HTTP_UNAUTHORIZED -> {
                Log.e("WeatherHTTP", "Odrzucony klucz API (401). Sprawdź OPENWEATHER_API_KEY w local.properties.")
                WeatherUiState.Error(R.string.error_invalid_api_key)
            }
            else -> {
                Log.e("WeatherHTTP", "Nieoczekiwany kod odpowiedzi HTTP: $responseCode")
                WeatherUiState.Error(R.string.error_unexpected_response)
            }
        }
    } catch (e: IOException) {
        Log.e("WeatherHTTP", "Brak sieci lub przekroczony czas połączenia: ${e.message}", e)
        WeatherUiState.Error(R.string.error_no_network)
    } catch (e: JSONException) {
        Log.e("WeatherHTTP", "Nieoczekiwany kształt odpowiedzi JSON: ${e.message}", e)
        WeatherUiState.Error(R.string.error_unexpected_response)
    } catch (e: Exception) {
        Log.e("WeatherHTTP", "Nieoczekiwany błąd: ${e.message}", e)
        WeatherUiState.Error(R.string.error_unexpected_response)
    } finally {
        connection?.disconnect()
    }
}

@Composable
fun WeatherScreen(
    city: String,
    onErrorResult: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var uiState by remember { mutableStateOf<WeatherUiState>(WeatherUiState.Loading) }

    LaunchedEffect(city) {
        if (city.isNotBlank()) {
            uiState = WeatherUiState.Loading
            uiState = fetchWeatherData(city)
        }
    }

    LaunchedEffect(uiState) {
        when (val currentState = uiState) {
            is WeatherUiState.Success -> {
                val prefs = context.getSharedPreferences("weather_prefs", Context.MODE_PRIVATE)
                prefs.edit()
                    .putString("LAST_CITY", currentState.data.cityName)
                    .apply()
            }
            is WeatherUiState.Error -> {
                onErrorResult(context.getString(currentState.messageResId))
            }
            is WeatherUiState.Loading -> Unit
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val headerCity = (uiState as? WeatherUiState.Success)?.data?.cityName ?: city
        Text(
            text = headerCity,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )

        when (val currentState = uiState) {
            is WeatherUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.loading_weather),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f)
                        )
                    }
                }
            }

            is WeatherUiState.Success -> {
                val current = currentState.data
                Text(
                    text = current.description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f)
                )

                Text(
                    text = "${current.temp.roundToInt()}°C",
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                WeatherDetailRow(
                    label = "Odczuwalna",
                    value = "${current.feelsLike.roundToInt()}°C"
                )
                WeatherDetailRow(
                    label = "Wilgotność",
                    value = "${current.humidity}%"
                )
                WeatherDetailRow(
                    label = "Ciśnienie",
                    value = "${current.pressure} hPa"
                )
                WeatherDetailRow(
                    label = "Wiatr",
                    value = String.format(Locale.forLanguageTag("pl-PL"), "%.1f m/s", current.windSpeed)
                )
            }

            is WeatherUiState.Error -> {

            }
        }
    }
}

@Composable
fun WeatherDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}