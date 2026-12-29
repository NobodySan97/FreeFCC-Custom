package com.freefcc.app

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

private data class DumlStreamResult(
    val completeFrames: List<ByteArray>,
    val matchedFrame: ByteArray?,
    val matchedPayload: ByteArray?,
    val lastCompleteUnmatchedFrame: ByteArray?,
    val partialTail: ByteArray?
)

/**
 * Sends DUML frames to the controller's local TCP proxy at 127.0.0.1:40009.
 *
 * The proxy expects one frame per TCP connection: open, write, read ACK, close.
 * This matches the original DJI app behaviour exactly.
 */
class DumlTransport {

    // Ports that DJI controllers may listen on for DUML commands.
    // RC2 uses 40009. RC Pro 2 and RC Plus use 40007 or 8901-8904.
    private val SCAN_PORTS = listOf(PORT, PORT_LED, PORT_ALT_1, PORT_ALT_2, PORT_ALT_3, PORT_ALT_4)

    /**
     * Finds which port the DUML proxy is listening on by trying each one.
     * Caches the result so subsequent calls don't need to scan.
     */
    @Volatile
    private var discoveredPort: Int = -1

    /**
     * Serialises every connection to a given localhost DUML proxy port across
     * all [DumlTransport] instances so a passive route listener or model probe
     * never shares the single-client proxy with an active query or send.
     */
    private fun proxyLockFor(port: Int): Any =
        proxyLocks.computeIfAbsent(port) { Any() }

    private val discoveryLock = Any()

    private fun resolvePort(port: Int): Int =
        if (port == PORT) findWorkingPort() else port

    /** Returns the port that was detected, or -1 if none found yet. */
    fun getDetectedPort(): Int = discoveredPort

    private fun findWorkingPort(): Int {
        // The port is detected at connect; probing it before every connection
        // would open an empty client and can starve the real one.
        if (discoveredPort > 0) return discoveredPort
        return synchronized(discoveryLock) {
            if (discoveredPort > 0) return@synchronized discoveredPort
            for (p in SCAN_PORTS) {
                if (isReachable(p)) {
                    discoveredPort = p
                    return@synchronized p
                }
            }
            PORT // fallback to default
        }
    }

    /**
     * Sends a list of frames over multiple rounds, draining ACKs best-effort.
     * Automatically finds the correct DUML port for the controller type.
     *
     * Uses sequential short-lived TCP connections (one frame per connection,
     * matching the DJI proxy contract) with aggressive ACK handling: the ACK
     * read uses the shortest timeout that still reliably drains the proxy
     * response, and the post-ACK settle delay is minimal. This gives a fast
     * apply (e.g. a multi-frame, 2-round FCC unlock completes in ~6s on a healthy
     * RC link, vs ~12s with the old generous timeouts).
     *
     * @param onProgress Called with a 0..1 float as frames are sent
     * @return true only if every requested frame write completed successfully
     */
    fun sendFrames(
        frames: List<ByteArray>,
        rounds: Int = 1,
        interFrameDelayMs: Long = 150,
        interRoundDelayMs: Long = 0,
        readWindowMs: Int = 80,
        port: Int = PORT,
        routeFrames: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Boolean {
        if (frames.isEmpty() || rounds <= 0) return false
        return sendFramesDetailed(
            frames = frames,
            rounds = rounds,
            interFrameDelayMs = interFrameDelayMs,
            interRoundDelayMs = interRoundDelayMs,
            readWindowMs = readWindowMs,
            port = port,
            waitForAck = false,
            datagram = false,
            routeFrames = routeFrames,
            onProgress = onProgress
        ).allWritesOk
    }

    /**
     * Same as [sendFrames], but keeps what the proxy returned for every frame
     * and classifies it (see [DumlBuilder.classifyAck]).
     *
     * With [waitForAck] = false the timing is identical to [sendFrames] (one
     * short read per frame), so this can back the normal apply. With
     * [waitForAck] = true it keeps reading for up to [readWindowMs] until the
     * matching response arrives — slower, used by the diagnostic.
     *
     * Note: a write that succeeds is NOT proof the aircraft applied anything.
     * The ACK status is the closest signal available here.
     */
    fun sendFramesDetailed(
        frames: List<ByteArray>,
        rounds: Int = 1,
        interFrameDelayMs: Long = 150,
        interRoundDelayMs: Long = 0,
        readWindowMs: Int = 80,
        port: Int = PORT,
        waitForAck: Boolean = false,
        datagram: Boolean = false,
        routeFrames: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): SendReport {
        if (frames.isEmpty() || rounds <= 0) return SendReport(false, emptyList())
        if (datagram) {
            return sendFramesDetailedLocked(
                frames, rounds, interFrameDelayMs, interRoundDelayMs, readWindowMs, port,
                waitForAck, datagram = true, routeFrames, onProgress
            )
        }
        val effectivePort = resolvePort(port)
        return synchronized(proxyLockFor(effectivePort)) {
            sendFramesDetailedLocked(
                frames, rounds, interFrameDelayMs, interRoundDelayMs, readWindowMs, effectivePort,
                waitForAck, datagram = false, routeFrames, onProgress
            )
        }
    }

    private fun sendFramesDetailedLocked(
        frames: List<ByteArray>,
        rounds: Int,
        interFrameDelayMs: Long,
        interRoundDelayMs: Long,
        readWindowMs: Int,
        port: Int,
        waitForAck: Boolean,
        datagram: Boolean,
        routeFrames: Boolean,
        onProgress: (Float) -> Unit
    ): SendReport {
        if (frames.isEmpty() || rounds <= 0) return SendReport(false, emptyList())

        // effectivePort was already resolved and locked by sendFramesDetailed.
        val effectivePort = port

        // Resolve the route table once for the whole apply, then send the same
        // ordered batch in every round (a later observation does not rewrite
        // frames that were already built for this operation).
        val outgoing = if (routeFrames) frames.map { routeFrame(it) } else frames

        // Attempt every frame regardless of earlier failures, but only report
        // success if every single write succeeded — a partial send is a failed
        // apply, not a success.
        val results = mutableListOf<Boolean>()
        val acks = mutableListOf<FrameAck>()
        val totalSends = outgoing.size * rounds
        var sent = 0

        for (round in 0 until rounds) {
            outgoing.forEachIndexed { index, outFrame ->
                val (written, data) = if (datagram) {
                    sendDatagram(outFrame, if (waitForAck) readWindowMs else 0)
                } else {
                    sendOneFrameCapture(outFrame, readWindowMs, effectivePort, waitForAck)
                }
                results.add(written)
                val ack = DumlBuilder.classifyAck(outFrame, written, data)
                acks.add(
                    FrameAck(
                        round = round,
                        index = index,
                        cmdSet = byteAt(outFrame, 9),
                        cmdId = byteAt(outFrame, 10),
                        dst = byteAt(outFrame, 5),
                        status = ack.status,
                        retCode = ack.retCode,
                        bytes = ack.bytes
                    )
                )
                sent++
                onProgress(sent.toFloat() / totalSends)
                if (interFrameDelayMs > 0 && index < outgoing.lastIndex) {
                    Thread.sleep(interFrameDelayMs)
                }
            }
            if (interRoundDelayMs > 0 && round < rounds - 1) {
                Thread.sleep(interRoundDelayMs)
            }
        }
        return SendReport(allFramesSucceeded(results), acks)
    }

    /**
     * Reads the radio's configured region/country code.
     *
     * Sends the Wi-Fi country-code query (`07:19`) to the aircraft-side radio
     * and parses the reply payload for a 2–8 letter code such as `AU` or `DE`.
     * Two payload variants are tried because the query accepts an optional
     * band selector; whichever answers first wins.
     *
     * @return the region code, or null if the radio did not answer usefully
     */
    fun readRegion(
        readWindowMs: Int = 350,
        port: Int = PORT,
        routing: FccRouting = FccRouting.legacy
    ): String? {
        val builder = DumlBuilder()
        for (payload in listOf(ByteArray(0), byteArrayOf(0xC0.toByte()))) {
            val frame = try {
                builder.buildFrame(
                    DumlFrame(sender = 130, cmdType = 32, cmdSet = 7, cmdId = 0x19, dst = 9, payload = payload)
                )
            } catch (_: IllegalArgumentException) {
                continue
            }
            val reply = queryRadio(frame, readWindowMs, routing, port) ?: continue
            ApplyPolicy.parseRegionCode(reply)?.let { return it }
        }
        return null
    }

    internal fun sendAndAwaitResponse(
        frame: ByteArray,
        windowMs: Int = 500,
        port: Int = PORT,
        observations: FccRouting.Observations? = null
    ): ByteArray? {
        val effectivePort = resolvePort(port)
        return synchronized(proxyLockFor(effectivePort)) {
            sendAndAwaitResponseLocked(frame, windowMs, effectivePort, observations)
        }
    }

    private fun sendAndAwaitResponseLocked(
        frame: ByteArray,
        windowMs: Int,
        effectivePort: Int,
        observations: FccRouting.Observations?
    ): ByteArray? {
        var socket: Socket? = null
        try {
            val outFrame = routeFrame(frame)
            socket = Socket()
            socket.connect(InetSocketAddress(HOST, effectivePort), CONNECT_TIMEOUT_MS)
            socket.tcpNoDelay = true
            socket.soTimeout = 60
            socket.getOutputStream().apply { write(outFrame); flush() }
            val input = socket.getInputStream()
            val acc = ByteArrayOutputStream()
            val buf = ByteArray(2048)
            val deadline = System.nanoTime() + windowMs * 1_000_000L
            while (System.nanoTime() < deadline && acc.size() < 65536) {
                try {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        acc.write(buf, 0, n)
                        val bytes = acc.toByteArray()
                        learnedRoutes.record(bytes)
                        DumlBuilder.findResponse(outFrame, bytes, discovery = observations != null)?.let {
                            observations?.record(bytes)
                            return it
                        }
                    }
                } catch (_: java.net.SocketTimeoutException) { /* read timeout — keep waiting */ }
                  catch (_: IOException) { break /* connection reset — stop reading */ }
            }
            if (acc.size() > 0) {
                val bytes = acc.toByteArray()
                learnedRoutes.record(bytes)
                observations?.record(bytes)
            }
            return null
        } catch (_: IOException) {
            return null
        } catch (_: RuntimeException) {
            return null
        } finally {
            try { socket?.close() } catch (_: IOException) {}
        }
    }

    /**
     * Sends a single frame and returns the raw response payload.
     * Used for request/response commands like version inquiry.
     *
     * The response is a full DUML frame (0x55 header + payload + CRC).
     * This method extracts and returns just the payload bytes.
     *
     * @return response payload, or null if no response was received
     */
    fun sendAndReceive(
        frame: ByteArray,
        readWindowMs: Int = 500,
        port: Int = PORT,
        routeFrames: Boolean = true
    ): ByteArray? {
        return sendAndReceiveRaw(frame, readWindowMs, port, routeFrames = routeFrames).validatedPayload
    }

    /** Sends one already-built frame to the exact requested port. */
    fun sendFrame(
        frame: ByteArray,
        readWindowMs: Int = 80,
        port: Int = PORT,
        routeFrames: Boolean = false,
        onWriteFlushed: () -> Unit = {}
    ): Boolean = synchronized(proxyLockFor(port)) {
        sendOneFrame(if (routeFrames) routeFrame(frame) else frame, readWindowMs, port, onWriteFlushed)
    }

    /**
     * Sends one request and retains both the raw response frame and the payload
     * that passed strict DUML response validation. The LAN diagnostic API uses
     * the raw frame to explain timeouts or routing/sequence mismatches without
     * silently discarding the evidence.
     */
    fun sendAndReceiveRaw(
        frame: ByteArray,
        readWindowMs: Int = 500,
        port: Int = PORT,
        autoDetectPort: Boolean = true,
        wireFrame: ByteArray = frame,
        routeFrames: Boolean = false,
        onWriteFlushed: () -> Unit = {}
    ): DumlRawExchange {
        val effectivePort = if (autoDetectPort && port == PORT) findWorkingPort() else port
        return synchronized(proxyLockFor(effectivePort)) {
            var socket: Socket? = null
            var failureStage = "connect"
            var writeCompleted = false
            try {
                val expectedFrame = if (routeFrames) routeFrame(frame) else frame
                val actualWire = if (routeFrames) {
                    if (wireFrame === frame) expectedFrame else routeFrame(wireFrame)
                } else {
                    wireFrame
                }
                socket = Socket()
                socket.connect(InetSocketAddress(HOST, effectivePort), CONNECT_TIMEOUT_MS)
                socket.tcpNoDelay = true

                failureStage = "write"
                socket.getOutputStream().apply { write(actualWire); flush() }
                writeCompleted = true
                failureStage = "read"
                onWriteFlushed()

                // The controller proxy may emit unsolicited telemetry before the
                // response to our request. Consume complete unrelated frames until
                // the strict validator finds the matching route/sequence/cmd or the
                // caller's overall read window expires.
                val result = readDumlStream(
                    input = socket.getInputStream(),
                    socket = socket,
                    deadlineNanos = System.nanoTime() +
                        readWindowMs.coerceAtLeast(1) * 1_000_000L,
                    maxFrames = Int.MAX_VALUE,
                    matcher = { response -> DumlBuilder.validateResponse(expectedFrame, response) }
                )
                return@synchronized DumlRawExchange(
                    matchedFrame = result.matchedFrame,
                    validatedPayload = result.matchedPayload,
                    lastCompleteUnmatchedFrame = result.lastCompleteUnmatchedFrame,
                    partialTail = result.partialTail,
                    writeCompleted = true
                )

            } catch (_: Exception) {
                return@synchronized DumlRawExchange(
                    matchedFrame = null,
                    validatedPayload = null,
                    lastCompleteUnmatchedFrame = null,
                    partialTail = null,
                    writeCompleted = writeCompleted,
                    failureStage = failureStage
                )
            } finally {
                try { socket?.close() } catch (_: IOException) {}
            }
        }
    }

    /**
     * Passively collects structurally valid DUML frames delivered to a fresh
     * connection by the selected localhost proxy. This does not require root,
     * but it only sees traffic the DJI broker publishes to this socket; it is
     * not a packet sniffer for other processes' private TCP streams.
     */
    fun captureFrames(
        durationMs: Int = 3_000,
        maxFrames: Int = 64,
        port: Int = PORT
    ): List<ByteArray> {
        require(durationMs in 100..10_000) { "invalid_duration_ms" }
        require(maxFrames in 1..128) { "invalid_max_frames" }

        return synchronized(proxyLockFor(port)) {
            val frames = ArrayList<ByteArray>(minOf(maxFrames, 64))
            var socket: Socket? = null
            try {
                socket = Socket()
                socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
                socket.tcpNoDelay = true
                val deadlineNanos = System.nanoTime() + durationMs * 1_000_000L
                frames.addAll(
                    readDumlStream(
                        input = socket.getInputStream(),
                        socket = socket,
                        deadlineNanos = deadlineNanos,
                        maxFrames = maxFrames,
                        matcher = null
                    ).completeFrames
                )
            } catch (_: Exception) {
                // Return any complete frames already captured before disconnect.
            } finally {
                try { socket?.close() } catch (_: IOException) {}
            }
            frames
        }
    }

    /**
     * Sends exact caller-provided bytes and returns the bounded raw byte stream
     * received on the same localhost socket. No DUML/wrapper assumptions are
     * made, allowing future protocol experiments without another APK rebuild.
     */
    fun exchangeWire(
        wire: ByteArray,
        durationMs: Int = 3_000,
        maxBytes: Int = 16_384,
        port: Int = PORT,
        onWriteFlushed: () -> Unit = {}
    ): WireExchangeResult {
        require(wire.isNotEmpty() && wire.size <= 4_096) { "invalid_wire_size" }
        require(durationMs in 100..10_000) { "invalid_duration_ms" }
        require(maxBytes in 1..65_536) { "invalid_max_bytes" }

        return synchronized(proxyLockFor(port)) {
            var socket: Socket? = null
            var failureStage = "connect"
            var writeCompleted = false
            try {
                socket = Socket()
                socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
                socket.tcpNoDelay = true
                failureStage = "write"
                socket.getOutputStream().apply {
                    write(wire)
                    flush()
                }
                writeCompleted = true
                failureStage = "read"
                onWriteFlushed()

                val deadlineNanos = System.nanoTime() + durationMs * 1_000_000L
                val readResult = readBoundedWire(
                    input = socket.getInputStream(),
                    maxBytes = maxBytes,
                    deadlineNanos = deadlineNanos,
                    setReadTimeout = { socket.soTimeout = it }
                )
                WireExchangeResult(
                    writeCompleted = true,
                    responseBytes = readResult.bytes,
                    failureStage = if (readResult.termination == WireReadTermination.IO_ERROR) "read" else null,
                    termination = readResult.termination
                )
            } catch (_: Exception) {
                WireExchangeResult(
                    writeCompleted = writeCompleted,
                    responseBytes = ByteArray(0),
                    failureStage = failureStage,
                    termination = WireReadTermination.IO_ERROR
                )
            } finally {
                try { socket?.close() } catch (_: IOException) {}
            }
        }
    }

    /**
     * Probes for the aircraft serial number.
     *
     * Strategy (most reliable first):
     * 1. Passive listen on the DUML proxy for telemetry matching the full
     *    1581XXXXXXXXXXX aircraft serial (16-22 chars). This is the real
     *    factory serial printed on the airframe.
     * 2. If no full serial appears, also accept the model-code pattern
     *    W[AM]xxx plus an optional variant suffix (WA341, WM265T, etc.).
     *    This form appears in 4G activation captures, but the full serial is
     *    preferred for display and any 4G payload that wants it.
     *
     * The probe is passive: no DUML command is sent. The controller's proxy
     * emits unsolicited status broadcasts containing the drone serial in
     * ASCII roughly once per second when the aircraft is linked and powered.
     *
     * The result is validated for 4G use: a WA/WM model code is accepted only
     * as a fallback, since the 4G payload format expects at least the model
     * code. Callers that need the full 1581... serial should check the length
     * of the returned string.
     *
     * @param timeoutMs how long to listen for broadcasts (default 1500ms)
     * @param port exact controller port when already known; null keeps discovery
     * @return the serial string (empty if nothing matched within the window)
     */
    fun probeSerial(timeoutMs: Int = 1500, port: Int? = null): String {
        return listenForSerial(timeoutMs, port)
    }

    // --- Serial detection: passive extraction + active query ---

    /** Serial-query targets: aircraft flight controller (3), remote radio (6). */
    private val serialQueryTargets = listOf(3, 6)
    /** Version/serial inquiry command IDs in the GENERAL (cmdSet 0) set. */
    private val serialQueryCmdIds = listOf(87, 1)
    private val serialQueryBuilder = DumlBuilder()

    /**
     * Passively listens for telemetry and extracts the aircraft serial,
     * reassembling 55 CC 30 75 length-prefixed chunks when present.
     */
    private fun listenForSerial(timeoutMs: Int, requestedPort: Int?): String {
        val port = requestedPort ?: findWorkingPort()
        return synchronized(proxyLockFor(port)) {
            var socket: Socket? = null
            try {
                socket = Socket()
                socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = 200

                val acc = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                val input = socket.getInputStream()
                val deadline = System.currentTimeMillis() + timeoutMs

                while (System.currentTimeMillis() < deadline && acc.size() < 524288) {
                    try {
                        val n = input.read(buf)
                        if (n > 0) {
                            acc.write(buf, 0, n)
                            val bytes = acc.toByteArray()
                            learnedRoutes.record(bytes)
                            val fromParser = SerialParser.extract(bytes, final = false)
                            if (fromParser.isNotEmpty()) return@synchronized fromParser
                        } else if (n < 0) break
                    } catch (_: IOException) { /* read timeout — keep trying */ }
                }
                val bytes = acc.toByteArray()
                val fromParser = SerialParser.extract(bytes, final = true)
                if (fromParser.isNotEmpty()) return@synchronized fromParser
                val fallback = extractSerialAdvanced(bytes)
                if (fallback.isNotEmpty()) return@synchronized fallback
            } catch (_: Exception) { /* connection failed */ }
            finally { try { socket?.close() } catch (_: IOException) {} }
            ""
        }
    }

    /**
     * Actively asks the aircraft (then the controller radio) for its serial by
     * sending a version/serial inquiry and reading the reply. Used when passive
     * telemetry does not surface the serial (the most common field failure).
     */
    fun probeSerialActive(perQueryMs: Int = 800, requestedPort: Int? = null): String {
        val port = requestedPort ?: findWorkingPort()
        for (dst in serialQueryTargets) {
            for (cmdId in serialQueryCmdIds) {
                val frame = serialQueryBuilder.buildFrame(
                    DumlFrame(sender = 42, cmdType = 0x40, cmdSet = 0, cmdId = cmdId, dst = dst, payload = ByteArray(0))
                )
                val raw = sendAndReadRaw(routeFrame(frame), perQueryMs, port)
                if (raw.isEmpty()) continue
                val fromFrame = parseQueryResponse(raw, cmdId)
                if (fromFrame.isNotEmpty()) return fromFrame
                val fromScan = extractSerialAdvanced(raw)
                if (fromScan.isNotEmpty()) return fromScan
            }
        }
        return ""
    }

    /** Writes a frame then reads whatever the proxy returns within the window. */
    private fun sendAndReadRaw(frame: ByteArray, windowMs: Int, port: Int): ByteArray = synchronized(proxyLockFor(port)) {
        var socket: Socket? = null
        return@synchronized try {
            socket = Socket()
            socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
            socket.tcpNoDelay = true
            socket.soTimeout = 120
            socket.getOutputStream().apply { write(frame); flush() }
            val input = socket.getInputStream()
            val acc = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            val deadline = System.currentTimeMillis() + windowMs
            while (System.currentTimeMillis() < deadline && acc.size() < 65536) {
                try {
                    val n = input.read(buf)
                    if (n > 0) {
                        acc.write(buf, 0, n)
                        learnedRoutes.record(acc.toByteArray())
                    } else if (n < 0) break
                } catch (_: IOException) { /* keep reading until the window closes */ }
            }
            acc.toByteArray()
        } catch (_: Exception) { ByteArray(0) }
        finally { try { socket?.close() } catch (_: IOException) {} }
    }

    /**
     * Parses DUML frames out of [data] and returns the serial from the first
     * frame whose cmdSet is 0 and cmdId equals [expectCmdId] — taking the
     * longest printable ASCII run (8–32 chars) in that frame's payload.
     */
    private fun parseQueryResponse(data: ByteArray, expectCmdId: Int): String =
        SerialParser.parseQueryResponse(data, expectCmdId)

    /**
     * Extracts a serial from raw bytes using our existing regex optimizations,
     * then after reassembling 55 CC 30 75 chunks.
     */
    private fun extractSerialAdvanced(data: ByteArray): String {
        extractAircraftIdentity(String(data, Charsets.ISO_8859_1))?.let { return it }
        val reassembled = SerialParser.reassembleChunks(data)
        if (reassembled.isNotEmpty()) {
            extractAircraftIdentity(String(reassembled, Charsets.ISO_8859_1))?.let { return it }
        }
        return ""
    }

    /**
     * Connects to the DUML proxy by scanning all known ports.
     * Caches the working port for subsequent calls.
     * Returns true if any port is reachable.
     */
    fun connect(): Boolean {
        for (p in SCAN_PORTS) {
            if (isReachable(p)) {
                discoveredPort = p
                return true
            }
        }
        discoveredPort = -1
        return false
    }

    /** Checks if the DUML proxy is reachable (controller is powered on). */
    fun isReachable(port: Int = PORT): Boolean {
        var socket: Socket? = null
        return try {
            socket = Socket()
            socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
            true
        } catch (_: Exception) { false }
        finally { try { socket?.close() } catch (_: IOException) {} }
    }

    /**
     * Read-only pre-check for the local wireless-link / 4G router endpoint.
     * Uses a real stream connection (matching `/duss/mb/0x205` relay) instead
     * of an always-successful datagram connect.
     */
    fun is4gEndpointReachable(): Boolean = isRouterReachable()

    /**
     * Listens for telemetry without sending anything and teaches the live
     * route table from every valid frame seen.
     */
    fun learnPassively(durationMs: Int = 1200) {
        if (durationMs <= 0) return
        if (listenTcpPassive(durationMs)) return
        try {
            LocalSocket(LocalSocket.SOCKET_DGRAM).use { socket ->
                connectRouter(socket, receive = true)
                val buf = ByteArray(8192)
                val deadline = System.currentTimeMillis() + durationMs
                while (System.currentTimeMillis() < deadline) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) break
                    val n = try {
                        socket.soTimeout = remaining.toInt().coerceAtLeast(1)
                        socket.inputStream.read(buf)
                    } catch (_: SocketTimeoutException) {
                        break
                    } catch (_: IOException) {
                        break
                    }
                    if (n <= 0) break
                    learnedRoutes.record(buf.copyOf(n))
                }
            }
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        }
    }

    /**
     * Short, lock-scoped passive reads from the local DUML proxy: teaches the
     * live route table without blocking active queries or frame sends.
     */
    fun listenContinuously(isActive: () -> Boolean) {
        while (isActive()) {
            val connected = listenTcpPassive(400)
            try {
                Thread.sleep(if (connected) 60 else 250)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    /**
     * Reads telemetry from the local TCP proxy for [timeoutMs] without sending
     * anything and teaches the live route table. Returns false when the proxy
     * could not be opened.
     */
    fun listenTcpPassive(timeoutMs: Int = 600, port: Int = 0): Boolean {
        val effectivePort = if (port > 0) port else findWorkingPort()
        return synchronized(proxyLockFor(effectivePort)) {
            listenTcpPassiveLocked(timeoutMs, effectivePort)
        }
    }

    private fun listenTcpPassiveLocked(timeoutMs: Int, effectivePort: Int): Boolean {
        var socket: Socket? = null
        return try {
            socket = Socket()
            socket.connect(InetSocketAddress(HOST, effectivePort), CONNECT_TIMEOUT_MS)
            socket.soTimeout = 200
            val input = socket.getInputStream()
            val buf = ByteArray(4096)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val n = try {
                    input.read(buf)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                if (n <= 0) break
                learnedRoutes.record(buf.copyOf(n))
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        } finally {
            try { socket?.close() } catch (_: IOException) {}
        }
    }

    /**
     * The wireless-link router accepts a connected stream for frame relay,
     * so this checks a real connection instead of an always-successful
     * datagram connect. A reachable router does not prove a cellular link
     * is active.
     */
    fun isRouterReachable(): Boolean {
        var socket: LocalSocket? = null
        return try {
            socket = LocalSocket(LocalSocket.SOCKET_STREAM)
            socket.connect(LocalSocketAddress(WLM_ABSTRACT, LocalSocketAddress.Namespace.ABSTRACT))
            true
        } catch (_: IOException) {
            false
        } catch (_: Throwable) {
            false
        } finally {
            try { socket?.close() } catch (_: IOException) {}
        }
    }

    internal fun queryRadio(
        frame: ByteArray,
        windowMs: Int,
        routing: FccRouting,
        port: Int = PORT
    ): ByteArray? {
        val outFrame = routeFrame(frame)
        if (routing.datagram) {
            val (_, data) = sendDatagram(outFrame, windowMs)
            DumlBuilder.findResponse(outFrame, data)?.let { return it }
        }
        return sendAndAwaitResponse(outFrame, windowMs, port)
    }

    /** Keep the legacy hold TCP-only. A wireless-only session needs actual routing evidence. */
    internal fun connectRadio(model: String, log: (String) -> Unit): Boolean =
        connect() || discoverFccRouting(model, log, wirelessOnly = true).wirelessOnly

    internal fun discoverFccRouting(
        model: String,
        log: (String) -> Unit,
        wirelessOnly: Boolean = false
    ): FccRouting {
        val builder = DumlBuilder()
        fun inquiry(dst: Int) = builder.buildFrame(DumlFrame(42, 64, 0, 0xb8, dst, EMPTY_BYTES))
        val requests = listOf(inquiry(3), inquiry(0))
        val wireless = FccRouting.Observations()
        try {
            discoverOverWlm(requests, wireless)?.let { reply ->
                log("Route table received over WLM")
                learnedRoutes.learnTable(reply)
                return wireless.result(model, viaWlm = true, reply)
            }
            log("WLM: no direct route reply")
        } catch (e: IOException) {
            log("WLM unavailable (${e.javaClass.simpleName})")
        } catch (_: SecurityException) {
            log("WLM restricted")
        } catch (_: RuntimeException) {
            log("WLM restricted")
        }
        val observed = wireless.result(model, viaWlm = true)
        if (wirelessOnly) return observed
        val tcp = FccRouting.Observations()
        for (dst in intArrayOf(3, 6, 0)) {
            val reply = sendAndAwaitResponse(routeFrame(inquiry(dst)), 1200, observations = tcp) ?: continue
            log("Route table received over TCP $discoveredPort from query to $dst")
            learnedRoutes.learnTable(reply)
            tcp.mergeFrom(wireless)
            return tcp.result(model, viaWlm = false, reply)
        }
        log("TCP $discoveredPort: no direct route reply")
        tcp.mergeFrom(wireless)
        return observed.preferStronger(tcp.result(model, viaWlm = false))
    }

    private fun connectRouter(socket: LocalSocket, receive: Boolean) {
        if (receive) {
            val name = "ofcc.discover.${android.os.Process.myPid()}.${System.nanoTime()}"
            socket.bind(LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT))
        }
        socket.connect(LocalSocketAddress(WLM_ABSTRACT, LocalSocketAddress.Namespace.ABSTRACT))
        socket.soTimeout = 150
    }

    /**
     * Route discovery over the wireless-link router. The router is a datagram
     * endpoint for discovery: bind a throwaway abstract name, connect, flush
     * each query on its own and read for up to 1200 ms with 150 ms idle slices.
     */
    private fun discoverOverWlm(
        requests: List<ByteArray>,
        observations: FccRouting.Observations
    ): ByteArray? {
        var socket: LocalSocket? = null
        try {
            socket = LocalSocket(LocalSocket.SOCKET_DGRAM)
            try {
                val name = "ofcc.discover.${android.os.Process.myPid()}.${System.nanoTime()}"
                socket.bind(LocalSocketAddress(name, LocalSocketAddress.Namespace.ABSTRACT))
            } catch (_: IOException) {
            } catch (_: RuntimeException) {
            }
            socket.connect(LocalSocketAddress(WLM_ABSTRACT, LocalSocketAddress.Namespace.ABSTRACT))
            socket.soTimeout = 150
            val out = socket.outputStream
            for (request in requests) {
                try {
                    out.write(routeFrame(request))
                    out.flush()
                } catch (_: IOException) {
                }
            }
            val input = socket.inputStream
            val acc = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            val deadline = System.currentTimeMillis() + DISCOVERY_WINDOW_MS
            while (System.currentTimeMillis() < deadline && acc.size() < 262144) {
                val n = try {
                    input.read(buf)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    continue
                }
                if (n < 0) break
                if (n == 0) continue
                acc.write(buf, 0, n)
                val bytes = acc.toByteArray()
                observations.record(bytes)
                learnedRoutes.record(bytes)
                scanRouteTable(bytes)?.let { return it }
            }
            return null
        } finally {
            try { socket?.close() } catch (_: IOException) {}
        }
    }

    /** Returns the route table payload if [data] contains a valid 0xB8 response with routes. */
    internal fun scanRouteTable(data: ByteArray): ByteArray? {
        var pos = 0
        while (pos + 13 <= data.size) {
            val length = DumlBuilder.validFrameLength(data, pos, requireVersion = false)
            if (length == 0) {
                pos++
                continue
            }
            val frame = data.copyOfRange(pos, pos + length)
            if (DumlBuilder.isRouteTableResponse(frame)) {
                val payload = frame.copyOfRange(11, length - 2)
                if (FccRouting.hasRoutes(payload)) return payload
            }
            pos += length
        }
        return null
    }

    internal fun writeCellular(frame: ByteArray): Boolean = sendDatagram(routeFrame(frame), 0).first

    /**
     * Writes one frame as an unbound datagram to the wireless-link router and
     * closes the socket. Used for the CE region restore block.
     */
    internal fun writeWlmDatagram(frame: ByteArray): Boolean = try {
        LocalSocket(LocalSocket.SOCKET_DGRAM).use { socket ->
            connectRouter(socket, receive = false)
            socket.outputStream.apply {
                write(routeFrame(frame))
                flush()
            }
            true
        }
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Opens the local DUML proxy, writes one frame and closes it. */
    internal fun writeTcpOnce(frame: ByteArray): Boolean {
        val port = findWorkingPort()
        return synchronized(proxyLockFor(port)) {
            try {
                Socket().use { socket ->
                    socket.tcpNoDelay = true
                    socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
                    socket.getOutputStream().apply {
                        write(routeFrame(frame))
                        flush()
                    }
                    true
                }
            } catch (_: IOException) {
                false
            }
        }
    }

    /**
     * Writes one frame over the wireless-link router. The router is a stream
     * endpoint: open a connection to its abstract name, write the frame and
     * close. Discovery, the link-mode probe and the CE restore use their own
     * datagram sockets; this is the frame relay path only.
     */
    private fun sendDatagram(frame: ByteArray, windowMs: Int): Pair<Boolean, ByteArray> {
        return try {
            LocalSocket(LocalSocket.SOCKET_STREAM).use { socket ->
                connectRouter(socket, receive = false)
                socket.outputStream.write(frame)
                true to if (windowMs > 0) receiveDatagrams(socket, listOf(frame), windowMs) else EMPTY_BYTES
            }
        } catch (_: IOException) {
            false to EMPTY_BYTES
        } catch (_: SecurityException) {
            false to EMPTY_BYTES
        }
    }

    /**
     * Applies the live learned route index to a target address that has no
     * index bits set (0..31) and fixes the frame CRC. An address that already
     * carries an index, or one with no learned route, is returned unchanged.
     */
    internal fun routeFrame(frame: ByteArray): ByteArray {
        if (frame.size >= 21 && frame[0] == 0x55.toByte() && frame[1] == 0xCC.toByte() &&
            frame[2] == 0x30.toByte() && frame[3] == 0x75.toByte()
        ) {
            val len = (frame[4].toInt() and 0xFF) or ((frame[5].toInt() and 0xFF) shl 8) or
                ((frame[6].toInt() and 0xFF) shl 16) or ((frame[7].toInt() and 0xFF) shl 24)
            if (len >= 13 && 8 + len <= frame.size) {
                val inner = frame.copyOfRange(8, 8 + len)
                val routed = routeInnerFrame(inner)
                if (routed === inner) return frame
                val out = frame.copyOf()
                System.arraycopy(routed, 0, out, 8, routed.size)
                return out
            }
        }
        return routeInnerFrame(frame)
    }

    private fun routeInnerFrame(frame: ByteArray): ByteArray {
        if (frame.size < 13) return frame
        val dst = frame[5].toInt() and 0xFF
        if ((dst and 0xE0) != 0) return frame
        val routed = learnedRoutes.destination(dst)
        if (routed == dst) return frame
        val out = frame.copyOf()
        out[5] = routed.toByte()
        val crc = DumlBuilder.crc16(out, 0, out.size - 2)
        out[out.size - 2] = (crc and 0xFF).toByte()
        out[out.size - 1] = ((crc shr 8) and 0xFF).toByte()
        return out
    }

    private fun receiveDatagrams(
        socket: LocalSocket,
        requests: List<ByteArray>,
        windowMs: Int,
        discovery: Boolean = false
    ): ByteArray {
        val data = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        val deadline = System.nanoTime() + windowMs * 1_000_000L
        while (data.size() < 65536) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) break
            val n = try {
                socket.soTimeout = (remaining / 1_000_000L).toInt().coerceAtLeast(1)
                socket.inputStream.read(buf)
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: IOException) {
                break
            }
            if (n <= 0) break
            data.write(buf, 0, n)
            val bytes = data.toByteArray()
            learnedRoutes.record(bytes)
            if (requests.any { DumlBuilder.findResponse(it, bytes, discovery) != null }) return bytes
        }
        return data.toByteArray()
    }

    // --- Internal helpers ---

    /**
     * Sends a single frame via TCP. Used for FCC, CE, LED, device info.
     * Drains a possible ACK so the proxy has time to process the frame. Some
     * profiles intentionally request no ACK, so success means that connect,
     * write and flush completed; it does not prove the aircraft changed state.
     */
    private fun sendOneFrame(
        frame: ByteArray,
        readWindowMs: Int,
        port: Int = PORT,
        onWriteFlushed: () -> Unit = {}
    ): Boolean {
        var socket: Socket? = null
        try {
            socket = Socket()
            socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
            socket.tcpNoDelay = true
            // Keep the ACK read timeout tight: the proxy always replies within
            // tens of milliseconds on a healthy link, and a long timeout only
            // slows down the apply without making it more reliable.
            socket.soTimeout = maxOf(readWindowMs.coerceAtMost(120), 20)

            socket.getOutputStream().apply { write(frame); flush() }
            onWriteFlushed()

            // Best-effort ACK drain. A timeout is not a write failure because
            // NO_ACK_NEEDED profiles legitimately return no response.
            try { socket.getInputStream().read(ByteArray(512)) } catch (_: IOException) {}
            return true
        } catch (_: Exception) { return false }
        finally { try { socket?.close() } catch (_: IOException) {} }
    }

    /**
     * Sends a single frame via TCP. Used for FCC, CE, LED, device info.
     * Waits for the ACK so the controller has time to process the frame, and
     * returns whatever was read so the caller can classify it.
     *
     * @param waitForAck false = a single short read (the fast apply path, same
     *   timing as before); true = keep reading until a matching response shows
     *   up or [readWindowMs] elapses (diagnostic path).
     * @return (write succeeded, bytes read back - possibly empty)
     */
    private fun sendOneFrameCapture(
        frame: ByteArray,
        readWindowMs: Int,
        port: Int = PORT,
        waitForAck: Boolean = false
    ): Pair<Boolean, ByteArray> {
        var socket: Socket? = null
        try {
            socket = Socket()
            socket.connect(InetSocketAddress(HOST, port), CONNECT_TIMEOUT_MS)
            socket.tcpNoDelay = true
            // Fast path: keep the ACK read timeout tight - the proxy replies
            // within tens of milliseconds on a healthy link, and a long timeout
            // only slows down the apply.
            socket.soTimeout = if (waitForAck) 60 else maxOf(readWindowMs.coerceAtMost(120), 20)

            socket.getOutputStream().apply { write(frame); flush() }

            val input = socket.getInputStream()
            if (!waitForAck) {
                // Fast path: one read into the shared buffer, then a right-sized
                // copy. The controller is resource-constrained and this runs 42
                // times per apply and every keepalive tick, so no per-frame
                // stream object is allocated here.
                val n = try { input.read(ackBuffer) } catch (_: IOException) { -1 }
                val data = if (n > 0) ackBuffer.copyOf(n) else EMPTY_BYTES
                if (data.isNotEmpty()) learnedRoutes.record(data)
                return true to data
            }
            val acc = ByteArrayOutputStream()
            val buf = ByteArray(2048)
            val deadline = System.currentTimeMillis() + readWindowMs
            while (System.currentTimeMillis() < deadline && acc.size() < 65536) {
                try {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        acc.write(buf, 0, n)
                        val bytes = acc.toByteArray()
                        learnedRoutes.record(bytes)
                        if (DumlBuilder.findResponse(frame, bytes) != null) break
                    }
                } catch (_: java.net.SocketTimeoutException) { /* read timeout - keep waiting */ }
                  catch (_: IOException) { break /* connection reset - stop reading */ }
            }
            return true to acc.toByteArray()
        } catch (_: IOException) { return false to EMPTY_BYTES }
          catch (_: RuntimeException) { return false to EMPTY_BYTES }
        finally { try { socket?.close() } catch (_: IOException) {} }
    }

    private fun byteAt(frame: ByteArray, i: Int): Int =
        if (i < frame.size) frame[i].toInt() and 0xFF else 0

    private val ackBuffer = ByteArray(2048)
    private val EMPTY_BYTES = ByteArray(0)

    /**
     * Sends a list of frames via Unix domain socket for 4G activation, then
     * waits for the matching response frame on the same socket.
     *
     * The send path is the same as the former fire-and-forget helper: ONE
     * abstract-namespace socket for the whole burst, write+flush per frame. After the last
     * frame, the socket is drained until [responseTimeoutMs] for a DUML frame
     * with the given cmd set/cmd id; its payload is returned for the caller
     * to interpret (e.g. 51:1A returns resp codes (3,3,3) = LTE not
     * available, (9,9,9) = invalid request). A timeout is not a send failure:
     * the DUSS router is not guaranteed to route the response back to this
     * mailbox, so `responsePayload == null` means "status unknown", never
     * "rejected".
     */
    data class UnixSendResult(
        val allWritten: Boolean,
        val responseCmdSet: Int,
        val responseCmdId: Int,
        val responsePayload: ByteArray?
    )

    fun sendFramesUnixAwaitResponse(
        frames: List<ByteArray>,
        expectedCmdSet: Int,
        expectedCmdId: Int,
        responseTimeoutMs: Int = 1500,
        interFrameDelayMs: Long = 10,
        onProgress: (Float) -> Unit = {}
    ): UnixSendResult {
        if (frames.isEmpty()) return UnixSendResult(false, 0, 0, null)

        var socket: LocalSocket? = null
        var allSuccess = true
        val total = frames.size
        var sent = 0

        try {
            socket = LocalSocket(LocalSocket.SOCKET_STREAM)
            socket.connect(LocalSocketAddress(WLM_ABSTRACT, LocalSocketAddress.Namespace.ABSTRACT))
            val out = socket.getOutputStream()

            frames.forEachIndexed { index, frame ->
                try {
                    out.apply { write(routeFrame(frame)); flush() }
                } catch (_: IOException) {
                    allSuccess = false
                }
                sent++
                onProgress(sent.toFloat() / total)
                if (interFrameDelayMs > 0 && index < frames.lastIndex) {
                    Thread.sleep(interFrameDelayMs)
                }
            }

            if (!allSuccess || responseTimeoutMs <= 0) {
                return UnixSendResult(allSuccess, 0, 0, null)
            }

            // Best-effort response readback on the same socket.
            var input: java.io.InputStream
            try {
                input = socket.getInputStream()
                socket.setSoTimeout(100)
            } catch (_: Exception) {
                // Cannot set up a bounded read — report "no response" honestly
                // instead of risking an indefinite block with the lease held.
                return UnixSendResult(true, 0, 0, null)
            }
            val deadline = System.nanoTime() + responseTimeoutMs * 1_000_000L
            val buf = ByteArray(2048)
            var pending = ByteArray(0)
            while (System.nanoTime() < deadline) {
                val n = try {
                    input.read(buf)
                } catch (_: SocketTimeoutException) {
                    // Short read timeout — re-check the deadline.
                    continue
                } catch (_: IOException) {
                    break
                }
                // EOF: peer closed — no response is coming, stop immediately.
                if (n <= 0) break
                val combined = ByteArray(pending.size + n)
                pending.copyInto(combined)
                buf.copyInto(combined, pending.size, 0, n)
                pending = combined

                var i = 0
                while (i + 4 <= pending.size) {
                    if (pending[i] != 0x55.toByte()) { i++; continue }
                    val frameLen = (pending[i + 1].toInt() and 0xFF) or
                        ((pending[i + 2].toInt() and 0x03) shl 8)
                    val headerValid = frameLen in 13..1023 &&
                        DumlBuilder.crc8(pending, i, 3) == (pending[i + 3].toInt() and 0xFF)
                    if (!headerValid) {
                        // False sync — skip one byte; a real frame may start at i+1.
                        i++
                        continue
                    }
                    if (i + frameLen > pending.size) break // wait for more bytes
                    val expectedCrc = DumlBuilder.crc16(pending, i, frameLen - 2)
                    val actualCrc = (pending[i + frameLen - 2].toInt() and 0xFF) or
                        ((pending[i + frameLen - 1].toInt() and 0xFF) shl 8)
                    if (expectedCrc != actualCrc) { i++; continue }
                    val cmdSet = pending[i + 9].toInt() and 0xFF
                    val cmdId = pending[i + 10].toInt() and 0xFF
                    if (cmdSet == expectedCmdSet && cmdId == expectedCmdId) {
                        val payload = pending.copyOfRange(i + 11, i + frameLen - 2)
                        return UnixSendResult(true, cmdSet, cmdId, payload)
                    }
                    i += frameLen
                }
                // Drop consumed prefix, keep a possible partial frame.
                if (i > 0) pending = pending.copyOfRange(i, pending.size)
                if (pending.size > PARTIAL_TAIL_LIMIT) {
                    pending = pending.copyOfRange(pending.size - PARTIAL_TAIL_LIMIT, pending.size)
                }
            }
            return UnixSendResult(true, 0, 0, null)
        } catch (_: Exception) {
            onProgress(1f)
            return UnixSendResult(false, 0, 0, null)
        } finally {
            try { socket?.close() } catch (_: IOException) {}
        }
    }

    /**
     * Incrementally parses structurally valid DUML frames until a match, EOF,
     * frame limit, or the shared deadline. Short socket timeouts only wake the
     * loop to re-check that deadline; they never terminate parsing by themselves.
     */
    private fun readDumlStream(
        input: java.io.InputStream,
        socket: Socket,
        deadlineNanos: Long,
        maxFrames: Int,
        matcher: ((ByteArray) -> ByteArray?)?
    ): DumlStreamResult {
        val completeFrames = ArrayList<ByteArray>(minOf(maxFrames, 64))
        var pending = ByteArray(0)
        var partialPrefix = ByteArray(0)
        var lastCompleteUnmatchedFrame: ByteArray? = null

        fun appendBounded(existing: ByteArray, bytes: ByteArray, length: Int = bytes.size): ByteArray {
            if (length <= 0) return existing
            val combined = ByteArray(existing.size + length)
            existing.copyInto(combined)
            bytes.copyInto(combined, existing.size, 0, length)
            return if (combined.size <= PARTIAL_TAIL_LIMIT) {
                combined
            } else {
                combined.copyOfRange(combined.size - PARTIAL_TAIL_LIMIT, combined.size)
            }
        }

        fun partialTail(): ByteArray? {
            val combined = appendBounded(partialPrefix, pending)
            return combined.takeIf { it.isNotEmpty() }
        }

        fun result(
            matchedFrame: ByteArray? = null,
            matchedPayload: ByteArray? = null
        ): DumlStreamResult = DumlStreamResult(
            completeFrames = completeFrames,
            matchedFrame = matchedFrame,
            matchedPayload = matchedPayload,
            lastCompleteUnmatchedFrame = lastCompleteUnmatchedFrame,
            partialTail = if (matchedFrame == null) partialTail() else null
        )

        fun consumePending(): DumlStreamResult? {
            while (pending.isNotEmpty()) {
                val magicIndex = pending.indexOfFirst { it == 0x55.toByte() }
                if (magicIndex < 0) {
                    partialPrefix = appendBounded(partialPrefix, pending)
                    pending = ByteArray(0)
                    return null
                }
                if (magicIndex > 0) {
                    partialPrefix = appendBounded(partialPrefix, pending, magicIndex)
                    pending = pending.copyOfRange(magicIndex, pending.size)
                }
                if (pending.size < 4) return null

                val totalLength = (pending[1].toInt() and 0xFF) or
                    ((pending[2].toInt() and 0x03) shl 8)
                val headerValid = totalLength in 13..1023 &&
                    DumlBuilder.crc8(pending, 0, 3) == (pending[3].toInt() and 0xFF)
                if (!headerValid) {
                    // Shift by one byte only. The remaining candidate may already
                    // contain the magic byte of the next real frame.
                    partialPrefix = appendBounded(partialPrefix, pending, 1)
                    pending = pending.copyOfRange(1, pending.size)
                    continue
                }
                if (pending.size < totalLength) return null

                val candidate = pending.copyOfRange(0, totalLength)
                val expectedCrc = DumlBuilder.crc16(candidate, 0, totalLength - 2)
                val actualCrc = (candidate[totalLength - 2].toInt() and 0xFF) or
                    ((candidate[totalLength - 1].toInt() and 0xFF) shl 8)
                if (expectedCrc != actualCrc) {
                    partialPrefix = appendBounded(partialPrefix, pending, 1)
                    pending = pending.copyOfRange(1, pending.size)
                    continue
                }

                pending = pending.copyOfRange(totalLength, pending.size)
                partialPrefix = ByteArray(0)
                learnedRoutes.record(candidate)
                if (matcher == null) {
                    completeFrames.add(candidate)
                    if (completeFrames.size >= maxFrames) return result()
                } else {
                    val payload = matcher(candidate)
                    if (payload != null) return result(candidate, payload)
                    lastCompleteUnmatchedFrame = candidate
                }
            }
            return null
        }

        val readBuffer = ByteArray(STREAM_READ_BUFFER_SIZE)
        while (true) {
            consumePending()?.let { return it }
            val remainingNanos = deadlineNanos - System.nanoTime()
            if (remainingNanos <= 0) return result()
            socket.soTimeout = ((remainingNanos + 999_999L) / 1_000_000L)
                .coerceAtMost(STREAM_READ_TIMEOUT_MS.toLong())
                .coerceAtLeast(1L)
                .toInt()
            val count = try {
                input.read(readBuffer)
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: IOException) {
                return result()
            }
            // EOF (or a non-progressing stream) is terminal, preventing the
            // passive capture loop from spinning until the deadline.
            if (count <= 0) return result()

            val combined = ByteArray(pending.size + count)
            pending.copyInto(combined)
            readBuffer.copyInto(combined, pending.size, 0, count)
            pending = combined
        }
    }

    companion object {
        /** Routes learned from received frames, shared by every transport instance. */
        internal val learnedRoutes = FccRouting.Observations()

        /** Process-wide per-port mutexes serialising local DUML proxy sockets. */
        private val proxyLocks = ConcurrentHashMap<Int, Any>()

        private const val HOST = "127.0.0.1"
        const val PORT = 40009       // Standard DUML proxy port (FCC, CE, device info)
        const val PORT_LED = 40007   // LED control port
        const val PORT_ALT_1 = 8901  // RC Pro 2 / RC Plus alternate port
        const val PORT_ALT_2 = 8902
        const val PORT_ALT_3 = 8903
        const val PORT_ALT_4 = 8904
        /** Local wireless-link router. */
        private const val WLM_ABSTRACT = "/duss/mb/0x205"

        /** Route-discovery read window. */
        private const val DISCOVERY_WINDOW_MS = 1200L

        /** TCP connect timeout for all socket opens to the DUML proxy. */
        private const val CONNECT_TIMEOUT_MS = 2000
        private const val STREAM_READ_TIMEOUT_MS = 250
        private const val STREAM_READ_BUFFER_SIZE = 4096
        private const val PARTIAL_TAIL_LIMIT = 4096
        private const val SERIAL_SCAN_BUFFER_LIMIT = 65_536
        private const val SERIAL_SCAN_OVERLAP = 4_096
        private val FULL_SERIAL_REGEX = Regex("(?<![0-9A-Z])1581[0-9A-Z]{12,18}(?![0-9A-Z])")
        private val RC2_SERIAL_SUFFIX_REGEX = Regex("(?<![0-9A-Z])FA[0-9A-Z]{14}(?![0-9A-Z])")
        private val MODEL_CODE_REGEX =
            Regex("(?<![0-9A-Z])W[AM][0-9]{3}[A-Z]?(?![0-9A-Z])")
        private val AIRCRAFT_PRODUCT_CODE_REGEX = Regex("^[A-Z][A-Z0-9]{1,15}$")
        private val CONTROLLER_PRODUCT_CODE_REGEX = Regex("^(RC|RM|GL)[A-Z0-9]*$")
        internal val AIRCRAFT_IDENTITY_PORTS = listOf(
            PORT,
            PORT_LED,
            PORT_ALT_1,
            PORT_ALT_2,
            PORT_ALT_3,
            PORT_ALT_4
        )

        /** Extracts the safest known identity forms from a binary telemetry window. */
        internal val CHUNK_MAGIC = byteArrayOf(0x55, 0xCC.toByte(), 0x30, 0x75)

        fun isValidSerial(serial: String?): Boolean {
            if (serial.isNullOrBlank()) return false
            if (serial.equals("unknown", ignoreCase = true)) return false
            if (serial.length < 8 || serial.length > 32) return false
            return serial.all { it.isLetterOrDigit() }
        }

        /**
         * A frame series counts as sent only if it was non-empty and every
         * single write succeeded. A partial send is a failed apply, not a
         * success — this stops the app from reporting success when the link
         * dropped partway through a multi-frame profile.
         */
        internal fun allFramesSucceeded(results: List<Boolean>): Boolean =
            results.isNotEmpty() && results.all { it }

        internal fun extractAircraftIdentity(buffer: CharSequence): String? {
            return FULL_SERIAL_REGEX.find(buffer)?.value
                ?: RC2_SERIAL_SUFFIX_REGEX.find(buffer)?.value
                ?: MODEL_CODE_REGEX.find(buffer)?.value
        }

        /**
         * Extracts the aircraft model from CRC-valid passive DUML frames.
         *
         * `00:82` carries the stable aircraft product code. `03:34` is the
         * aircraft user string shown by DJI Fly, so callers must retain the
         * model code as the primary identity instead of trusting the display
         * name alone.
         */
        internal fun extractAircraftModelIdentity(
            frames: Iterable<ByteArray>
        ): AircraftModelIdentity? {
            var modelCode = ""
            var modelName = ""

            frames.forEach { frame ->
                if (frame.size < 13) return@forEach
                val cmdSet = frame[9].toInt() and 0xFF
                val cmdId = frame[10].toInt() and 0xFF
                val payloadEnd = frame.size - 2

                when {
                    cmdSet == 0x00 && cmdId == 0x82 -> {
                        val end = (11 until payloadEnd)
                            .firstOrNull { frame[it].toInt() == 0 }
                            ?: payloadEnd
                        val payloadText = String(
                            frame,
                            11,
                            end - 11,
                            Charsets.US_ASCII
                        ).trim().uppercase()
                        if (
                            AIRCRAFT_PRODUCT_CODE_REGEX.matches(payloadText) &&
                            payloadText.any(Char::isDigit) &&
                            !CONTROLLER_PRODUCT_CODE_REGEX.matches(payloadText)
                        ) {
                            modelCode = payloadText
                        }
                    }

                    cmdSet == 0x03 && cmdId == 0x34 -> {
                        if (payloadEnd > 11) {
                            val payloadStart = if (frame[11].toInt() == 0) 12 else 11
                            if (payloadStart < payloadEnd) {
                                val end = (payloadStart until payloadEnd)
                                    .firstOrNull { frame[it].toInt() == 0 }
                                    ?: payloadEnd
                                val candidate = String(
                                    frame,
                                    payloadStart,
                                    end - payloadStart,
                                    Charsets.US_ASCII
                                ).trim()
                                if (
                                    candidate.length in 2..32 &&
                                    candidate.all { it.code in 0x20..0x7E }
                                ) {
                                    modelName = candidate
                                }
                            }
                        }
                    }
                }
            }

            if (modelName.isEmpty()) {
                modelName = AircraftModelCatalog.nameForCode(modelCode)
            }

            return if (modelCode.isEmpty() && modelName.isEmpty()) {
                null
            } else {
                AircraftModelIdentity(modelCode, modelName)
            }
        }
    }
}
