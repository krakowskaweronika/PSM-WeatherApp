package com.example.pogoda

import com.example.pogoda.network.WeatherJsonParser
import com.example.pogoda.network.WeatherResponse
import com.example.pogoda.network.toWeatherInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class WeatherParsingTest {

    @Test
    fun parsesSavedWeatherResponseCorrectly() {
        val stream = javaClass.getResourceAsStream("/weather_tarnow.json")
        assertNotNull("Plik zasobów testowych weather_tarnow.json musi istnieć", stream)

        val jsonText = stream!!.bufferedReader().use { it.readText() }
        val response = WeatherJsonParser.decodeFromString<WeatherResponse>(jsonText)
        val info = response.toWeatherInfo()

        assertEquals("Tarnów", info.cityName)
        assertEquals("Zachmurzenie małe", info.description)
        assertEquals("02d", info.iconCode)
        assertEquals(17.2, info.temp, 0.001)
        assertEquals(16.8, info.feelsLike, 0.001)
        assertEquals(1013, info.pressure)
        assertEquals(62, info.humidity)
        assertEquals(3.6, info.windSpeed, 0.001)
    }

    @Test
    fun ignoresUnknownFieldsInResponse() {
        val jsonWithExtraFields = """
            {
              "weather": [ { "description": "bezchmurnie", "icon": "01n", "unknown_nested": 999 } ],
              "main": { "temp": 11.5, "feels_like": 10.2, "pressure": 1020, "humidity": 55, "sea_level": 1020 },
              "wind": { "speed": 2.1, "gust": 4.5 },
              "name": "Kraków",
              "completely_new_api_field": { "active": true, "version": 2 }
            }
        """.trimIndent()

        val response = WeatherJsonParser.decodeFromString<WeatherResponse>(jsonWithExtraFields)
        val info = response.toWeatherInfo()

        assertEquals("Kraków", info.cityName)
        assertEquals("Bezchmurnie", info.description)
        assertEquals("01n", info.iconCode)
        assertEquals(11.5, info.temp, 0.001)
        assertEquals(10.2, info.feelsLike, 0.001)
        assertEquals(1020, info.pressure)
        assertEquals(55, info.humidity)
        assertEquals(2.1, info.windSpeed, 0.001)
    }
}
