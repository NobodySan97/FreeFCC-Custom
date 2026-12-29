package com.freefcc.app

import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handles incoming LAN HTTP API commands and DUML diagnostic exchanges cleanly
 * outside [FccViewModel].
 */
internal class LanCommandRouter(
    private val transport: DumlTransport,
    private val lanDiagnosticBusy: AtomicBoolean,
    private val beginHardwareOp: () -> HardwareLock.Lease?,
    private val beginLanWrite: () -> LanWriteLease?,
    private val isConnected: () -> Boolean,
    private val isKeepaliveRunning: () -> Boolean,
    private val isDownloadingUpdate: () -> Boolean,
    private val hasUpdateInfo: () -> Boolean,
    private val onConnect: () -> Boolean,
    private val onEnableFcc: () -> Boolean,
    private val onStartKeepalive: () -> Boolean,
    private val onStopKeepalive: () -> Unit,
    private val onRefreshLedState: () -> Boolean,
    private val onSetLed: (Boolean) -> Boolean,
    private val onRefreshGpsState: () -> Boolean,
    private val onSetGps: (Boolean) -> Boolean,
    private val onQueryDeviceInfo: () -> Boolean,
    private val onProbeSerial: () -> Boolean,
    private val onProbe4g: () -> Unit,
    private val onActivate4g: () -> Boolean,
    private val onCheckForUpdates: () -> Unit,
    private val onDownloadUpdate: () -> Unit,
    private val onLaunchDjiFly: () -> Boolean,
    private val onStartLogcatCapture: (Map<String, String>) -> Boolean,
    private val log: (String) -> Unit
) {
    fun handle(params: Map<String, String>): NetworkApiResponse {
        val command = params["command"]?.trim()?.lowercase(Locale.US)
            ?: return lanError(400, "missing_command")

        if (command == "help") {
            return NetworkApiResponse(
                200,
                LanJson.objectOf(
                    "ok" to true,
                    "commands" to LAN_COMMANDS,
                    "raw_duml_parameters" to listOf(
                        "sender (default 0x2a)",
                        "dst",
                        "cmd_set",
                        "cmd_id",
                        "cmd_type (default 0x40)",
                        "payload (hex)",
                        "port (default 40009)",
                        "timeout_ms (duml_request)",
                        "wrapper=true|false (duml_send only)",
                        "duration_ms=100..10000 (duml_capture)",
                        "max_frames=1..128 (duml_capture)",
                        "wire_hex, duration_ms, max_bytes (wire_exchange)",
                        "duration_ms=1000..120000 (logcat_capture, default 60000)"
                    )
                )
            )
        }

        log("LAN command received: $command")
        return try {
            when (command) {
                "ping" -> NetworkApiResponse(
                    200,
                    LanJson.objectOf("ok" to true, "command" to command, "reply" to "pong")
                )
                "connect" -> acceptedHardware(command) { onConnect() }
                "fcc_enable" -> acceptedHardware(command, requireConnected = true) { onEnableFcc() }
                "keepalive_start" -> if (!isConnected()) {
                    lanError(412, "controller_not_connected")
                } else {
                    acceptedBoolean(command, onStartKeepalive(), "monitor_start_failed")
                }
                "keepalive_stop" -> accepted(command) { onStopKeepalive() }
                "home_point_wait_start" -> if (!isConnected()) {
                    lanError(412, "controller_not_connected")
                } else {
                    acceptedBoolean(command, onStartKeepalive(), "monitor_start_failed")
                }
                "home_point_wait_stop" -> accepted(command) { onStopKeepalive() }
                "led_read" -> acceptedBoolean(command, onRefreshLedState(), "led_busy")
                "led_on" -> acceptedBoolean(command, onSetLed(true), "led_busy")
                "led_off" -> acceptedBoolean(command, onSetLed(false), "led_busy")
                "gps_read" -> acceptedBoolean(command, onRefreshGpsState(), "gps_busy")
                "gps_on" -> acceptedBoolean(command, onSetGps(true), "gps_busy")
                "gps_off" -> acceptedBoolean(command, onSetGps(false), "gps_busy")
                "device_info" -> acceptedHardware(command, requireConnected = true) { onQueryDeviceInfo() }
                "serial_probe" -> acceptedHardware(command, requireConnected = false) { onProbeSerial() }
                "four_g_probe" -> accepted(command) { onProbe4g() }
                "four_g_activate" -> acceptedHardware(command, requireConnected = false) { onActivate4g() }
                "update_check" -> accepted(command) { onCheckForUpdates() }
                "update_download" -> when {
                    isDownloadingUpdate() -> lanError(409, "update_download_busy")
                    !hasUpdateInfo() -> lanError(412, "update_not_checked")
                    else -> accepted(command) { onDownloadUpdate() }
                }
                "launch_dji_fly" -> accepted(command) { onLaunchDjiFly() }
                "duml_send" -> handleLanDuml(params, expectResponse = false)
                "duml_request" -> handleLanDuml(params, expectResponse = true)
                "duml_capture" -> handleLanDumlCapture(params)
                "wire_exchange" -> handleLanWireExchange(params)
                "local_socket_inventory" -> handleLocalSocketInventory()
                "logcat_capture" -> acceptedBoolean(
                    command,
                    onStartLogcatCapture(params),
                    "logcat_capture_busy"
                )
                else -> lanError(400, "unknown_command")
            }
        } catch (e: IllegalArgumentException) {
            lanError(400, e.message ?: "invalid_parameters")
        }
    }

    private fun handleLocalSocketInventory(): NetworkApiResponse {
        if (isKeepaliveRunning()) {
            return lanError(409, "auto_fcc_running")
        }
        val hardwareLease = beginHardwareOp() ?: return lanError(409, "hardware_busy")
        return try {
            val result = LocalSocketInventory.capture()
            log(
                "Local socket inventory: ${result.tcpListenerPorts.size} TCP listeners, " +
                    "${result.unixSocketNames.size} named Unix sockets, " +
                    "complete=${result.complete} in ${result.durationMs}ms"
            )
            NetworkApiResponse(200, LanJson.objectOf(*result.asJsonFields()))
        } finally {
            hardwareLease.close()
        }
    }

    private fun accepted(command: String, action: () -> Unit): NetworkApiResponse {
        action()
        return NetworkApiResponse(
            202,
            LanJson.objectOf("ok" to true, "command" to command, "state" to "accepted")
        )
    }

    private fun acceptedHardware(
        command: String,
        requireConnected: Boolean = false,
        action: () -> Boolean
    ): NetworkApiResponse {
        if (requireConnected && !isConnected()) {
            return lanError(412, "controller_not_connected")
        }
        return acceptedBoolean(command, action(), "hardware_busy")
    }

    private fun acceptedBoolean(command: String, accepted: Boolean, error: String): NetworkApiResponse =
        if (accepted) {
            NetworkApiResponse(
                202,
                LanJson.objectOf("ok" to true, "command" to command, "state" to "accepted")
            )
        } else {
            lanError(409, error)
        }

    private fun handleLanDuml(
        params: Map<String, String>,
        expectResponse: Boolean
    ): NetworkApiResponse {
        val sender = LanCommandCodec.optionalByte(params, "sender", 0x2A)
        val destination = LanCommandCodec.requiredByte(params, "dst")
        val cmdSet = LanCommandCodec.requiredByte(params, "cmd_set")
        val cmdId = LanCommandCodec.requiredByte(params, "cmd_id")
        val cmdType = LanCommandCodec.optionalByte(params, "cmd_type", 0x40)
        val payload = LanCommandCodec.optionalHex(params)
        val port = LanCommandCodec.optionalPort(params)
        val timeoutMs = LanCommandCodec.optionalTimeout(params)
        val wrapper = LanCommandCodec.optionalBoolean(params, "wrapper")
        require(!expectResponse || !wrapper) { "wrapped_response_not_supported" }

        val request = DumlBuilder().buildFrame(
            DumlFrame(
                sender = sender,
                cmdType = cmdType,
                cmdSet = cmdSet,
                cmdId = cmdId,
                dst = destination,
                payload = payload
            )
        )
        val wireRequest = if (wrapper) Profiles.wrapFrame(request) else request
        val requestHex = LanCommandCodec.bytesToHex(request)
        if (!lanDiagnosticBusy.compareAndSet(false, true)) {
            return lanError(409, "diagnostic_busy")
        }
        val writeLease = beginLanWrite()
        if (writeLease == null) {
            lanDiagnosticBusy.set(false)
            return lanError(409, "hardware_busy")
        }
        val portLease = if (port == DumlTransport.PORT_LED) {
            Port40007Lock.acquireForExternalBlocking()
        } else {
            null
        }
        if (port == DumlTransport.PORT_LED && portLease == null) {
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "port_40007_busy")
        }
        val sessionLease = DumlPortSessionLock.tryBegin(port)
        if (sessionLease == null) {
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "duml_port_busy")
        }

        val commandLabel = "%02x:%02x".format(Locale.US, cmdSet, cmdId)
        log(
            "LAN DUML ${if (expectResponse) "request" else "send"} $commandLabel " +
                "dst=%02x port=$port payload=${LanCommandCodec.bytesToHex(payload)}"
                    .format(Locale.US, destination)
        )

        return try {
            if (!expectResponse) {
                val sent = transport.sendFrame(
                    frame = wireRequest,
                    readWindowMs = timeoutMs,
                    port = port,
                    onWriteFlushed = writeLease::close
                )
                if (sent) {
                    log("LAN DUML send $commandLabel completed")
                    NetworkApiResponse(
                        200,
                        LanJson.objectOf(
                            "ok" to true,
                            "command" to "duml_send",
                            "request_hex" to requestHex,
                            "wire_hex" to LanCommandCodec.bytesToHex(wireRequest),
                            "port" to port
                        )
                    )
                } else {
                    log("LAN DUML send $commandLabel failed")
                    lanError(502, "send_failed", requestHex)
                }
            } else {
                val startedAt = System.currentTimeMillis()
                val exchange = transport.sendAndReceiveRaw(
                    frame = request,
                    readWindowMs = timeoutMs,
                    port = port,
                    autoDetectPort = false,
                    onWriteFlushed = writeLease::close
                )
                val elapsedMs = System.currentTimeMillis() - startedAt
                val responseHex = exchange.responseFrame?.let(LanCommandCodec::bytesToHex)
                val responsePayload = exchange.validatedPayload
                val unmatchedHex = exchange.lastCompleteUnmatchedFrame
                    ?.let(LanCommandCodec::bytesToHex)
                val partialHex = exchange.partialTail?.let(LanCommandCodec::bytesToHex)

                when {
                    !exchange.writeCompleted -> {
                        log("LAN DUML request $commandLabel write failed at ${exchange.failureStage}")
                        NetworkApiResponse(
                            502,
                            LanJson.objectOf(
                                "ok" to false,
                                "command" to "duml_request",
                                "error" to "send_failed",
                                "failure_stage" to exchange.failureStage,
                                "request_hex" to requestHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                    exchange.matchedFrame == null &&
                        exchange.lastCompleteUnmatchedFrame == null &&
                        exchange.partialTail == null -> {
                        log("LAN DUML request $commandLabel timed out after ${elapsedMs}ms")
                        NetworkApiResponse(
                            504,
                            LanJson.objectOf(
                                "ok" to false,
                                "command" to "duml_request",
                                "error" to "no_response",
                                "request_hex" to requestHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                    exchange.matchedFrame == null || responsePayload == null -> {
                        log("LAN DUML request $commandLabel returned evidence but no matching response")
                        NetworkApiResponse(
                            502,
                            LanJson.objectOf(
                                "ok" to false,
                                "command" to "duml_request",
                                "error" to "no_matching_response",
                                "request_hex" to requestHex,
                                "response_hex" to responseHex,
                                "last_unmatched_hex" to unmatchedHex,
                                "partial_tail_hex" to partialHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                    else -> {
                        val payloadHex = LanCommandCodec.bytesToHex(responsePayload)
                        log("LAN DUML response $commandLabel payload=$payloadHex")
                        NetworkApiResponse(
                            200,
                            LanJson.objectOf(
                                "ok" to true,
                                "command" to "duml_request",
                                "request_hex" to requestHex,
                                "response_hex" to responseHex,
                                "payload_hex" to payloadHex,
                                "last_unmatched_hex" to unmatchedHex,
                                "partial_tail_hex" to partialHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                }
            }
        } finally {
            sessionLease.close()
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
        }
    }

    private fun handleLanDumlCapture(params: Map<String, String>): NetworkApiResponse {
        val port = LanCommandCodec.optionalPort(params)
        val durationMs = LanCommandCodec.optionalCaptureDuration(params)
        val maxFrames = LanCommandCodec.optionalCaptureMaxFrames(params)
        if (!lanDiagnosticBusy.compareAndSet(false, true)) {
            return lanError(409, "diagnostic_busy")
        }
        log("LAN DUML capture started: port=$port duration=${durationMs}ms max=$maxFrames")
        val portLease = if (port == DumlTransport.PORT_LED) {
            Port40007Lock.acquireForExternalBlocking()
        } else {
            null
        }
        if (port == DumlTransport.PORT_LED && portLease == null) {
            lanDiagnosticBusy.set(false)
            return lanError(409, "port_40007_busy")
        }
        val sessionLease = DumlPortSessionLock.tryBegin(port)
        if (sessionLease == null) {
            portLease?.let(Port40007Lock::releaseFromLed)
            lanDiagnosticBusy.set(false)
            return lanError(409, "duml_port_busy")
        }

        return try {
            val frames = transport.captureFrames(
                durationMs = durationMs,
                maxFrames = maxFrames,
                port = port
            )
            val decoded = frames.map { frame ->
                val totalLength = frame.size
                linkedMapOf<String, Any?>(
                    "hex" to LanCommandCodec.bytesToHex(frame),
                    "length" to totalLength,
                    "sender" to "0x%02x".format(Locale.US, frame[4].toInt() and 0xFF),
                    "dst" to "0x%02x".format(Locale.US, frame[5].toInt() and 0xFF),
                    "seq" to ((frame[6].toInt() and 0xFF) or ((frame[7].toInt() and 0xFF) shl 8)),
                    "cmd_type" to "0x%02x".format(Locale.US, frame[8].toInt() and 0xFF),
                    "cmd_set" to "0x%02x".format(Locale.US, frame[9].toInt() and 0xFF),
                    "cmd_id" to "0x%02x".format(Locale.US, frame[10].toInt() and 0xFF),
                    "payload_hex" to if (totalLength > 13) {
                        LanCommandCodec.bytesToHex(frame.copyOfRange(11, totalLength - 2))
                    } else {
                        ""
                    }
                )
            }
            log("LAN DUML capture completed: ${frames.size} frame(s)")
            NetworkApiResponse(
                200,
                LanJson.objectOf(
                    "ok" to true,
                    "command" to "duml_capture",
                    "port" to port,
                    "duration_ms" to durationMs,
                    "captured" to frames.size,
                    "frames" to decoded
                )
            )
        } finally {
            sessionLease.close()
            portLease?.let(Port40007Lock::releaseFromLed)
            lanDiagnosticBusy.set(false)
        }
    }

    private fun handleLanWireExchange(params: Map<String, String>): NetworkApiResponse {
        val wire = LanCommandCodec.requiredWireHex(params)
        val port = LanCommandCodec.optionalPort(params)
        val durationMs = LanCommandCodec.optionalCaptureDuration(params)
        val maxBytes = LanCommandCodec.optionalMaxBytes(params)
        if (!lanDiagnosticBusy.compareAndSet(false, true)) {
            return lanError(409, "diagnostic_busy")
        }
        val writeLease = beginLanWrite()
        if (writeLease == null) {
            lanDiagnosticBusy.set(false)
            return lanError(409, "hardware_busy")
        }
        val portLease = if (port == DumlTransport.PORT_LED) {
            Port40007Lock.acquireForExternalBlocking()
        } else {
            null
        }
        if (port == DumlTransport.PORT_LED && portLease == null) {
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "port_40007_busy")
        }
        val sessionLease = DumlPortSessionLock.tryBegin(port)
        if (sessionLease == null) {
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "duml_port_busy")
        }

        log("LAN wire exchange started: port=$port tx=${wire.size}B window=${durationMs}ms max=$maxBytes")
        return try {
            val startedAt = System.currentTimeMillis()
            val exchange = transport.exchangeWire(
                wire = wire,
                durationMs = durationMs,
                maxBytes = maxBytes,
                port = port,
                onWriteFlushed = writeLease::close
            )
            val elapsedMs = System.currentTimeMillis() - startedAt
            if (!exchange.writeCompleted) {
                log("LAN wire exchange write failed at ${exchange.failureStage}")
                NetworkApiResponse(
                    502,
                    LanJson.objectOf(
                        "ok" to false,
                        "command" to "wire_exchange",
                        "error" to "send_failed",
                        "failure_stage" to exchange.failureStage,
                        "port" to port,
                        "request_hex" to LanCommandCodec.bytesToHex(wire),
                        "elapsed_ms" to elapsedMs
                    )
                )
            } else if (exchange.failureStage == "read") {
                log("LAN wire exchange read failed after ${exchange.responseBytes.size}B")
                NetworkApiResponse(
                    502,
                    LanJson.objectOf(
                        "ok" to false,
                        "command" to "wire_exchange",
                        "error" to "read_failed",
                        "failure_stage" to exchange.failureStage,
                        "termination" to exchange.termination?.name?.lowercase(Locale.US),
                        "truncated" to true,
                        "port" to port,
                        "request_hex" to LanCommandCodec.bytesToHex(wire),
                        "response_hex" to LanCommandCodec.bytesToHex(exchange.responseBytes),
                        "response_bytes" to exchange.responseBytes.size,
                        "elapsed_ms" to elapsedMs
                    )
                )
            } else {
                log("LAN wire exchange completed: rx=${exchange.responseBytes.size}B elapsed=${elapsedMs}ms")
                NetworkApiResponse(
                    200,
                    LanJson.objectOf(
                        "ok" to true,
                        "command" to "wire_exchange",
                        "port" to port,
                        "request_hex" to LanCommandCodec.bytesToHex(wire),
                        "response_hex" to LanCommandCodec.bytesToHex(exchange.responseBytes),
                        "response_bytes" to exchange.responseBytes.size,
                        "termination" to exchange.termination?.name?.lowercase(Locale.US),
                        "truncated" to (exchange.termination == WireReadTermination.MAX_BYTES),
                        "elapsed_ms" to elapsedMs
                    )
                )
            }
        } finally {
            sessionLease.close()
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
        }
    }

    private fun lanError(code: Int, error: String, requestHex: String? = null): NetworkApiResponse =
        NetworkApiResponse(
            code,
            if (requestHex == null) {
                LanJson.objectOf("ok" to false, "error" to error)
            } else {
                LanJson.objectOf("ok" to false, "error" to error, "request_hex" to requestHex)
            }
        )

    companion object {
        val LAN_COMMANDS = listOf(
            "ping",
            "connect",
            "fcc_enable",
            "keepalive_start",
            "keepalive_stop",
            "home_point_wait_start",
            "home_point_wait_stop",
            "led_read",
            "led_on",
            "led_off",
            "gps_read",
            "gps_on",
            "gps_off",
            "device_info",
            "serial_probe",
            "four_g_probe",
            "four_g_activate",
            "update_check",
            "update_download",
            "launch_dji_fly",
            "duml_send",
            "duml_request",
            "duml_capture",
            "wire_exchange",
            "local_socket_inventory",
            "logcat_capture"
        )
    }
}
