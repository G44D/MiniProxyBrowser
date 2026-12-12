package com.ghenta.miniproxy.proxy

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

enum class ProxyScheme {
    HTTP,
    SOCKS5
}

data class ProxyConfigData(
    val scheme: ProxyScheme,
    val host: String,
    val port: Int,
    val username: String? = null,
    val password: String? = null
) {
    fun toDisplayString(): String {
        val auth = if (!username.isNullOrEmpty()) {
            "$username:••••@"
        } else ""
        val schemeStr = when (scheme) {
            ProxyScheme.HTTP -> "http"
            ProxyScheme.SOCKS5 -> "socks5"
        }
        return "$schemeStr://$auth$host:$port"
    }

    companion object {
        fun parse(rawInput: String): Result<ProxyConfigData> {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Proxy URL cannot be empty"))
            }

            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd <= 0) {
                return Result.failure(
                    IllegalArgumentException("Missing scheme. Use http:// or socks5://")
                )
            }

            val schemeRaw = trimmed.substring(0, schemeEnd).lowercase()
            val scheme = when (schemeRaw) {
                "http" -> ProxyScheme.HTTP
                "socks5" -> ProxyScheme.SOCKS5
                else -> return Result.failure(
                    IllegalArgumentException("Unsupported scheme '$schemeRaw'. Use http:// or socks5://")
                )
            }

            val authorityAndPath = trimmed.substring(schemeEnd + 3)
            val authority = authorityAndPath.substringBefore('/').trim()
            if (authority.isEmpty()) {
                return Result.failure(IllegalArgumentException("Missing host and port"))
            }

            val atIndex = authority.lastIndexOf('@')
            var username: String? = null
            var password: String? = null
            val hostPortPart: String

            if (atIndex != -1) {
                val userInfo = authority.substring(0, atIndex)
                hostPortPart = authority.substring(atIndex + 1)
                val colonIdx = userInfo.indexOf(':')
                if (colonIdx == -1) {
                    username = decode(userInfo)
                    password = ""
                } else {
                    username = decode(userInfo.substring(0, colonIdx))
                    password = decode(userInfo.substring(colonIdx + 1))
                }
            } else {
                hostPortPart = authority
            }

            val host: String
            val portStr: String
            if (hostPortPart.startsWith("[")) {
                val closeBracket = hostPortPart.indexOf(']')
                if (closeBracket == -1) {
                    return Result.failure(IllegalArgumentException("Invalid IPv6 host format"))
                }
                host = hostPortPart.substring(1, closeBracket)
                val rest = hostPortPart.substring(closeBracket + 1)
                if (!rest.startsWith(":")) {
                    return Result.failure(IllegalArgumentException("Missing port after host"))
                }
                portStr = rest.substring(1)
            } else {
                val colonIdx = hostPortPart.lastIndexOf(':')
                if (colonIdx <= 0) {
                    return Result.failure(IllegalArgumentException("Missing port (expected host:port)"))
                }
                host = hostPortPart.substring(0, colonIdx).trim()
                portStr = hostPortPart.substring(colonIdx + 1).trim()
            }

            if (host.isEmpty()) {
                return Result.failure(IllegalArgumentException("Host cannot be empty"))
            }

            val port = portStr.toIntOrNull()
                ?: return Result.failure(IllegalArgumentException("Invalid port '$portStr'"))
            if (port !in 1..65535) {
                return Result.failure(IllegalArgumentException("Port must be between 1 and 65535"))
            }

            return Result.success(
                ProxyConfigData(
                    scheme = scheme,
                    host = host,
                    port = port,
                    username = username,
                    password = password
                )
            )
        }

        private fun decode(value: String): String {
            return try {
                URLDecoder.decode(value, StandardCharsets.UTF_8.name())
            } catch (_: Exception) {
                value
            }
        }
    }
}
