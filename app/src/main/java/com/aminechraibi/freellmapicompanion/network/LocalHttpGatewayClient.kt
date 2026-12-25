package com.aminechraibi.freellmapicompanion.network

import com.aminechraibi.freellmapicompanion.BuildConfig
import com.aminechraibi.freellmapicompanion.data.model.EndpointHealth
import com.aminechraibi.freellmapicompanion.data.model.EndpointStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

data class UpstreamReleaseInfo(
    val latestTag: String? = null,
    val latestCommitSha: String? = null,
    val summary: String? = null
)

interface GatewayHttpClient {
    suspend fun checkDashboard(host: String, port: Int): EndpointHealth
    suspend fun checkApi(host: String, port: Int): EndpointHealth
    suspend fun fetchUpstreamReleaseInfo(): Result<UpstreamReleaseInfo>
}

/**
 * Lightweight OkHttp client with strict host validation.
 * Cleartext HTTP is strictly limited to loopback and RFC-1918 / link-local private LAN addresses.
 */
class LocalHttpGatewayClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .callTimeout(4000, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
) : GatewayHttpClient {

    override suspend fun checkDashboard(host: String, port: Int): EndpointHealth {
        if (!isAllowedLocalHost(host)) {
            return EndpointHealth(
                status = EndpointStatus.OFFLINE,
                message = "Blocked non-local host for HTTP check."
            )
        }
        return probeUrl("http://$host:$port/", isApiEndpoint = false)
    }

    override suspend fun checkApi(host: String, port: Int): EndpointHealth {
        if (!isAllowedLocalHost(host)) {
            return EndpointHealth(
                status = EndpointStatus.OFFLINE,
                message = "Blocked non-local host for HTTP check."
            )
        }
        // Probe OpenAI-compatible /v1/models endpoint to distinguish connectivity, auth, and provider state
        return probeUrl("http://$host:$port/v1/models", isApiEndpoint = true)
    }

    override suspend fun fetchUpstreamReleaseInfo(): Result<UpstreamReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val releaseReq = Request.Builder()
                .url("https://api.github.com/repos/tashfeenahmed/freellmapi/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "FreeLLMAPI-Companion-Android/${BuildConfig.VERSION_NAME}")
                .build()

            var tag: String? = null
            var summary: String? = null
            client.newCall(releaseReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    tag = json.optString("tag_name").takeIf { it.isNotBlank() }
                    summary = json.optString("body").takeIf { it.isNotBlank() }?.take(400)
                }
            }

            val commitReq = Request.Builder()
                .url("https://api.github.com/repos/tashfeenahmed/freellmapi/commits/HEAD")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "FreeLLMAPI-Companion-Android/${BuildConfig.VERSION_NAME}")
                .build()

            var sha: String? = null
            client.newCall(commitReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    sha = json.optString("sha").takeIf { it.length >= 7 }?.take(7)
                    if (summary == null) {
                        summary = json.optJSONObject("commit")?.optString("message")?.lines()?.firstOrNull()
                    }
                }
            }

            UpstreamReleaseInfo(
                latestTag = tag,
                latestCommitSha = sha,
                summary = summary
            )
        }
    }

    private suspend fun probeUrl(url: String, isApiEndpoint: Boolean): EndpointHealth = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val request = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "FreeLLMAPI-Companion/${BuildConfig.VERSION_NAME}")
                .build()

            client.newCall(request).execute().use { response ->
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val code = response.code
                val health = classifyHttpResponse(code, latency, isApiEndpoint)
                health
            }
        } catch (_: ConnectException) {
            EndpointHealth(
                status = EndpointStatus.OFFLINE,
                message = "Connection refused"
            )
        } catch (_: SocketTimeoutException) {
            EndpointHealth(
                status = EndpointStatus.OFFLINE,
                message = "Request timed out"
            )
        } catch (e: IOException) {
            EndpointHealth(
                status = EndpointStatus.OFFLINE,
                message = e.message?.take(80) ?: "Network error"
            )
        }
    }

    companion object {
        fun classifyHttpResponse(code: Int, latencyMs: Long, isApiEndpoint: Boolean): EndpointHealth {
            return when (code) {
                in 200..399 -> EndpointHealth(
                    status = EndpointStatus.ONLINE,
                    httpCode = code,
                    latencyMs = latencyMs,
                    message = if (isApiEndpoint) "API reachable (HTTP $code)" else "Dashboard reachable (HTTP $code)"
                )
                401, 403 -> EndpointHealth(
                    status = EndpointStatus.AUTH_REQUIRED,
                    httpCode = code,
                    latencyMs = latencyMs,
                    message = "API reachable, authentication required (HTTP $code)"
                )
                404 -> EndpointHealth(
                    status = if (isApiEndpoint) EndpointStatus.PROVIDER_ERROR else EndpointStatus.ONLINE,
                    httpCode = code,
                    latencyMs = latencyMs,
                    message = if (isApiEndpoint) "Endpoint path returned HTTP 404" else "HTTP 404"
                )
                in 500..599 -> EndpointHealth(
                    status = EndpointStatus.PROVIDER_ERROR,
                    httpCode = code,
                    latencyMs = latencyMs,
                    message = if (isApiEndpoint) {
                        "API reachable, upstream provider error (HTTP $code)"
                    } else {
                        "Server error (HTTP $code)"
                    }
                )
                else -> EndpointHealth(
                    status = EndpointStatus.ONLINE,
                    httpCode = code,
                    latencyMs = latencyMs,
                    message = "HTTP $code"
                )
            }
        }

        /**
         * Strictly permits only loopback or RFC-1918 / link-local private IPv4 addresses
         * for cleartext HTTP probes.
         */
        fun isAllowedLocalHost(host: String): Boolean {
            val clean = host.trim().lowercase()
            if (clean == "localhost" || clean == "127.0.0.1" || clean == "::1" || clean == "10.0.2.2") {
                return true
            }
            val parts = clean.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (a, b) = octets[0] to octets[1]
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254)
        }
    }
}
