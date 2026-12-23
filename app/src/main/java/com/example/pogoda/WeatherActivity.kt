package com.example.pogoda

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.pogoda.ui.theme.PogodaTheme
import com.example.pogoda.viewmodel.WeatherViewModel
import java.util.Locale
import kotlin.math.roundToInt

class WeatherActivity : ComponentActivity() {

    private lateinit var weatherViewModel: WeatherViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val hasCoordinates = intent.hasExtra("LATITUDE") && intent.hasExtra("LONGITUDE")
        val latitude = if (hasCoordinates) intent.getDoubleExtra("LATITUDE", 0.0) else null
        val longitude = if (hasCoordinates) intent.getDoubleExtra("LONGITUDE", 0.0) else null
        val cityName = intent.getStringExtra("CITY_NAME")
            ?: if (hasCoordinates) getString(R.string.current_location_label) else ""

        weatherViewModel = ViewModelProvider(
            this,
            WeatherViewModel.provideFactory(application, cityName, latitude, longitude)
        )[WeatherViewModel::class.java]



        setContent {
            PogodaTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    WeatherScreen(
                        viewModel = weatherViewModel,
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

    override fun onStart() {
        super.onStart()
        if (::weatherViewModel.isInitialized) {
            weatherViewModel.setForeground(true)
        }
    }

    override fun onStop() {
        super.onStop()
        if (::weatherViewModel.isInitialized && !isChangingConfigurations) {
            weatherViewModel.setForeground(false)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(
    viewModel: WeatherViewModel,
    onErrorResult: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pullToRefreshState = rememberPullToRefreshState()

    LaunchedEffect(state.errorMessageResId, state.weatherData) {
        val errorRes = state.errorMessageResId
        if (state.weatherData == null && errorRes != null) {
            onErrorResult(errorRes)
        }
    }


    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!state.isOnline) {
            OfflineBanner(text = stringResource(R.string.offline_banner_weather))
        }

        if (state.isInitialLoading && state.weatherData == null) {
            Text(
                text = state.cityQuery,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )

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
        } else {
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = {
                    if (state.isOnline) {
                        viewModel.refresh()
                    }
                },
                state = pullToRefreshState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val current = state.weatherData
                    if (current != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .background(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(14.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = current.iconUrl,
                                    contentDescription = current.description,
                                    placeholder = painterResource(R.drawable.ic_weather_placeholder),
                                    error = painterResource(R.drawable.ic_weather_error),
                                    modifier = Modifier.size(56.dp)
                                )
                            }

                            Column {
                                Text(
                                    text = current.cityName,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = current.description,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f)
                                )
                            }
                        }

                        // Komunikat błędu odświeżania dodany bez kasowania istniejących danych
                        if (state.errorMessageResId != null) {
                            OfflineBanner(text = stringResource(state.errorMessageResId!!))
                        }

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

                        Spacer(modifier = Modifier.height(4.dp))

                        if (!state.isOnline) {
                            Text(
                                text = stringResource(R.string.data_age_minutes_format, state.dataAgeMinutes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (state.lastUpdatedText != null) {
                            Text(
                                text = stringResource(R.string.updated_at_format, state.lastUpdatedText!!),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.65f)
                            )
                        }
                    }
                }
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
