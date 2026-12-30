package com.example.tor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Lightweight, coroutine-friendly Tor Control Protocol client over TCP (e.g. 127.0.0.1:9051).
 */
class TorControlClient {

    data class BootstrapInfo(
        val progress: Int,
        val summary: String
    )

    suspend fun sendCommand(
        host: String = "127.0.0.1",
        port: Int = 9051,
        cookieFile: File? = null,
        command: String,
        timeoutMs: Int = 2000
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))

            // Authenticate via cookie file if available, else empty auth
            val authLine = if (cookieFile != null && cookieFile.exists() && cookieFile.canRead()) {
                val hex = cookieFile.readBytes().joinToString("") { "%02x".format(it) }
                "AUTHENTICATE $hex"
            } else {
                "AUTHENTICATE"
            }
            writer.write("$authLine\r\n")
            writer.flush()
            val authResp = readResponse(reader)
            if (authResp.none { it.startsWith("250") }) {
                return@withContext Result.failure(
                    IllegalStateException("Tor Control auth failed: ${authResp.lastOrNull().orEmpty()}")
                )
            }

            writer.write("$command\r\n")
            writer.flush()
            val cmdResp = readResponse(reader)
            if (cmdResp.any { it.startsWith("250") }) {
                Result.success(cmdResp)
            } else {
                Result.failure(
                    IllegalStateException(cmdResp.lastOrNull() ?: "Команда Tor отклонена")
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { socket.close() }
        }
    }

    suspend fun getBootstrapStatus(
        host: String = "127.0.0.1",
        port: Int = 9051,
        cookieFile: File? = null
    ): BootstrapInfo? {
        val res = sendCommand(
            host = host,
            port = port,
            cookieFile = cookieFile,
            command = "GETINFO status/bootstrap-phase",
            timeoutMs = 1500
        ).getOrNull() ?: return null

        val line = res.firstOrNull { it.contains("BOOTSTRAP") } ?: return null
        val progress = Regex("""PROGRESS=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val summary = Regex("""SUMMARY="([^"]+)"""").find(line)?.groupValues?.get(1) ?: "Подключение..."
        return BootstrapInfo(progress = progress, summary = summary)
    }

    suspend fun applyBridge(
        bridgeLine: String,
        host: String = "127.0.0.1",
        port: Int = 9051,
        cookieFile: File? = null
    ): Result<List<String>> {
        val escaped = bridgeLine.replace("\"", "\\\"")
        return sendCommand(
            host = host,
            port = port,
            cookieFile = cookieFile,
            command = "SETCONF UseBridges=1 Bridge=\"$escaped\"",
            timeoutMs = 2500
        )
    }

    suspend fun signalNewNym(
        host: String = "127.0.0.1",
        port: Int = 9051,
        cookieFile: File? = null
    ): Result<List<String>> = sendCommand(
        host = host,
        port = port,
        cookieFile = cookieFile,
        command = "SIGNAL NEWNYM",
        timeoutMs = 2000
    )

    private fun readResponse(reader: BufferedReader): List<String> {
        val lines = mutableListOf<String>()
        while (true) {
            val line = reader.readLine() ?: break
            lines.add(line)
            if (line.length >= 4 && line[3] == ' ') break
            if (lines.size > 64) break
        }
        return lines
    }
}
