package com.ghenta.miniproxy.proxy

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local TCP proxy relay bound to 127.0.0.1.
 * Accepts plain HTTP/CONNECT requests from Android WebView (via ProxyController)
 * and forwards them to an upstream HTTP or SOCKS5 proxy with optional user:pass auth.
 */
class LocalProxyServer(private val upstream: ProxyConfigData) {

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptExecutor: ExecutorService? = null
    private var workerExecutor: ExecutorService? = null

    val localPort: Int
        get() = serverSocket?.localPort ?: -1

    fun start(): Int {
        if (running.get()) return localPort
        val ss = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        running.set(true)

        acceptExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "MiniProxy-Accept").apply { isDaemon = true }
        }
        workerExecutor = Executors.newCachedThreadPool { r ->
            Thread(r, "MiniProxy-Worker").apply { isDaemon = true }
        }

        acceptExecutor?.execute {
            while (running.get() && !ss.isClosed) {
                try {
                    val client = ss.accept()
                    workerExecutor?.execute { handleClient(client) }
                } catch (_: IOException) {
                    if (!running.get()) break
                }
            }
        }
        return ss.localPort
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptExecutor?.shutdownNow()
        workerExecutor?.shutdownNow()
        acceptExecutor = null
        workerExecutor = null
    }

    private fun handleClient(client: Socket) {
        var upstreamSocket: Socket? = null
        try {
            client.soTimeout = 30_000
            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()

            val headerBytes = readHttpHeaderBlock(clientIn) ?: return
            val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val requestLine = lines[0]
            val parts = requestLine.split(" ")
            if (parts.size < 3) {
                sendSimpleError(clientOut, "400 Bad Request")
                return
            }

            val method = parts[0].uppercase()
            val target = parts[1]
            val version = parts[2]

            if (method == "CONNECT") {
                val (targetHost, targetPort) = parseHostPort(target, 443)
                upstreamSocket = connectToUpstream()
                when (upstream.scheme) {
                    ProxyScheme.HTTP -> handleHttpConnect(
                        clientOut,
                        upstreamSocket,
                        targetHost,
                        targetPort
                    )
                    ProxyScheme.SOCKS5 -> handleSocks5Connect(
                        clientOut,
                        upstreamSocket,
                        targetHost,
                        targetPort
                    )
                }
                client.soTimeout = 0
                upstreamSocket.soTimeout = 0
                relayBidirectional(client, upstreamSocket)
            } else {
                upstreamSocket = connectToUpstream()
                when (upstream.scheme) {
                    ProxyScheme.HTTP -> handleHttpPlainRequest(
                        upstreamSocket,
                        requestLine,
                        lines.drop(1)
                    )
                    ProxyScheme.SOCKS5 -> handleSocks5PlainRequest(
                        upstreamSocket,
                        method,
                        target,
                        version,
                        lines.drop(1)
                    )
                }
                client.soTimeout = 0
                upstreamSocket.soTimeout = 0
                relayBidirectional(client, upstreamSocket)
            }
        } catch (_: Exception) {
            try {
                client.getOutputStream().write(
                    "HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray()
                )
            } catch (_: Exception) {
            }
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
            }
            try {
                upstreamSocket?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun connectToUpstream(): Socket {
        return Socket().apply {
            soTimeout = 30_000
            connect(InetSocketAddress(upstream.host, upstream.port), 15_000)
        }
    }

    private fun handleHttpConnect(
        clientOut: OutputStream,
        upstreamSocket: Socket,
        targetHost: String,
        targetPort: Int
    ) {
        val upOut = upstreamSocket.getOutputStream()
        val upIn = upstreamSocket.getInputStream()

        val sb = StringBuilder()
        sb.append("CONNECT ").append(targetHost).append(":").append(targetPort).append(" HTTP/1.1\r\n")
        sb.append("Host: ").append(targetHost).append(":").append(targetPort).append("\r\n")
        buildProxyAuthHeader()?.let { auth ->
            sb.append("Proxy-Authorization: ").append(auth).append("\r\n")
        }
        sb.append("Proxy-Connection: keep-alive\r\n\r\n")

        upOut.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        upOut.flush()

        val respHeader = readHttpHeaderBlock(upIn)
            ?: throw IOException("Upstream HTTP proxy closed during CONNECT")
        val respText = String(respHeader, StandardCharsets.ISO_8859_1)
        val statusLine = respText.substringBefore("\r\n")
        if (!statusLine.contains(" 200")) {
            clientOut.write(respHeader)
            clientOut.flush()
            throw IOException("Upstream CONNECT failed: $statusLine")
        }

        clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        clientOut.flush()
    }

    private fun handleHttpPlainRequest(
        upstreamSocket: Socket,
        requestLine: String,
        headers: List<String>
    ) {
        val upOut = upstreamSocket.getOutputStream()
        val sb = StringBuilder()
        sb.append(requestLine).append("\r\n")

        var hasProxyAuth = false
        for (line in headers) {
            if (line.isEmpty()) continue
            val lower = line.lowercase()
            if (lower.startsWith("proxy-connection:")) continue
            if (lower.startsWith("proxy-authorization:")) {
                hasProxyAuth = true
            }
            sb.append(line).append("\r\n")
        }
        if (!hasProxyAuth) {
            buildProxyAuthHeader()?.let { auth ->
                sb.append("Proxy-Authorization: ").append(auth).append("\r\n")
            }
        }
        sb.append("Connection: close\r\n\r\n")

        upOut.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        upOut.flush()
    }

    private fun handleSocks5Connect(
        clientOut: OutputStream,
        upstreamSocket: Socket,
        targetHost: String,
        targetPort: Int
    ) {
        performSocks5Tunnel(upstreamSocket, targetHost, targetPort)
        clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        clientOut.flush()
    }

    private fun handleSocks5PlainRequest(
        upstreamSocket: Socket,
        method: String,
        target: String,
        version: String,
        headers: List<String>
    ) {
        val uri = try {
            URI(target)
        } catch (_: Exception) {
            null
        }
        val hostHeader = headers.firstOrNull { it.lowercase().startsWith("host:") }
            ?.substringAfter(':')?.trim()

        val rawHostPort = uri?.authority ?: hostHeader
            ?: throw IOException("Cannot determine host for plain HTTP request")
        val (targetHost, targetPort) = parseHostPort(rawHostPort, 80)

        performSocks5Tunnel(upstreamSocket, targetHost, targetPort)

        val originPath = if (uri != null && uri.rawPath != null) {
            val path = uri.rawPath.ifEmpty { "/" }
            if (uri.rawQuery != null) "$path?${uri.rawQuery}" else path
        } else {
            target
        }

        val upOut = upstreamSocket.getOutputStream()
        val sb = StringBuilder()
        sb.append(method).append(" ").append(originPath).append(" ").append(version).append("\r\n")
        for (line in headers) {
            if (line.isEmpty()) continue
            val lower = line.lowercase()
            if (lower.startsWith("proxy-connection:") || lower.startsWith("proxy-authorization:")) {
                continue
            }
            sb.append(line).append("\r\n")
        }
        sb.append("Connection: close\r\n\r\n")

        upOut.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
        upOut.flush()
    }

    private fun performSocks5Tunnel(
        socket: Socket,
        targetHost: String,
        targetPort: Int
    ) {
        val upIn = socket.getInputStream()
        val upOut = socket.getOutputStream()

        val hasCredentials = !upstream.username.isNullOrEmpty()
        if (hasCredentials) {
            upOut.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
        } else {
            upOut.write(byteArrayOf(0x05, 0x01, 0x00))
        }
        upOut.flush()

        val greeting = readExact(upIn, 2)
        if (greeting[0] != 0x05.toByte()) {
            throw IOException("Invalid SOCKS5 version: ${greeting[0]}")
        }
        val chosenMethod = greeting[1].toInt() and 0xFF
        when (chosenMethod) {
            0x00 -> Unit
            0x02 -> {
                val userBytes = (upstream.username ?: "").toByteArray(StandardCharsets.UTF_8)
                val passBytes = (upstream.password ?: "").toByteArray(StandardCharsets.UTF_8)
                if (userBytes.size > 255 || passBytes.size > 255) {
                    throw IOException("SOCKS5 credentials exceed 255 bytes")
                }
                val authPacket = ByteArrayOutputStream()
                authPacket.write(0x01)
                authPacket.write(userBytes.size)
                authPacket.write(userBytes)
                authPacket.write(passBytes.size)
                authPacket.write(passBytes)
                upOut.write(authPacket.toByteArray())
                upOut.flush()

                val authResp = readExact(upIn, 2)
                if (authResp[1] != 0x00.toByte()) {
                    throw IOException("SOCKS5 authentication failed")
                }
            }
            else -> throw IOException("SOCKS5 server rejected auth methods: $chosenMethod")
        }

        val req = ByteArrayOutputStream()
        req.write(0x05)
        req.write(0x01)
        req.write(0x00)

        val ipv4 = tryParseIpv4(targetHost)
        if (ipv4 != null) {
            req.write(0x01)
            req.write(ipv4)
        } else {
            val hostBytes = targetHost.toByteArray(StandardCharsets.UTF_8)
            if (hostBytes.size > 255) {
                throw IOException("Target hostname too long for SOCKS5")
            }
            req.write(0x03)
            req.write(hostBytes.size)
            req.write(hostBytes)
        }
        req.write((targetPort ushr 8) and 0xFF)
        req.write(targetPort and 0xFF)

        upOut.write(req.toByteArray())
        upOut.flush()

        val replyHead = readExact(upIn, 4)
        if (replyHead[0] != 0x05.toByte() || replyHead[1] != 0x00.toByte()) {
            throw IOException("SOCKS5 CONNECT failed with code ${replyHead[1].toInt() and 0xFF}")
        }
        when (replyHead[3].toInt() and 0xFF) {
            0x01 -> readExact(upIn, 4 + 2)
            0x03 -> {
                val len = upIn.read()
                if (len < 0) throw EOFException("Unexpected EOF reading SOCKS5 domain")
                readExact(upIn, len + 2)
            }
            0x04 -> readExact(upIn, 16 + 2)
            else -> throw IOException("Unknown SOCKS5 ATYP")
        }
    }

    private fun buildProxyAuthHeader(): String? {
        val user = upstream.username
        if (user.isNullOrEmpty()) return null
        val creds = "$user:${upstream.password ?: ""}"
        val encoded = Base64.encodeToString(creds.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        return "Basic $encoded"
    }

    private fun relayBidirectional(client: Socket, upstreamSocket: Socket) {
        val t1 = Thread({
            pipe(client.getInputStream(), upstreamSocket.getOutputStream())
            try {
                upstreamSocket.shutdownOutput()
            } catch (_: Exception) {
            }
        }, "MiniProxy-PipeUp")

        val t2 = Thread({
            pipe(upstreamSocket.getInputStream(), client.getOutputStream())
            try {
                client.shutdownOutput()
            } catch (_: Exception) {
            }
        }, "MiniProxy-PipeDown")

        t1.start()
        t2.start()
        t1.join()
        t2.join()
    }

    private fun pipe(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        try {
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                output.flush()
            }
        } catch (_: IOException) {
        }
    }

    private fun readHttpHeaderBlock(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var state = 0
        while (out.size() < 64 * 1024) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toByteArray()
            }
            out.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return out.toByteArray() else if (b == '\r'.code) 1 else 0
                else -> 0
            }
        }
        throw IOException("HTTP header block too large")
    }

    private fun readExact(input: InputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val read = input.read(buf, offset, len - offset)
            if (read == -1) throw EOFException("Unexpected EOF")
            offset += read
        }
        return buf
    }

    private fun parseHostPort(hostPort: String, defaultPort: Int): Pair<String, Int> {
        val trimmed = hostPort.trim()
        if (trimmed.startsWith("[")) {
            val endBracket = trimmed.indexOf(']')
            if (endBracket != -1) {
                val host = trimmed.substring(1, endBracket)
                val rest = trimmed.substring(endBracket + 1)
                val port = if (rest.startsWith(":")) {
                    rest.substring(1).toIntOrNull() ?: defaultPort
                } else {
                    defaultPort
                }
                return host to port
            }
        }
        val colonIdx = trimmed.lastIndexOf(':')
        return if (colonIdx > 0) {
            val host = trimmed.substring(0, colonIdx)
            val port = trimmed.substring(colonIdx + 1).toIntOrNull() ?: defaultPort
            host to port
        } else {
            trimmed to defaultPort
        }
    }

    private fun tryParseIpv4(host: String): ByteArray? {
        val parts = host.split(".")
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            bytes[i] = v.toByte()
        }
        return try {
            val addr = InetAddress.getByAddress(bytes)
            if (addr is Inet4Address) bytes else null
        } catch (_: Exception) {
            null
        }
    }

    private fun sendSimpleError(out: OutputStream, status: String) {
        out.write("HTTP/1.1 $status\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        out.flush()
    }
}
