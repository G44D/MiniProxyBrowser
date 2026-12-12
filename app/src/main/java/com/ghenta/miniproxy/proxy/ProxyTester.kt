package com.ghenta.miniproxy.proxy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

data class IpCheckResult(
    val ip: String,
    val country: String,
    val countryCode: String,
    val city: String,
    val isp: String,
    val timezoneId: String,
    val timezoneUtc: String
)

object ProxyTester {

    suspend fun testProxy(config: ProxyConfigData?): Result<IpCheckResult> = withContext(Dispatchers.IO) {
        var tempRelay: LocalProxyServer? = null
        try {
            val clientBuilder = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)

            if (config != null) {
                val relay = LocalProxyServer(config)
                val localPort = relay.start()
                tempRelay = relay
                clientBuilder.proxy(
                    Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", localPort))
                )
            }

            val client = clientBuilder.build()
            val request = Request.Builder()
                .url("https://ipwho.is/")
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string()
                    ?: return@withContext Result.failure(IllegalStateException("Empty response from ipwho.is"))
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("HTTP ${response.code} from ipwho.is")
                    )
                }

                val json = JSONObject(body)
                if (!json.optBoolean("success", true)) {
                    val msg = json.optString("message", "ipwho.is lookup failed")
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                val connection = json.optJSONObject("connection")
                val timezone = json.optJSONObject("timezone")

                Result.success(
                    IpCheckResult(
                        ip = json.optString("ip", "Unknown"),
                        country = json.optString("country", "Unknown"),
                        countryCode = json.optString("country_code", ""),
                        city = json.optString("city", "Unknown"),
                        isp = connection?.optString("isp")
                            ?.takeIf { it.isNotBlank() }
                            ?: connection?.optString("org", "Unknown")
                            ?: "Unknown",
                        timezoneId = timezone?.optString("id", "UTC") ?: "UTC",
                        timezoneUtc = timezone?.optString("utc", "") ?: ""
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            tempRelay?.stop()
        }
    }
}
