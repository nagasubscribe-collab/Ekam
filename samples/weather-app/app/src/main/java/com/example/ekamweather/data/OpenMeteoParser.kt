package com.example.ekamweather.data

import com.example.ekamweather.domain.DailyForecast
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherReport

/**
 * Minimal, zero-reflection, R8-safe JSON parser for Open-Meteo geocoding and forecast payloads.
 * Works identically on Android and plain JVM unit tests without extra JSON libraries.
 */
internal object OpenMeteoParser {

  fun parseGeocodingResults(json: String): List<WeatherCity> {
    val root = JsonReader(json).parseObject()
    val results = root["results"] as? List<*> ?: return emptyList()
    return results.mapNotNull { item ->
      val obj = item as? Map<*, *> ?: return@mapNotNull null
      val name = obj["name"] as? String ?: return@mapNotNull null
      val lat = (obj["latitude"] as? Number)?.toDouble() ?: return@mapNotNull null
      val lon = (obj["longitude"] as? Number)?.toDouble() ?: return@mapNotNull null
      val admin1 = (obj["admin1"] as? String).orEmpty()
      val country = (obj["country"] as? String).orEmpty()
      val region = listOf(admin1, country).filter { it.isNotBlank() }.joinToString(", ")
      WeatherCity(name = name, region = region, latitude = lat, longitude = lon)
    }
  }

  fun parseForecast(city: WeatherCity, json: String): WeatherReport {
    val root = JsonReader(json).parseObject()
    val current = root["current"] as? Map<*, *>
      ?: throw IllegalArgumentException("Open-Meteo response missing 'current' object")
    val daily = root["daily"] as? Map<*, *>

    val dates = (daily?.get("time") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
    val codes = (daily?.get("weather_code") as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }.orEmpty()
    val maxTemps = (daily?.get("temperature_2m_max") as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }.orEmpty()
    val minTemps = (daily?.get("temperature_2m_min") as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() }.orEmpty()
    val count = minOf(dates.size, codes.size, maxTemps.size, minTemps.size)
    val forecast = (0 until count).map { i ->
      DailyForecast(
        dateIso = dates[i],
        weatherCode = codes[i],
        maxTempC = maxTemps[i],
        minTempC = minTemps[i],
      )
    }

    return WeatherReport(
      city = city,
      observedAtIso = (current["time"] as? String).orEmpty(),
      temperatureC = (current["temperature_2m"] as? Number)?.toDouble()
        ?: throw IllegalArgumentException("Missing current.temperature_2m"),
      feelsLikeC = (current["apparent_temperature"] as? Number)?.toDouble()
        ?: (current["temperature_2m"] as Number).toDouble(),
      humidityPercent = (current["relative_humidity_2m"] as? Number)?.toInt() ?: 0,
      windSpeedKmh = (current["wind_speed_10m"] as? Number)?.toDouble() ?: 0.0,
      weatherCode = (current["weather_code"] as? Number)?.toInt() ?: 0,
      dailyForecast = forecast,
    )
  }

  private class JsonReader(private val input: String) {
    private var index = 0

    fun parseObject(): Map<String, Any?> {
      skipWhitespace()
      expect('{')
      val map = LinkedHashMap<String, Any?>()
      skipWhitespace()
      if (peek() == '}') {
        index++
        return map
      }
      while (true) {
        skipWhitespace()
        val key = parseString()
        skipWhitespace()
        expect(':')
        map[key] = parseValue()
        skipWhitespace()
        when (peek()) {
          ',' -> index++
          '}' -> {
            index++
            return map
          }
          else -> throw IllegalArgumentException("Expected ',' or '}' at index $index")
        }
      }
    }

    private fun parseArray(): List<Any?> {
      expect('[')
      val list = ArrayList<Any?>()
      skipWhitespace()
      if (peek() == ']') {
        index++
        return list
      }
      while (true) {
        list.add(parseValue())
        skipWhitespace()
        when (peek()) {
          ',' -> index++
          ']' -> {
            index++
            return list
          }
          else -> throw IllegalArgumentException("Expected ',' or ']' at index $index")
        }
      }
    }

    private fun parseValue(): Any? {
      skipWhitespace()
      return when (val ch = peek()) {
        '{' -> parseObject()
        '[' -> parseArray()
        '"' -> parseString()
        't' -> parseLiteral("true", true)
        'f' -> parseLiteral("false", false)
        'n' -> parseLiteral("null", null)
        '-', in '0'..'9' -> parseNumber()
        else -> throw IllegalArgumentException("Unexpected character '$ch' at index $index")
      }
    }

    private fun parseString(): String {
      expect('"')
      val sb = StringBuilder()
      while (index < input.length) {
        val ch = input[index++]
        when (ch) {
          '"' -> return sb.toString()
          '\\' -> {
            if (index >= input.length) throw IllegalArgumentException("Unterminated escape")
            when (val esc = input[index++]) {
              '"', '\\', '/' -> sb.append(esc)
              'b' -> sb.append('\b')
              'f' -> sb.append('\u000C')
              'n' -> sb.append('\n')
              'r' -> sb.append('\r')
              't' -> sb.append('\t')
              'u' -> {
                val hex = input.substring(index, index + 4)
                sb.append(hex.toInt(16).toChar())
                index += 4
              }
              else -> sb.append(esc)
            }
          }
          else -> sb.append(ch)
        }
      }
      throw IllegalArgumentException("Unterminated JSON string")
    }

    private fun parseNumber(): Number {
      val start = index
      if (peek() == '-') index++
      while (index < input.length && input[index] in '0'..'9') index++
      var isFloat = false
      if (index < input.length && input[index] == '.') {
        isFloat = true
        index++
        while (index < input.length && input[index] in '0'..'9') index++
      }
      if (index < input.length && (input[index] == 'e' || input[index] == 'E')) {
        isFloat = true
        index++
        if (index < input.length && (input[index] == '+' || input[index] == '-')) index++
        while (index < input.length && input[index] in '0'..'9') index++
      }
      val token = input.substring(start, index)
      return if (isFloat) token.toDouble() else token.toLong()
    }

    private fun <T> parseLiteral(literal: String, value: T): T {
      if (!input.startsWith(literal, index)) {
        throw IllegalArgumentException("Expected '$literal' at index $index")
      }
      index += literal.length
      return value
    }

    private fun skipWhitespace() {
      while (index < input.length && input[index] in " \t\r\n") index++
    }

    private fun peek(): Char =
      if (index < input.length) input[index] else throw IllegalArgumentException("Unexpected end of JSON")

    private fun expect(expected: Char) {
      val actual = peek()
      if (actual != expected) {
        throw IllegalArgumentException("Expected '$expected' but found '$actual' at index $index")
      }
      index++
    }
  }
}
