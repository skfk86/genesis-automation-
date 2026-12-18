package com.genesis.extensions

import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.Madhab
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.data.DateComponents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A place the owner named, already turned into coordinates by the phone. */
data class Place(val name: String, val lat: Double, val lng: Double)

/**
 * Everyday information as tools: prayer times (computed on the phone), weather and exchange
 * rates. Only sources whose terms allow a commercial app, with the attribution they ask for.
 */
class DailyInfo(private val http: HttpTransport = UrlConnectionTransport(20_000)) {

    class Problem(message: String) : Exception(message)

    // ---- Prayer times: adhan-java (MIT), offline. ----

    data class Prayer(val key: String, val arabic: String, val at: ZonedDateTime)

    /** The five prayers (and sunrise) for [date] at [place]; method "egyptian" fits Sudan and Egypt. */
    fun prayerTimes(place: Place, date: LocalDate, zone: ZoneId, method: String = "egyptian"): List<Prayer> {
        val params = methodOf(method).parameters.apply { madhab = Madhab.SHAFI }
        val t = PrayerTimes(Coordinates(place.lat, place.lng), DateComponents(date.year, date.monthValue, date.dayOfMonth), params)
        fun z(d: java.util.Date) = Instant.ofEpochMilli(d.time).atZone(zone)
        return listOf(
            Prayer("fajr", "الفجر", z(t.fajr)), Prayer("sunrise", "الشروق", z(t.sunrise)), Prayer("dhuhr", "الظهر", z(t.dhuhr)),
            Prayer("asr", "العصر", z(t.asr)), Prayer("maghrib", "المغرب", z(t.maghrib)), Prayer("isha", "العشاء", z(t.isha)),
        )
    }

    /** The next prayer (not sunrise) after [now], looking into tomorrow when today's are over. */
    fun nextPrayer(place: Place, now: ZonedDateTime, method: String = "egyptian"): Prayer =
        (prayerTimes(place, now.toLocalDate(), now.zone, method) + prayerTimes(place, now.toLocalDate().plusDays(1), now.zone, method))
            .first { it.key != "sunrise" && it.at.isAfter(now) }

    fun prayerText(place: Place, date: LocalDate, zone: ZoneId, method: String = "egyptian"): String =
        "Prayer times in ${place.name} for $date (calculated on the phone, ${methodName(method)} method; a local mosque may differ by a few minutes):\n" +
            prayerTimes(place, date, zone, method).joinToString("\n") { "${it.arabic}: ${it.at.toLocalTime().format(HM)}" }

    private fun methodOf(m: String): CalculationMethod = when (m.lowercase(Locale.ROOT)) {
        "umm_al_qura", "makkah" -> CalculationMethod.UMM_AL_QURA
        "mwl", "muslim_world_league" -> CalculationMethod.MUSLIM_WORLD_LEAGUE
        "karachi" -> CalculationMethod.KARACHI
        "dubai" -> CalculationMethod.DUBAI
        "kuwait" -> CalculationMethod.KUWAIT
        "qatar" -> CalculationMethod.QATAR
        "isna", "north_america" -> CalculationMethod.NORTH_AMERICA
        else -> CalculationMethod.EGYPTIAN
    }
    private fun methodName(m: String) = methodOf(m).name.lowercase(Locale.ROOT)

    // ---- Weather: MET Norway (free incl. commercial, CC BY 4.0, needs an identifying User-Agent). ----

    suspend fun weather(place: Place, zone: ZoneId): String = withContext(Dispatchers.IO) {
        val url = String.format(Locale.ROOT, "%s?lat=%.4f&lon=%.4f", MET_URL, place.lat, place.lng)
        val root = getJson(url, mapOf("User-Agent" to USER_AGENT), "MET Norway")
        weatherText(place, root, zone)
    }

    // ---- Exchange rates: ExchangeRate-API open access (no key, daily, attribution required). ----

    suspend fun exchangeRates(base: String, targets: List<String>): String = withContext(Dispatchers.IO) {
        val b = base.trim().uppercase(Locale.ROOT).ifEmpty { "USD" }
        if (!Regex("^[A-Z]{3}$").matches(b)) throw Problem("base must be a 3-letter currency code like USD")
        ratesText(b, targets.map { it.trim().uppercase(Locale.ROOT) }.filter { it.length == 3 }, getJson("$RATES_URL$b", emptyMap(), "ExchangeRate-API"))
    }

    private fun getJson(url: String, headers: Map<String, String>, label: String): JsonObject {
        val (code, text) = try {
            http.send("GET", url, headers + ("Accept" to "application/json"), null).use { it.code to it.text() }
        } catch (e: IOException) { throw Problem("could not reach $label (${e.javaClass.simpleName}); check the internet") }
        if (code !in 200..299) throw Problem("$label answered HTTP $code; try later")
        return runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: throw Problem("$label sent an unreadable answer")
    }

    companion object {
        const val MET_URL = "https://api.met.no/weatherapi/locationforecast/2.0/compact"
        const val RATES_URL = "https://open.er-api.com/v6/latest/"
        /** MET Norway refuses requests without an identifying User-Agent. */
        const val USER_AGENT = "GENESIS-Android/1.0 (personal assistant app)"
        private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

        fun weatherText(place: Place, root: JsonObject, zone: ZoneId): String {
            val series = runCatching { root["properties"]!!.jsonObject["timeseries"]!!.jsonArray }.getOrNull()
                ?: throw Problem("no forecast for this place")
            fun at(i: Int) = series[i].jsonObject
            fun details(o: JsonObject) = o["data"]!!.jsonObject["instant"]!!.jsonObject["details"]!!.jsonObject
            fun num(o: JsonObject, k: String) = o[k]?.jsonPrimitive?.doubleOrNull
            fun symbol(o: JsonObject, span: String) = o["data"]?.jsonObject?.get(span)?.jsonObject?.get("summary")?.jsonObject?.get("symbol_code")?.jsonPrimitive?.contentOrNull
            fun rain(o: JsonObject, span: String) = o["data"]?.jsonObject?.get(span)?.jsonObject?.get("details")?.jsonObject?.let { num(it, "precipitation_amount") }
            val now = at(0); val d = details(now)
            val start = Instant.parse(now["time"]!!.jsonPrimitive.content)
            val day = (0 until series.size).map { at(it) }.filter { Instant.parse(it["time"]!!.jsonPrimitive.content).isBefore(start.plusSeconds(24 * 3600)) }
            val temps = day.mapNotNull { num(details(it), "air_temperature") }
            return buildString {
                append("Weather in ${place.name} (MET Norway forecast, now = ${start.atZone(zone).toLocalTime().format(HM)} local):\n")
                num(d, "air_temperature")?.let { append("Temperature now: ${"%.0f".format(Locale.ROOT, it)}°C\n") }
                if (temps.isNotEmpty()) append("Next 24 h: min ${"%.0f".format(Locale.ROOT, temps.min())}°C, max ${"%.0f".format(Locale.ROOT, temps.max())}°C\n")
                (symbol(now, "next_1_hours") ?: symbol(now, "next_6_hours"))?.let { append("Sky: ${it.replace('_', ' ')}\n") }
                (rain(now, "next_6_hours"))?.let { append("Rain next 6 h: $it mm\n") }
                num(d, "relative_humidity")?.let { append("Humidity: ${"%.0f".format(Locale.ROOT, it)}%\n") }
                num(d, "wind_speed")?.let { append("Wind: ${"%.0f".format(Locale.ROOT, it * 3.6)} km/h\n") }
                append("Source to mention: «بيانات الطقس من MET Norway».")
            }
        }

        fun ratesText(base: String, targets: List<String>, root: JsonObject): String {
            if (root["result"]?.jsonPrimitive?.contentOrNull != "success") throw Problem("exchange rates unavailable for $base")
            val rates = root["rates"]?.jsonObject ?: throw Problem("no rates")
            val wanted = targets.ifEmpty { listOf("SDG", "EUR", "SAR", "AED", "EGP", "GBP") }.filter { it != base }
            return buildString {
                append("Official exchange rates, 1 $base = (updated ${root["time_last_update_utc"]?.jsonPrimitive?.contentOrNull ?: "today"}, once a day):\n")
                wanted.forEach { c -> append(rates[c]?.jsonPrimitive?.doubleOrNull?.let { "$c: ${"%.4f".format(Locale.ROOT, it).trimEnd('0').trimEnd('.')}" } ?: "$c: not available").append('\n') }
                if ("SDG" in wanted) append("Note: SDG is the official bank rate; the parallel (black) market rate in Sudan is usually much higher and is not in this source.\n")
                append("Source to mention: «الأسعار من ExchangeRate-API (exchangerate-api.com)».")
            }
        }

        private fun spec(name: String, description: String, props: Map<String, Pair<String, String>>, required: List<String> = emptyList()) = ToolSpec(
            name = name, description = description, needsApproval = false, source = ToolLoop.BUILT_IN,
            inputSchema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") { props.forEach { (k, v) -> putJsonObject(k) { put("type", v.first); put("description", v.second) } } }
                putJsonArray("required") { required.forEach { add(it) } }
            },
        )

        private const val CITY = "City name as the owner said it (Arabic or English). Leave empty to use the owner's saved city."
        val SPECS: List<ToolSpec> = listOf(
            spec("prayer_times", "Today's (or a given day's) prayer times for a city, calculated on the phone.",
                mapOf("city" to ("string" to CITY), "date" to ("string" to "Optional ISO date, e.g. 2026-12-20"),
                    "method" to ("string" to "Optional: egyptian (default, Sudan/Egypt), umm_al_qura, mwl, karachi, dubai, kuwait, qatar, isna"))),
            spec("weather", "Current weather and the next 24 hours for a city.", mapOf("city" to ("string" to CITY))),
            spec("exchange_rates", "Official exchange rates (updated daily), e.g. the dollar in Sudanese pounds.",
                mapOf("base" to ("string" to "3-letter code, default USD"), "targets" to ("string" to "Comma list of 3-letter codes, e.g. SDG,SAR,EGP"))),
            spec("prayer_alerts", "Turn the adhan reminder notifications (a notification at each prayer time) on or off for a city.",
                mapOf("on" to ("boolean" to "true = remind at every prayer"), "city" to ("string" to CITY)), listOf("on")),
        )
        val NAMES: Set<String> = SPECS.map { it.name }.toSet()

    }
}
