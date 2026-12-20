package com.nextupkaraoke.tv

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Zero-dependency client for the NextUp Karaoke 6-digit TV pairing API.
 * Uses standard HTTPS calls so nextup-tv needs no Firebase SDK or google-services.json.
 */
object TvCloudPairing {
    private const val API_BASE = "https://nextupkaraoke.com/api/tv-pair"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000

    data class PairingCode(
        val code: String,
        val pollSecret: String,
        val expiresAtMs: Long
    )

    sealed class PollResult {
        data object Pending : PollResult()
        data class Ready(val url: String) : PollResult()
        data object Expired : PollResult()
        data object Error : PollResult()
    }

    fun requestCode(): PairingCode? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(API_BASE).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }

            if (conn.responseCode !in 200..299) return null
            val body = readBody(conn)
            val json = JSONObject(body)
            val code = json.optString("code", "").trim()
            val secret = json.optString("pollSecret", "").trim()
            val expiresAt = json.optLong("expiresAt", 0L)

            if (code.length != 6 || secret.isBlank()) return null
            PairingCode(code = code, pollSecret = secret, expiresAtMs = expiresAt)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun pollCode(code: String, pollSecret: String): PollResult {
        var conn: HttpURLConnection? = null
        return try {
            val encodedCode = URLEncoder.encode(code, "UTF-8")
            val encodedSecret = URLEncoder.encode(pollSecret, "UTF-8")
            val url = URL("$API_BASE?code=$encodedCode&secret=$encodedSecret")

            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", "application/json")
            }

            when (conn.responseCode) {
                404, 410 -> PollResult.Expired
                in 200..299 -> {
                    val json = JSONObject(readBody(conn))
                    when (json.optString("status")) {
                        "ready" -> {
                            val tvUrl = TvPrefs.normalizeAndValidateUrl(json.optString("url", ""))
                            if (tvUrl != null) PollResult.Ready(tvUrl) else PollResult.Error
                        }
                        "expired" -> PollResult.Expired
                        else -> PollResult.Pending
                    }
                }
                else -> PollResult.Error
            }
        } catch (_: Exception) {
            PollResult.Error
        } finally {
            conn?.disconnect()
        }
    }

    fun formatCode(code: String): String {
        return if (code.length == 6) "${code.substring(0, 3)}  ${code.substring(3)}" else code
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = conn.inputStream
        return BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
    }
}
