package com.freefcc.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanControlTest {

    @Test
    fun jsonEscapesControlCharacters() {
        val json = LanJson.objectOf(
            "ok" to true,
            "message" to "line 1\n\"line 2\"",
            "commands" to listOf("ping", "duml_request")
        )

        assertEquals(
            "{\"ok\":true, \"message\":\"line 1\\n\\\"line 2\\\"\", \"commands\":[\"ping\", \"duml_request\"]}",
            json
        )
    }

    @Test
    fun jsonEncodesCapturedFrameMaps() {
        val json = LanJson.objectOf(
            "frames" to listOf(linkedMapOf("cmd_set" to "0x03", "seq" to 42))
        )

        assertEquals("{\"frames\":[{\"cmd_set\":\"0x03\", \"seq\":42}]}", json)
    }

    @Test
    fun rawDumlParametersAcceptHexAndKnownPorts() {
        val params = mapOf(
            "dst" to "0x03",
            "cmd_set" to "3",
            "cmd_id" to "0xE2",
            "payload" to "00:00_01 00",
            "port" to "40009"
        )

        assertEquals(3, LanCommandCodec.requiredByte(params, "dst"))
        assertEquals(0xE2, LanCommandCodec.requiredByte(params, "cmd_id"))
        assertArrayEquals(byteArrayOf(0, 0, 1, 0), LanCommandCodec.optionalHex(params))
        assertEquals(40009, LanCommandCodec.optionalPort(params))
        assertEquals(3000, LanCommandCodec.optionalCaptureDuration(emptyMap()))
        assertEquals(64, LanCommandCodec.optionalCaptureMaxFrames(emptyMap()))
        assertEquals(16_384, LanCommandCodec.optionalMaxBytes(emptyMap()))
        assertArrayEquals(
            byteArrayOf(0x55, 0xCC.toByte()),
            LanCommandCodec.requiredWireHex(mapOf("wire_hex" to "55cc"))
        )
    }

    @Test
    fun rawDumlParametersRejectUnknownPort() {
        val result = runCatching {
            LanCommandCodec.optionalPort(mapOf("port" to "22"))
        }

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun statusJsonExposesDiagnosticAndFirmwareAsWriteEvidenceOnly() {
        val attempt = FccApplyAttempt(
            origin = FccApplyOrigin.MANUAL,
            homePointObservedAtMs = null,
            startedAtMs = 1_000L,
            finishedAtMs = 1_500L,
            port = 40009,
            expectedWrites = 42,
            flushedWrites = 42,
            matchingAcks = 2,
            outcome = FccApplyOutcome.ALL_WRITES_FLUSHED
        )
        val json = buildLanStatusJson(
            current = AppState(
                isConnected = true,
                isFccEnabled = true,
                fccPath = FccPath.ROUTED,
                fccMode = FccMode.NEW_FW,
                appliedVia = "Routed WLM",
                wirelessOnly = true,
                cellularSession = false,
                selectedAutoMode = AutoFccMode.PERIODIC_10S,
                fccOutcome = "verified",
                fccDetail = "Readback confirms US",
                regionReadback = "US",
                lastAckSummary = "ACKs: 2/2",
                fourGLinkMode = "HYBRID",
                diagnosticReport = "FCC Diagnostic\nline 2",
                aircraftFirmware = "01.00.0900"
            ),
            runtime = FccRuntimeSnapshot(
                keepaliveStatus = KeepaliveRuntimeStatus.RUNNING,
                controllerPort = 40009,
                lastSuccessfulWriteAtMs = 1_234L,
                lastApplyAttempt = attempt
            ),
            keepaliveRequested = true
        )

        assertTrue(json.contains("\"diagnostic_report\":\"FCC Diagnostic\\nline 2\""))
        assertTrue(json.contains("\"aircraft_firmware\":\"01.00.0900\""))
        assertTrue(json.contains("\"fcc_path\":\"routed\""))
        assertTrue(json.contains("\"fcc_mode\":\"new_fw\""))
        assertTrue(json.contains("\"applied_via\":\"Routed WLM\""))
        assertTrue(json.contains("\"wireless_only\":true"))
        assertTrue(json.contains("\"cellular_session\":false"))
        assertTrue(json.contains("\"auto_fcc\":true"))
        assertTrue(json.contains("\"selected_auto_mode\":\"periodic_5s\""))
        assertTrue(json.contains("\"fcc_outcome\":\"verified\""))
        assertTrue(json.contains("\"fcc_detail\":\"Readback confirms US\""))
        assertTrue(json.contains("\"region_readback\":\"US\""))
        assertTrue(json.contains("\"last_ack_summary\":\"ACKs: 2/2\""))
        assertTrue(json.contains("\"four_g_link_mode\":\"HYBRID\""))
        assertTrue(json.contains("\"fcc_enabled\":null"))
        assertTrue(json.contains("\"fcc_sequence_written\":true"))
        assertTrue(json.contains("\"fcc_write_state\":\"written_current_process\""))
        assertTrue(json.contains("\"fcc_last_attempt_outcome\":\"all_writes_flushed\""))
        assertTrue(json.contains("\"fcc_last_attempt_matching_acks\":2"))
        assertTrue(json.contains("\"keepalive_status\":\"running\""))
        assertTrue(json.contains("\"keepalive_requested\":true"))

        val blank = buildLanStatusJson(
            current = AppState(),
            runtime = FccRuntimeSnapshot(),
            keepaliveRequested = false
        )
        assertTrue(blank.contains("\"diagnostic_report\":\"\""))
        assertTrue(blank.contains("\"aircraft_firmware\":\"\""))
        assertTrue(blank.contains("\"auto_fcc\":false"))
        assertTrue(blank.contains("\"selected_auto_mode\":null"))
        assertTrue(blank.contains("\"fcc_enabled\":null"))
        assertTrue(blank.contains("\"fcc_write_state\":\"unknown\""))
        assertTrue(blank.contains("\"keepalive_requested\":false"))
    }
}
