package com.example.tor

import com.example.data.model.BridgeEntity
import com.example.data.model.BridgeType

object BridgeParser {

    private val HOST_PORT_REGEX = Regex("""^\[?([A-Za-z0-9._:-]+)]?:(\d{1,5})$""")
    private val HEX_FINGERPRINT_REGEX = Regex("""^[0-9A-Fa-f]{40}$""")

    /**
     * Parses either:
     *  - "1.2.3.4:443"
     *  - "1.2.3.4:443 <40-hex-fingerprint>"
     *  - "Bridge obfs4 1.2.3.4:443 <fingerprint> cert=... iat-mode=0"
     *  - "webtunnel [::1]:443 ..."
     */
    fun parseBridgeLine(
        rawInput: String,
        customName: String = "",
        countryCode: String = "XX"
    ): Result<BridgeEntity> {
        val firstLine = rawInput.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            .orEmpty()
        val cleaned = firstLine
            .removePrefix("Bridge ")
            .removePrefix("bridge ")
            .trim()

        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("Строка моста не должна быть пустой"))
        }

        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) {
            return Result.failure(IllegalArgumentException("Неверный формат строки моста"))
        }

        var idx = 0
        val type = when (tokens[0].lowercase()) {
            "obfs4" -> {
                idx = 1
                BridgeType.OBFS4
            }
            "webtunnel" -> {
                idx = 1
                BridgeType.WEBTUNNEL
            }
            "snowflake" -> {
                idx = 1
                BridgeType.SNOWFLAKE
            }
            else -> BridgeType.VANILLA
        }

        if (idx >= tokens.size) {
            return Result.failure(IllegalArgumentException("Отсутствует адрес и порт моста"))
        }

        val endpointMatch = HOST_PORT_REGEX.matchEntire(tokens[idx])
            ?: return Result.failure(IllegalArgumentException("Укажите адрес в формате IP:ПОРТ"))

        val host = endpointMatch.groupValues[1]
        val port = endpointMatch.groupValues[2].toIntOrNull()
        if (port == null || port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Некорректный порт (1–65535)"))
        }

        val fingerprint = tokens.getOrNull(idx + 1)
            ?.takeIf { HEX_FINGERPRINT_REGEX.matches(it) }
            .orEmpty()

        val displayName = customName.trim().ifBlank {
            "${type.label} ${host.takeLast(11)}"
        }

        val cc = countryCode.trim().uppercase().take(2).ifBlank { "XX" }

        return Result.success(
            BridgeEntity(
                name = displayName,
                countryCode = cc,
                address = host,
                port = port,
                fingerprint = fingerprint,
                rawBridgeLine = cleaned,
                bridgeType = type.name,
                isCustom = true
            )
        )
    }

    fun normalizeUserUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return trimmed
        }
        // Block unsafe URI schemes
        if (lower.startsWith("javascript:") || lower.startsWith("file:") || lower.startsWith("data:") || lower.startsWith("content:")) {
            return ""
        }
        val looksLikeUrl = !trimmed.contains(' ') && (
            trimmed.contains('.') ||
                lower.endsWith(".onion") ||
                lower.startsWith("localhost")
            )
        return if (looksLikeUrl) {
            val scheme = if (lower.endsWith(".onion") || lower.startsWith("localhost")) "http://" else "https://"
            "$scheme$trimmed"
        } else {
            val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
            "https://lite.duckduckgo.com/lite/?q=$encoded"
        }
    }
}
