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
}
