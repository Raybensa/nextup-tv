package com.nextupkaraoke.tv

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tiny embedded HTTP server that runs only while the TV setup screen is open.
 * The host scans the QR code on the TV with their phone on the same Wi-Fi,
 * pastes the long NextUp TV URL once, and sends it straight to the TV.
 */
class TvPairingServer(
    private val currentSavedUrl: () -> String?,
    private val onUrlSubmitted: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool()
    private var serverSocket: ServerSocket? = null

    val token: String = generateToken()
    var port: Int = 8765
        private set

    fun start(): String? {
        if (!running.compareAndSet(false, true)) {
            return buildPairingUrl()
        }

        val socket = try {
            ServerSocket(8765).also { port = it.localPort }
        } catch (_: Exception) {
            try {
                ServerSocket(0).also { port = it.localPort }
            } catch (_: Exception) {
                running.set(false)
                return null
            }
        }
        serverSocket = socket

        executor.execute {
            while (running.get()) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                executor.execute { handleClient(client) }
            }
        }

        return buildPairingUrl()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        executor.shutdownNow()
    }

    fun buildPairingUrl(): String? {
        val ip = getLocalIpv4Address() ?: return null
        return "http://$ip:$port/?t=$token"
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 5000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return

                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                val path = rawTarget.substringBefore("?")
                val query = rawTarget.substringAfter("?", "")
                val queryParams = parseFormEncoded(query)

                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val colonIndex = line.indexOf(':')
                    if (colonIndex > 0) {
                        val name = line.substring(0, colonIndex).trim().lowercase()
                        val value = line.substring(colonIndex + 1).trim()
                        if (name == "content-length") {
                            contentLength = value.toIntOrNull()?.coerceIn(0, 16_384) ?: 0
                        }
                    }
                }

                val out = s.getOutputStream()
                when {
                    method == "GET" && path == "/" -> {
                        val submittedToken = queryParams["t"]
                        if (submittedToken != token) {
                            sendHtml(out, 403, buildErrorPage("Invalid setup link. Please re-scan the QR code shown on your TV."))
                            return
                        }
                        sendHtml(out, 200, buildSetupPage(currentSavedUrl().orEmpty(), token))
                    }

                    method == "POST" && path == "/set-url" -> {
                        val bodyChars = CharArray(contentLength)
                        var readTotal = 0
                        while (readTotal < contentLength) {
                            val n = reader.read(bodyChars, readTotal, contentLength - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                        val body = String(bodyChars, 0, readTotal)
                        val form = parseFormEncoded(body)

                        if (form["t"] != token) {
                            sendHtml(out, 403, buildErrorPage("Session expired. Please re-scan the QR code on the TV."))
                            return
                        }

                        val normalized = TvPrefs.normalizeAndValidateUrl(form["url"].orEmpty())
                        if (normalized == null) {
                            sendHtml(out, 400, buildSetupPage(form["url"].orEmpty(), token, "Please enter a valid http:// or https:// NextUp TV URL."))
                            return
                        }

                        sendHtml(out, 200, buildSuccessPage(normalized))
                        onUrlSubmitted(normalized)
                    }

                    else -> {
                        sendHtml(out, 404, buildErrorPage("Not found."))
                    }
                }
            } catch (_: Exception) {
                // Ignore client disconnects
            }
        }
    }

    private fun parseFormEncoded(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in raw.split("&")) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = urlDecode(pair.substring(0, eq))
            val value = urlDecode(pair.substring(eq + 1))
            result[key] = value
        }
        return result
    }

    private fun urlDecode(value: String): String {
        return try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    private fun sendHtml(out: OutputStream, statusCode: Int, html: String) {
        val statusText = when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            else -> "Not Found"
        }
        val bodyBytes = html.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.UTF_8)
        out.write(headers)
        out.write(bodyBytes)
        out.flush()
    }

    private fun buildSetupPage(existingUrl: String, sessionToken: String, error: String? = null): String {
        val escapedUrl = escapeHtml(existingUrl)
        val errorBanner = if (error != null) {
            "<div class=\"error\">${escapeHtml(error)}</div>"
        } else {
            ""
        }
        return """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>NextUp TV Setup</title>
<style>
  * { box-sizing: border-box; }
  body {
    margin: 0;
    min-height: 100vh;
    background: radial-gradient(circle at top, #27103c 0%, #09090b 55%, #000000 100%);
    color: #ffffff;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 20px;
  }
  .card {
    width: 100%;
    max-width: 460px;
    background: #1C1C1E;
    border: 1px solid rgba(255,255,255,0.12);
    border-radius: 22px;
    padding: 24px;
    box-shadow: 0 24px 60px rgba(0,0,0,0.5);
  }
  .badge {
    display: inline-block;
    font-size: 12px;
    font-weight: 700;
    letter-spacing: 0.08em;
    text-transform: uppercase;
    color: #d896ff;
    background: rgba(155,48,235,0.18);
    border: 1px solid rgba(155,48,235,0.45);
    border-radius: 999px;
    padding: 5px 12px;
    margin-bottom: 12px;
  }
  h1 { margin: 0 0 8px; font-size: 24px; letter-spacing: -0.02em; }
  p { margin: 0 0 18px; color: #AEAEB2; font-size: 14px; line-height: 1.5; }
  label { display: block; font-size: 13px; font-weight: 600; color: #E5E5EA; margin-bottom: 8px; }
  textarea {
    width: 100%;
    min-height: 96px;
    border-radius: 14px;
    border: 1px solid rgba(255,255,255,0.14);
    background: #2C2C2E;
    color: #FFFFFF;
    padding: 12px 14px;
    font-size: 14px;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    resize: vertical;
  }
  textarea:focus { outline: none; border-color: #9b30eb; }
  .error {
    margin-bottom: 14px;
    padding: 11px 14px;
    border-radius: 12px;
    background: rgba(255,69,58,0.16);
    border: 1px solid rgba(255,69,58,0.45);
    color: #FFB4AF;
    font-size: 13px;
  }
  .actions { display: flex; gap: 10px; margin-top: 16px; }
  button {
    border: none;
    border-radius: 999px;
    padding: 13px 18px;
    font-size: 15px;
    font-weight: 700;
    cursor: pointer;
  }
  .primary { flex: 1; background: #9b30eb; color: #FFFFFF; }
  .secondary { background: #2C2C2E; color: #E5E5EA; }
  .hint { margin-top: 14px; font-size: 12px; color: #8E8E93; line-height: 1.45; }
</style>
</head>
<body>
  <div class="card">
    <div class="badge">NextUp TV</div>
    <h1>Send TV Screen URL</h1>
    <p>Copy the TV Queue link from your NextUp Host Dashboard (Venues page) and paste it below.</p>
    $errorBanner
    <form method="POST" action="/set-url">
      <input type="hidden" name="t" value="$sessionToken">
      <label for="url">TV Screen URL</label>
      <textarea id="url" name="url" placeholder="https://nextupkaraoke.com/queue?host=...&venue=...&mode=tv" required>$escapedUrl</textarea>
      <div class="actions">
        <button type="button" class="secondary" onclick="document.getElementById('url').value=''">Clear</button>
        <button type="submit" class="primary">Display on TV</button>
      </div>
    </form>
    <p class="hint">Tip: If you paste a regular /queue link without <code>mode=tv</code>, NextUp TV adds it automatically.</p>
  </div>
</body>
</html>
        """.trimIndent()
    }

    private fun buildSuccessPage(url: String): String {
        return """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>Sent to TV</title>
<style>
  body {
    margin: 0;
    min-height: 100vh;
    background: #000000;
    color: #ffffff;
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 20px;
  }
  .card {
    max-width: 440px;
    width: 100%;
    background: #1C1C1E;
    border: 1px solid rgba(48,209,88,0.45);
    border-radius: 22px;
    padding: 28px 24px;
    text-align: center;
  }
  .check {
    width: 56px;
    height: 56px;
    border-radius: 50%;
    margin: 0 auto 14px;
    background: rgba(48,209,88,0.18);
    color: #30D158;
    font-size: 30px;
    line-height: 56px;
    font-weight: 700;
  }
  h1 { margin: 0 0 8px; font-size: 22px; }
  p { margin: 0 0 12px; color: #AEAEB2; font-size: 14px; }
  .url {
    background: #2C2C2E;
    border-radius: 12px;
    padding: 10px 12px;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    font-size: 12px;
    color: #E5E5EA;
    word-break: break-all;
  }
</style>
</head>
<body>
  <div class="card">
    <div class="check">&#10003;</div>
    <h1>TV Screen Updated!</h1>
    <p>Your Android TV is now loading:</p>
    <div class="url">${escapeHtml(url)}</div>
  </div>
</body>
</html>
        """.trimIndent()
    }

    private fun buildErrorPage(message: String): String {
        return """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>NextUp TV</title>
<style>
  body { margin: 0; min-height: 100vh; background: #000; color: #fff; font-family: sans-serif; display: flex; align-items: center; justify-content: center; padding: 20px; }
  .card { max-width: 420px; background: #1C1C1E; border: 1px solid rgba(255,69,58,0.45); border-radius: 20px; padding: 24px; text-align: center; }
</style>
</head>
<body><div class="card"><h2>Oops</h2><p>${escapeHtml(message)}</p></div></body>
</html>
        """.trimIndent()
    }

    private fun escapeHtml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    companion object {
        private fun generateToken(): String {
            val bytes = ByteArray(3)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun getLocalIpv4Address(): String? {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    for (addr in intf.inetAddresses) {
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val ip = addr.hostAddress
                            if (!ip.isNullOrBlank() && !ip.startsWith("169.254.")) {
                                return ip
                            }
                        }
                    }
                }
                null
            } catch (_: Exception) {
                null
            }
        }
    }
}
