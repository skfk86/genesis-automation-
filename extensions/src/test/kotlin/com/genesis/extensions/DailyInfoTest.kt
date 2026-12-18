package com.genesis.extensions

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DailyInfoTest {
    private val khartoum = Place("الخرطوم", 15.5007, 32.5599)
    private val zone = ZoneId.of("Africa/Khartoum")

    private fun between(t: LocalTime, from: String, to: String) =
        assertTrue(!t.isBefore(LocalTime.parse(from)) && !t.isAfter(LocalTime.parse(to)), "$t not in $from..$to")

    @Test fun prayerTimesForKhartoumAreSensible() {
        val p = DailyInfo().prayerTimes(khartoum, LocalDate.of(2026, 12, 18), zone).associate { it.key to it.at.toLocalTime() }
        between(p["fajr"]!!, "04:35", "05:15")
        between(p["dhuhr"]!!, "11:45", "12:15")
        between(p["maghrib"]!!, "17:10", "17:40")
        between(p["isha"]!!, "18:20", "19:05")
    }

    @Test fun nextPrayerRollsIntoTomorrowAfterIsha() {
        val late = ZonedDateTime.of(2026, 12, 18, 23, 0, 0, 0, zone)
        val n = DailyInfo().nextPrayer(khartoum, late)
        assertEquals("fajr", n.key)
        assertEquals(LocalDate.of(2026, 12, 19), n.at.toLocalDate())
    }

    @Test fun weatherIsSummarisedWithSource() {
        val raw = """{"properties":{"timeseries":[
          {"time":"2026-12-18T10:00:00Z","data":{"instant":{"details":{"air_temperature":31.4,"relative_humidity":18.0,"wind_speed":4.0}},
            "next_1_hours":{"summary":{"symbol_code":"clearsky_day"}},"next_6_hours":{"summary":{"symbol_code":"fair_day"},"details":{"precipitation_amount":0.0}}}},
          {"time":"2026-12-18T16:00:00Z","data":{"instant":{"details":{"air_temperature":26.0}}}},
          {"time":"2026-12-19T03:00:00Z","data":{"instant":{"details":{"air_temperature":17.2}}}},
          {"time":"2026-12-20T03:00:00Z","data":{"instant":{"details":{"air_temperature":5.0}}}}]}}"""
        val t = DailyInfo.weatherText(khartoum, Json.parseToJsonElement(raw).jsonObject, zone)
        assertTrue("Temperature now: 31°C" in t, t)
        assertTrue("min 17°C, max 31°C" in t, t)
        assertTrue("clearsky day" in t && "14 km/h" in t && "MET Norway" in t, t)
    }

    @Test fun ratesNameTheOfficialSdgCaveat() {
        val raw = """{"result":"success","time_last_update_utc":"Thu, 18 Dec 2026 00:02:31 +0000","rates":{"USD":1,"SDG":601.5,"SAR":3.75}}"""
        val t = DailyInfo.ratesText("USD", listOf("SDG", "SAR", "XYZ"), Json.parseToJsonElement(raw).jsonObject)
        assertTrue("SDG: 601.5" in t && "SAR: 3.75" in t && "XYZ: not available" in t, t)
        assertTrue("parallel" in t && "ExchangeRate-API" in t, t)
    }

    @Test fun weatherSendsTheRequiredUserAgent() {
        var ua: String? = null
        val info = DailyInfo { _, url, headers, _ ->
            ua = headers["User-Agent"]
            assertTrue(url.startsWith(DailyInfo.MET_URL + "?lat=15.5007&lon=32.5599"), url)
            HttpResponse(503, emptyMap(), "".reader().buffered())
        }
        assertFailsWith<DailyInfo.Problem> { runBlocking { info.weather(khartoum, zone) } }
        assertEquals(DailyInfo.USER_AGENT, ua)
    }
}
