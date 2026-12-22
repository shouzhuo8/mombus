package com.mom.bus.data

import com.mom.bus.core.BusJson
import com.mom.bus.core.Direction
import com.mom.bus.core.LineConfig
import com.mom.bus.core.Snapshot
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

interface BusSource {
    /** Blocking. */
    @Throws(Exception::class)
    fun fetch(line: LineConfig, direction: Direction): Snapshot
}

/** Asks the interface seen in the captured traffic. It does not bother with the signature header: it is not checked. */
class HttpBusSource(private val apiUrl: String, private val appId: String) : BusSource {
    override fun fetch(line: LineConfig, direction: Direction): Snapshot {
        val body = JSONObject()
            .put("lineId", line.id)
            .put("gpstype", "wgs")
            .put("userId", "uid")
            .put("phone", "phoneNum")
            .put("nextStationName", "")
            .put("cityId", line.cityId)
            .put("targetOrder", "")
            .put("stationName", "")
            // The interface insists on numbers here, but which does not matter: it names the stop by its order.
            .put("lng", "113.948638")
            .put("lat", "22.527598")
            .put("direction", direction.apiDirection)
            .toString()
        val text = Http.post(
            apiUrl,
            body,
            mapOf(
                "Content-Type" to "application/json",
                "appId" to appId,
                "User-Agent" to "QRCodeBaseProject/1.0.7 (iPhone; iOS 27.3; Scale/3.00)",
            ),
        )
        return BusJson.parse(text)
    }
}

object Http {
    @Throws(IOException::class)
    fun post(url: String, body: String, headers: Map<String, String>): String = open(url, "POST", headers, body)

    @Throws(IOException::class)
    fun get(url: String): String = open(url, "GET", emptyMap(), null)

    @Throws(IOException::class)
    private fun open(url: String, method: String, headers: Map<String, String>, body: String?): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 6_000
            connection.readTimeout = 8_000
            for ((name, value) in headers) connection.setRequestProperty(name, value)
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("HTTP $status from $url")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
