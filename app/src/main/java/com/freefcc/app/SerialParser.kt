package com.freefcc.app

import java.io.ByteArrayOutputStream

/**
 * Pure serial parsing, kept free of sockets so it can be unit-tested.
 *
 * The proxy stream is binary: a printed serial is frequently followed by a
 * checksum byte that happens to be alphanumeric, so a single regex match may
 * carry extra trailing characters. Occurrences are therefore collected over
 * the whole listen window and resolved by agreement between them.
 */
internal object SerialParser {
    /** The printed aircraft serial pattern (starts 1581, 16–22 chars). */
    private val SERIAL_REGEX = Regex("1581[0-9A-Z]{12,18}")
    /** Marker for length-prefixed telemetry chunks: 55 CC 30 75. */
    private val CHUNK_MAGIC = byteArrayOf(0x55, 0xCC.toByte(), 0x30, 0x75)
    private const val MIN_SERIAL_LEN = 14

    /** One regex hit; [terminated] means a non-alphanumeric byte follows it. */
    data class Candidate(val value: String, val terminated: Boolean)

    /**
     * Returns the serial found in [data], or "". With [final] false, answers
     * only once unambiguous (two identical boundary-terminated hits) so the
     * caller can stop early; with [final] true, picks the best candidate.
     */
    fun extract(data: ByteArray, final: Boolean): String {
        val candidates = findCandidates(data)
        return if (final) resolve(candidates) else resolveEarly(candidates)
    }

    /** All serial-looking hits; chunk-reassembled data is preferred when it has any. */
    fun findCandidates(data: ByteArray): List<Candidate> {
        val reassembled = reassembleChunks(data)
        if (reassembled.isNotEmpty()) {
            val fromChunks = scan(reassembled)
            if (fromChunks.isNotEmpty()) return fromChunks
        }
        return scan(data)
    }

    private fun scan(data: ByteArray): List<Candidate> {
        val text = String(data, Charsets.ISO_8859_1)
        return SERIAL_REGEX.findAll(text).map { m ->
            val next = m.range.last + 1
            Candidate(m.value, next < text.length && !isAsciiAlnum(text[next]))
        }.toList()
    }

    private fun isAsciiAlnum(c: Char) = c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z'

    /** Unambiguous already: the same boundary-terminated value seen twice. */
    fun resolveEarly(candidates: List<Candidate>): String =
        candidates.filter { it.terminated }
            .groupingBy { it.value }.eachCount()
            .filterValues { it >= 2 }
            .maxByOrNull { it.value }?.key ?: ""

    /** Picks the best serial from every occurrence seen. */
    fun resolve(candidates: List<Candidate>): String {
        if (candidates.isEmpty()) return ""
        // A hit may carry a trailing checksum byte that is alphanumeric, so a
        // boundary after it proves nothing on its own. Group hits by their
        // 14-char stem (a different stem is noise), prefer the stem seen most
        // often (boundary-terminated hits break ties), then keep the longest
        // prefix that every occurrence in that group agrees on.
        val byStem = candidates.groupBy { it.value.take(MIN_SERIAL_LEN) }
        val group = byStem.values.maxWithOrNull(
            compareBy<List<Candidate>> { it.size }.thenBy { g -> g.count { it.terminated } }
        )!!
        var prefix = group[0].value
        for (c in group) prefix = prefix.commonPrefixWith(c.value)
        return prefix
    }

    /**
     * A version-inquiry reply run is accepted only if it looks like a DJI
     * serial: starts with 1581, or 14–20 uppercase alphanumerics with at
     * least 4 digits and 2 letters.
     */
    fun looksLikeSerial(s: String): Boolean {
        if (!DumlTransport.isValidSerial(s)) return false
        if (s.startsWith("1581")) return true
        if (s.length !in 14..20) return false
        if (!s.all { it in '0'..'9' || it in 'A'..'Z' }) return false
        return s.count { it in '0'..'9' } >= 4 && s.count { it in 'A'..'Z' } >= 2
    }

    /**
     * Parses DUML frames out of [data] and returns the serial from the first
     * frame whose cmdSet is 0 and cmdId equals [expectCmdId]; printable runs
     * (8–32 chars) in its payload are accepted only if they look like a serial.
     */
    fun parseQueryResponse(data: ByteArray, expectCmdId: Int): String {
        var i = 0
        while (i < data.size) {
            if (data[i] != 0x55.toByte()) { i++; continue }
            if (i + 13 > data.size) break
            val len = (data[i + 1].toInt() and 0xFF) or ((data[i + 2].toInt() and 0x03) shl 8)
            if (len < 13 || i + len > data.size) { i++; continue }
            val cmdSet = data[i + 9].toInt() and 0xFF
            val cmdId = data[i + 10].toInt() and 0xFF
            if (cmdSet == 0 && cmdId == expectCmdId) {
                val payload = data.copyOfRange(i + 11, i + len - 2)
                val runs = printableRuns(payload, 8, 32).filter { looksLikeSerial(it) }
                val best = runs.firstOrNull { it.startsWith("1581") } ?: runs.firstOrNull()
                if (best != null) return best
            }
            i += len
        }
        return ""
    }

    /** Reassembles 55 CC 30 75 [len:u32 LE] [payload] chunks into one buffer. */
    fun reassembleChunks(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var i = indexOf(data, CHUNK_MAGIC, 0)
        while (i in 0..(data.size - 8)) {
            val len = (data[i + 4].toInt() and 0xFF) or ((data[i + 5].toInt() and 0xFF) shl 8) or
                      ((data[i + 6].toInt() and 0xFF) shl 16) or ((data[i + 7].toInt() and 0xFF) shl 24)
            val start = i + 8
            val end = if (len in 1..data.size && start + len <= data.size) start + len else start
            if (end > start) out.write(data, start, end - start)
            i = indexOf(data, CHUNK_MAGIC, maxOf(end, i + 9))
        }
        return out.toByteArray()
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return -1
        var i = maxOf(from, 0)
        val last = haystack.size - needle.size
        while (i <= last) {
            var j = 0
            while (j < needle.size && haystack[i + j] == needle[j]) j++
            if (j == needle.size) return i
            i++
        }
        return -1
    }

    private fun printableRuns(data: ByteArray, min: Int, max: Int): List<String> {
        val runs = ArrayList<String>()
        val sb = StringBuilder()
        fun flush() { if (sb.length in min..max) runs.add(sb.toString()); sb.setLength(0) }
        for (b in data) {
            val c = b.toInt() and 0xFF
            if (c in 33..126) sb.append(c.toChar()) else flush()
        }
        flush()
        return runs
    }
}
