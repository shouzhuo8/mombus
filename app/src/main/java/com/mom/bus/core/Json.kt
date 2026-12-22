package com.mom.bus.core

import org.json.JSONException
import org.json.JSONObject

class Snapshot(val stops: List<Stop>, val buses: List<Bus>)

/** Reading of the two JSON documents the app deals with: the interface's answer and the configuration. */
object BusJson {
    fun parse(text: String): Snapshot {
        val root = JSONObject(text)
        val code = root.optInt("code", -1)
        if (code != 200) throw JSONException("interface answered code=$code ${root.optString("msg")}")
        val info = root.optJSONObject("info") ?: throw JSONException("interface answered without info")

        val stops = ArrayList<Stop>()
        val stations = info.optJSONArray("stations")
        if (stations != null) {
            for (i in 0 until stations.length()) {
                val station = stations.getJSONObject(i)
                stops.add(Stop(station.optInt("order"), station.optString("sn"), number(station, "lat"), number(station, "lng")))
            }
        }
        val buses = ArrayList<Bus>()
        val vehicles = info.optJSONArray("buses")
        if (vehicles != null) {
            for (i in 0 until vehicles.length()) {
                val vehicle = vehicles.getJSONObject(i)
                buses.add(
                    Bus(
                        vehicle.optString("busId"),
                        number(vehicle, "lat"),
                        number(vehicle, "lng"),
                        vehicle.optInt("order"),
                        vehicle.optString("state"),
                    ),
                )
            }
        }
        if (stops.isEmpty()) throw JSONException("interface lists no stops for this line")
        return Snapshot(stops.sortedBy { it.order }, buses)
    }

    /** The interface writes some numbers as strings and others as numbers. */
    private fun number(json: JSONObject, key: String): Double {
        val value = json.opt(key) ?: throw JSONException("$key is missing")
        val parsed = (value as? Number)?.toDouble() ?: value.toString().toDoubleOrNull()
        return parsed ?: throw JSONException("$key is not a number: $value")
    }
}

object ConfigJson {
    fun parse(text: String): AppConfig {
        val root = JSONObject(text)
        val eta = root.optJSONObject("eta") ?: JSONObject()
        val lineList = root.optJSONArray("lines")
        if (lineList == null || lineList.length() == 0) throw JSONException("configuration lists no lines")
        val lines = ArrayList<LineConfig>()
        for (i in 0 until lineList.length()) {
            val line = lineList.getJSONObject(i)
            val directions = ArrayList<Direction>()
            val directionList = line.optJSONArray("directions")
                ?: throw JSONException("line ${line.optString("id")} has no directions")
            for (j in 0 until directionList.length()) {
                val direction = directionList.getJSONObject(j)
                val orders = direction.getJSONArray("orders")
                directions.add(
                    Direction(
                        key = direction.optString("key", "direction$j"),
                        name = direction.optString("name", ""),
                        color = color(direction.optString("color", "#444444")),
                        emoji = direction.optString("emoji", ""),
                        iconUrl = direction.optString("iconUrl", ""),
                        apiDirection = direction.optString("apiDirection", "0"),
                        firstOrder = orders.getInt(0),
                        lastOrder = orders.getInt(1),
                        defaultStop = direction.optInt("defaultStop", 0),
                    ),
                )
            }
            val id = line.getString("id")
            lines.add(
                LineConfig(
                    id = id,
                    cityId = line.optString("cityId", ""),
                    name = line.optString("name", id),
                    isLoop = line.optBoolean("loop", false),
                    directions = directions,
                    model = model(line.optJSONObject("etaModel")),
                ),
            )
        }
        val release = root.optJSONObject("app")?.optString("url")?.takeIf { it.isNotBlank() }?.let { url ->
            Release(
                versionCode = root.getJSONObject("app").optLong("versionCode", 0),
                url = url,
                sha256 = root.getJSONObject("app").optString("sha256", ""),
            )
        }
        return AppConfig(
            version = root.optInt("version", 1),
            configUrl = root.optString("configUrl", ""),
            apiUrl = root.getString("apiUrl"),
            appId = root.optString("appId", ""),
            eta = EtaParams(
                speedKmh = eta.optDouble("speedKmh", 16.0),
                layoverMinutes = eta.optDouble("layoverMinutes", 6.0),
                offRouteMeters = eta.optDouble("offRouteMeters", 300.0),
                lookAheadMinutes = eta.optInt("lookAheadMinutes", 120),
            ),
            release = release,
            minVolumePercent = root.optDouble("minVolumePercent", 0.7),
            lines = lines,
        )
    }

    /** The fitted model of a line; it tells nothing until enough traffic has been recorded. */
    private fun model(json: JSONObject?): EtaModel {
        if (json == null) return EtaModel()
        val dayTypes = HashMap<String, List<Int>>()
        json.optJSONObject("dayTypes")?.let { types ->
            for (name in types.keys().asSequence()) {
                val days = types.optJSONArray(name)
                dayTypes[name] = if (days == null) emptyList() else List(days.length()) { days.getInt(it) }
            }
        }
        val periods = ArrayList<Period>()
        json.optJSONArray("periods")?.let { list ->
            for (i in 0 until list.length()) {
                val period = list.getJSONObject(i)
                val from = minutesSinceMidnight(period.optString("from"))
                val to = minutesSinceMidnight(period.optString("to"))
                if (from != null && to != null) periods.add(Period(period.optString("key", "period$i"), from, to))
            }
        }
        val segments = HashMap<String, DoubleArray>()
        json.optJSONObject("segments")?.let { cells ->
            for (cell in cells.keys().asSequence()) segments[cell] = array(cells.optJSONArray(cell))
        }
        val service = HashMap<String, Pair<Int, Int>>()
        json.optJSONObject("service")?.let { hours ->
            for (dayType in hours.keys().asSequence()) {
                val day = hours.optJSONObject(dayType)
                val first = minutesSinceMidnight(day?.optString("first"))
                val last = minutesSinceMidnight(day?.optString("last"))
                if (first != null && last != null) service[dayType] = first to last
            }
        }
        return EtaModel(
            dayTypes = dayTypes,
            periods = periods,
            segments = segments,
            segmentsPooled = array(json.optJSONArray("segmentsPooled")),
            layoverMinutes = numbers(json.optJSONObject("layoverMinutes")),
            headwayMinutes = numbers(json.optJSONObject("headwayMinutes")),
            corrections = numbers(json.optJSONObject("corrections")),
            service = service,
        )
    }

    /** A list that may hold nulls, as fitted models do for what was not recorded. */
    private fun array(values: org.json.JSONArray?): DoubleArray =
        DoubleArray(values?.length() ?: 0) { values?.optDouble(it, 0.0) ?: 0.0 }

    private fun numbers(json: JSONObject?): Map<String, Double> {
        val source = json ?: return emptyMap()
        return source.keys().asSequence().associate { key -> key to source.optDouble(key, 0.0) }
    }

    /** "HH:MM" to minutes since midnight. */
    private fun minutesSinceMidnight(text: String?): Int? {
        val match = Regex("^(\\d{1,2}):(\\d{2})$").find(text ?: return null) ?: return null
        return match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()
    }

    /** "#RRGGBB" or "#AARRGGBB" to a colour, without depending on the Android graphics classes. */
    private fun color(value: String): Int {
        val hex = value.removePrefix("#")
        return when (hex.length) {
            6 -> (0xFF000000L or hex.toLong(16)).toInt()
            8 -> hex.toLong(16).toInt()
            else -> throw JSONException("not a colour: $value")
        }
    }
}
