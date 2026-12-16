package com.example.pogoda.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val WeatherJsonParser = Json {
    ignoreUnknownKeys = true
}

@Serializable
data class WeatherResponse(
    val name: String,
    val weather: List<WeatherConditionDto>,
    val main: MainWeatherDto,
    val wind: WindDto
)

@Serializable
data class WeatherConditionDto(
    val description: String,
    val icon: String
)

@Serializable
data class MainWeatherDto(
    val temp: Double,
    @SerialName("feels_like")
    val feelsLike: Double,
    val pressure: Int,
    val humidity: Int
)

@Serializable
data class WindDto(
    val speed: Double
)

data class WeatherInfo(
    val cityName: String,
    val description: String,
    val iconCode: String,
    val temp: Double,
    val feelsLike: Double,
    val humidity: Int,
    val pressure: Int,
    val windSpeed: Double
) {
    val iconUrl: String
        get() = "https://openweathermap.org/img/wn/${iconCode}@2x.png"
}

fun WeatherResponse.toWeatherInfo(): WeatherInfo {
    val condition = weather.firstOrNull()
    val formattedDescription = (condition?.description ?: "")
        .replaceFirstChar { it.uppercase() }

    return WeatherInfo(
        cityName = name,
        description = formattedDescription,
        iconCode = condition?.icon ?: "01d",
        temp = main.temp,
        feelsLike = main.feelsLike,
        humidity = main.humidity,
        pressure = main.pressure,
        windSpeed = wind.speed
    )
}
