package com.freefcc.app

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure formatting helpers for controller version payloads and GPS/LED readback labels.
 */
internal object FccControlFormatters {

    private val PERSISTED_TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss", Locale.getDefault())

    fun persistedStatus(prefix: String, label: String, verifiedAtMs: Long): String {
        val timestamp = if (verifiedAtMs > 0L) {
            PERSISTED_TIME_FORMATTER.format(
                Instant.ofEpochMilli(verifiedAtMs).atZone(ZoneId.systemDefault())
            )
        } else {
            "unknown time"
        }
        return "$prefix $label at $timestamp"
    }

    fun gpsLabel(readback: GpsReadback): String = when (readback.state) {
        GpsState.ON -> "ON"
        GpsState.OFF -> "OFF"
        GpsState.UNEXPECTED -> "UNEXPECTED (0x%02X)".format(Locale.US, readback.rawValue)
        GpsState.UNKNOWN -> "UNKNOWN"
    }

    fun ledLabel(readback: LedReadback): String = when (readback.state) {
        LedState.ON -> "ON"
        LedState.OFF -> "OFF"
        LedState.PARTIAL -> "PARTIAL (0x%02X)".format(Locale.US, readback.rawValue)
        LedState.UNKNOWN -> "UNKNOWN"
    }

    fun formatVersionResponse(payload: ByteArray): String {
        val lines = mutableListOf<String>()
        if (payload.size >= 18) {
            val hwVersion = String(payload, 2, 16, Charsets.US_ASCII).trimEnd('\u0000')
            lines.add("Hardware: $hwVersion")
        }
        if (payload.size >= 22) {
            val ldrVersion = readUInt32LE(payload, 18)
            lines.add("Bootloader: ${formatVersion(ldrVersion)}")
        }
        if (payload.size >= 26) {
            val appVersion = readUInt32LE(payload, 22)
            lines.add("Firmware: ${formatVersion(appVersion)}")
        }
        lines.add("")
        lines.add("Raw payload (${payload.size} bytes):")
        lines.add(payload.joinToString(" ") { "%02x".format(it) })
        return lines.joinToString("\n")
    }

    fun readUInt32LE(data: ByteArray, offset: Int): Long =
        ((data[offset].toLong() and 0xFF)) or
            ((data[offset + 1].toLong() and 0xFF) shl 8) or
            ((data[offset + 2].toLong() and 0xFF) shl 16) or
            ((data[offset + 3].toLong() and 0xFF) shl 24)

    fun formatVersion(version: Long): String = DiagnosticReport.formatDjiVersion(version)

    fun firmwareVersionFrom(payload: ByteArray): String? =
        if (payload.size >= 26) formatVersion(readUInt32LE(payload, 22)) else null
}
