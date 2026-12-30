package com.example.tor

import android.os.SystemClock
import com.example.data.model.BridgeEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

sealed interface ProbeResult {
    data class Success(val latencyMs: Int) : ProbeResult
    data class Slow(val latencyMs: Int, val reason: String) : ProbeResult
    data class Failure(val reason: String, val elapsedMs: Int) : ProbeResult
}

object BridgeProber {

    suspend fun probeTcp(
        bridge: BridgeEntity,
        timeoutMs: Int,
        latencyThresholdMs: Int
    ): ProbeResult = withContext(Dispatchers.IO) {
        val safeTimeout = timeoutMs.coerceIn(500, 10_000)
        val start = SystemClock.elapsedRealtime()
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(bridge.address, bridge.port), safeTimeout)
            val rtt = (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
            if (rtt > latencyThresholdMs) {
                ProbeResult.Slow(
                    latencyMs = rtt,
                    reason = "Высокий пинг: ${rtt} мс (> ${latencyThresholdMs} мс)"
                )
            } else {
                ProbeResult.Success(latencyMs = rtt)
            }
        } catch (_: SocketTimeoutException) {
            val elapsed = (SystemClock.elapsedRealtime() - start).toInt()
            ProbeResult.Failure(reason = "Тайм-аут соединения (${safeTimeout} мс)", elapsedMs = elapsed)
        } catch (e: IOException) {
            val elapsed = (SystemClock.elapsedRealtime() - start).toInt()
            val detail = when {
                e.message?.contains("ECONNREFUSED", ignoreCase = true) == true -> "Порт отклонён"
                e.message?.contains("ENETUNREACH", ignoreCase = true) == true -> "Сеть недоступна"
                e.message?.contains("EHOSTUNREACH", ignoreCase = true) == true -> "Узел недоступен"
                e.message?.contains("Unable to resolve host", ignoreCase = true) == true -> "DNS не найден"
                else -> e.message?.take(48) ?: "Ошибка сокета"
            }
            ProbeResult.Failure(reason = detail, elapsedMs = elapsed)
        } catch (e: SecurityException) {
            val elapsed = (SystemClock.elapsedRealtime() - start).toInt()
            ProbeResult.Failure(reason = "Блокировка доступа: ${e.message ?: "security"}", elapsedMs = elapsed)
        } finally {
            runCatching { socket.close() }
        }
    }

    suspend fun isLocalPortOpen(host: String, port: Int, timeoutMs: Int = 800): Boolean =
        withContext(Dispatchers.IO) {
            if (port !in 1..65535) return@withContext false
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            } catch (_: Exception) {
                false
            } finally {
                runCatching { socket.close() }
            }
        }

    /**
     * Performs a real SOCKS5 greeting + CONNECT handshake with remote DNS (domain type 0x03)
     * through Tor's SOCKS port to prove the tunnel is genuinely passing traffic.
     */
    suspend fun verifySocks5Tunnel(
        proxyHost: String = "127.0.0.1",
        proxyPort: Int,
        targetHost: String = "check.torproject.org",
        targetPort: Int = 443,
        timeoutMs: Int = 6000
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (proxyPort !in 1..65535) {
            return@withContext Result.failure(IllegalArgumentException("Некорректный порт SOCKS5"))
        }
        val start = SystemClock.elapsedRealtime()
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs.coerceAtMost(2500))
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            val inp = socket.getInputStream()

            // SOCKS5 greeting: version 5, 1 auth method, NO_AUTH (0x00)
            out.write(byteArrayOf(0x05, 0x01, 0x00))
            out.flush()
            val greeting = ByteArray(2)
            if (inp.read(greeting) != 2 || greeting[0] != 0x05.toByte() || greeting[1] != 0x00.toByte()) {
                return@withContext Result.failure(IllegalStateException("SOCKS5 отклонил подключение без авторизации"))
            }

            // SOCKS5 CONNECT request with domain name (ATYP = 0x03, remote DNS inside Tor)
            val hostBytes = targetHost.toByteArray(Charsets.US_ASCII)
            val req = ByteArray(4 + 1 + hostBytes.size + 2)
            req[0] = 0x05 // VER
            req[1] = 0x01 // CMD = CONNECT
            req[2] = 0x00 // RSV
            req[3] = 0x03 // ATYP = DOMAINNAME
            req[4] = hostBytes.size.toByte()
            System.arraycopy(hostBytes, 0, req, 5, hostBytes.size)
            val portOffset = 5 + hostBytes.size
            req[portOffset] = ((targetPort shr 8) and 0xFF).toByte()
            req[portOffset + 1] = (targetPort and 0xFF).toByte()
            out.write(req)
            out.flush()

            val header = ByteArray(4)
            if (inp.read(header) < 2 || header[0] != 0x05.toByte()) {
                return@withContext Result.failure(IllegalStateException("Некорректный ответ SOCKS5 от Tor"))
            }
            val rep = header[1].toInt() and 0xFF
            if (rep != 0x00) {
                val msg = when (rep) {
                    0x01 -> "Tor ещё не построил цепочку (ошибка SOCKS5 0x01)"
                    0x04 -> "Узел недоступен через текущий мост"
                    0x05 -> "Соединение отклонено выходным узлом"
                    0x06 -> "Тайм-аут цепочки Tor (TTL expired)"
                    else -> "Ошибка SOCKS5 код $rep"
                }
                return@withContext Result.failure(IllegalStateException(msg))
            }
            val rtt = (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
            Result.success(rtt)
        } catch (_: SocketTimeoutException) {
            Result.failure(IllegalStateException("Тайм-аут туннеля Tor через SOCKS5"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Ошибка проверки SOCKS5"))
        } finally {
            runCatching { socket.close() }
        }
    }

    /**
     * Verifies Tor's HTTPTunnelPort using a real HTTP CONNECT request.
     * Preferred over SOCKS5 on real Android devices because Chromium WebView handles
     * HTTP proxy CONNECT with remote DNS reliably across OEM WebView versions.
     */
    suspend fun verifyHttpTunnel(
        proxyHost: String = "127.0.0.1",
        proxyPort: Int,
        targetHost: String = "check.torproject.org",
        targetPort: Int = 443,
        timeoutMs: Int = 6000
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (proxyPort !in 1..65535) {
            return@withContext Result.failure(IllegalArgumentException("Некорректный HTTP-порт"))
        }
        val start = SystemClock.elapsedRealtime()
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(proxyHost, proxyPort), timeoutMs.coerceAtMost(2500))
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            val req = "CONNECT $targetHost:$targetPort HTTP/1.1\r\nHost: $targetHost:$targetPort\r\n\r\n"
            out.write(req.toByteArray(Charsets.US_ASCII))
            out.flush()

            val buffer = ByteArray(256)
            val n = socket.getInputStream().read(buffer)
            if (n <= 0) {
                return@withContext Result.failure(IllegalStateException("Пустой ответ от HTTP-туннеля Tor"))
            }
            val statusLine = String(buffer, 0, n, Charsets.US_ASCII).lineSequence().firstOrNull().orEmpty()
            if (statusLine.contains(" 200")) {
                val rtt = (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
                Result.success(rtt)
            } else {
                Result.failure(IllegalStateException("HTTP-туннель Tor: ${statusLine.take(48)}"))
            }
        } catch (_: SocketTimeoutException) {
            Result.failure(IllegalStateException("Тайм-аут HTTP-туннеля Tor"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Ошибка HTTP-туннеля"))
        } finally {
            runCatching { socket.close() }
        }
    }
}
