package com.openschedule.plugin.hotwater

import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone

/**
 * 慧生活 798 服务器时钟校准（基于 HTTP 响应 `Date` 头）。
 *
 * 3.1.10+ 登录签名采用 30 秒时间桶，设备时钟偏差过大会导致验签失败；
 * 获取图形验证码 / 发送短信验证码时的响应 `Date` 头即可将时钟校准到秒级。
 */
internal object HotWaterServerClock {

    @Volatile
    private var offsetMs: Long = 0L

    @Volatile
    private var synced: Boolean = false

    val isSynced: Boolean get() = synced

    val nowMs: Long get() = System.currentTimeMillis() + offsetMs

    fun syncFromDateHeader(rawDate: String?, localNowMs: Long = System.currentTimeMillis()): Boolean {
        val text = rawDate?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val serverMs = parseHttpDateMs(text) ?: return false
        offsetMs = serverMs - localNowMs
        synced = true
        return true
    }

    internal fun parseHttpDateMs(rawDate: String): Long? {
        runCatching {
            return ZonedDateTime.parse(rawDate, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
        }
        return runCatching {
            SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }.parse(rawDate)?.time
        }.getOrNull()
    }

    internal fun resetForTest() {
        offsetMs = 0L
        synced = false
    }
}

/**
 * 慧生活 798 3.1.10+ 短信登录签名（keyed BLAKE3）。
 *
 * `POST /api/v1/acc/login?sign=<32位小写hex>`：
 * - `bucket  = (serverNowMs / 30000) * 30`（单位：秒）
 * - `payload = "authCode=" + smsCode + "&un=" + phone`
 * - `key     = "Ys3yx=j7" + 8位bucket + 手机号中间8位 + 路径token("acclogin")`（32 字节 UTF-8）
 * - `sign    = hex(keyedBlake3(key, payload)).substring(0, 32)`
 */
internal object HotWaterLoginSigner {

    private const val WINDOW_MS = 30_000L
    private const val KEY_PREFIX = "Ys3yx=j7"
    private const val LOGIN_PATH = "/api/v1/acc/login"

    fun windowValue(nowMs: Long): Long = (nowMs / WINDOW_MS) * 30L

    fun pathToken(path: String = LOGIN_PATH): String {
        val clean = path.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
        val padded = clean.padStart(8, '0')
        return padded.substring(padded.length - 8)
    }

    private fun pad8TakeLast8(value: String): String {
        val padded = value.padStart(8, '0')
        return padded.substring(padded.length - 8)
    }

    private fun middle8(value: String): String {
        val start = ((value.length - 8) / 2).coerceIn(0, value.length)
        val end = (start + 8).coerceIn(0, value.length)
        return value.substring(start, end)
    }

    fun sign(
        phone: String,
        smsCode: String,
        nowMs: Long = HotWaterServerClock.nowMs,
    ): String {
        val bucket = windowValue(nowMs)
        val payload = "authCode=$smsCode&un=$phone"
        val key = "$KEY_PREFIX${pad8TakeLast8(bucket.toString())}${middle8(phone)}${pathToken()}"
        return Blake3Keyed.keyedHashHex(
            key = key.toByteArray(StandardCharsets.UTF_8),
            input = payload.toByteArray(StandardCharsets.UTF_8),
        ).substring(0, 32)
    }
}

/**
 * 纯 Kotlin 实现的 BLAKE3 keyed-hash（无第三方依赖，完整 chunk 树）。
 */
internal object Blake3Keyed {

    private const val CHUNK_START = 1
    private const val CHUNK_END = 2
    private const val PARENT = 4
    private const val ROOT = 8
    private const val KEYED_HASH = 16

    private val IV = intArrayOf(
        0x6a09e667,
        0xbb67ae85.toInt(),
        0x3c6ef372,
        0xa54ff53a.toInt(),
        0x510e527f,
        0x9b05688c.toInt(),
        0x1f83d9ab,
        0x5be0cd19,
    )

    private val PERMUTATION = intArrayOf(
        2, 6, 3, 10, 7, 0, 4, 13, 1, 11, 12, 5, 9, 14, 15, 8,
    )

    private class Output(
        val cv: IntArray,
        val block: IntArray,
        val counter: Long,
        val blockLength: Int,
        val flags: Int,
    ) {
        fun chaining(): IntArray = compress(cv, block, counter, blockLength, flags).copyOf(8)

        fun root(): ByteArray {
            val words = compress(cv, block, 0L, blockLength, flags or ROOT)
            return ByteArray(32) { idx ->
                ((words[idx / 4] ushr (8 * (idx % 4))) and 0xff).toByte()
            }
        }
    }

    fun keyedHash(key: ByteArray, input: ByteArray): ByteArray {
        require(key.size == 32) { "BLAKE3 keyed 模式要求 32 字节 key，实际为 ${key.size}" }
        val keyWords = words(key, 0, 32).copyOf(8)
        val chunks = if (input.isEmpty()) 1 else (input.size + 1023) / 1024

        fun subtree(first: Int, count: Int): Output {
            if (count == 1) {
                val offset = first * 1024
                val length = (input.size - offset).coerceAtMost(1024).coerceAtLeast(0)
                val blocks = if (length == 0) 1 else (length + 63) / 64
                var cv = keyWords
                for (index in 0 until blocks) {
                    val blockLength = (length - index * 64).coerceIn(0, 64)
                    val flags = KEYED_HASH or
                        (if (index == 0) CHUNK_START else 0) or
                        (if (index == blocks - 1) CHUNK_END else 0)
                    val out = Output(
                        cv = cv,
                        block = words(input, offset + index * 64, blockLength),
                        counter = first.toLong(),
                        blockLength = blockLength,
                        flags = flags,
                    )
                    if (index == blocks - 1) return out
                    cv = out.chaining()
                }
                error("BLAKE3 chunk assembly failed")
            }
            val leftCount = highestOneBit(count - 1)
            val leftCv = subtree(first, leftCount).chaining()
            val rightCv = subtree(first + leftCount, count - leftCount).chaining()
            val combined = IntArray(16)
            System.arraycopy(leftCv, 0, combined, 0, 8)
            System.arraycopy(rightCv, 0, combined, 8, 8)
            return Output(
                cv = keyWords,
                block = combined,
                counter = 0L,
                blockLength = 64,
                flags = KEYED_HASH or PARENT,
            )
        }

        return subtree(0, chunks).root()
    }

    fun keyedHashHex(key: ByteArray, input: ByteArray): String {
        val bytes = keyedHash(key, input)
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0f])
        }
        return sb.toString()
    }

    private fun highestOneBit(value: Int): Int {
        var result = 1
        while ((result shl 1) <= value) {
            result = result shl 1
        }
        return result
    }

    private fun words(bytes: ByteArray, offset: Int, length: Int): IntArray {
        val result = IntArray(16)
        val safeLen = length.coerceIn(0, 64)
        for (index in 0 until safeLen) {
            val pos = offset + index
            if (pos >= bytes.size) break
            result[index / 4] = result[index / 4] or ((bytes[pos].toInt() and 0xff) shl (8 * (index % 4)))
        }
        return result
    }

    private fun compress(
        cv: IntArray,
        block: IntArray,
        counter: Long,
        length: Int,
        flags: Int,
    ): IntArray {
        val state = IntArray(16)
        System.arraycopy(cv, 0, state, 0, 8)
        state[8] = IV[0]
        state[9] = IV[1]
        state[10] = IV[2]
        state[11] = IV[3]
        state[12] = counter.toInt()
        state[13] = (counter ushr 32).toInt()
        state[14] = length
        state[15] = flags

        var message = block.copyOf()

        fun mix(a: Int, b: Int, c: Int, d: Int, x: Int, y: Int) {
            state[a] = state[a] + state[b] + x
            state[d] = Integer.rotateRight(state[d] xor state[a], 16)
            state[c] = state[c] + state[d]
            state[b] = Integer.rotateRight(state[b] xor state[c], 12)
            state[a] = state[a] + state[b] + y
            state[d] = Integer.rotateRight(state[d] xor state[a], 8)
            state[c] = state[c] + state[d]
            state[b] = Integer.rotateRight(state[b] xor state[c], 7)
        }

        for (round in 0 until 7) {
            mix(0, 4, 8, 12, message[0], message[1])
            mix(1, 5, 9, 13, message[2], message[3])
            mix(2, 6, 10, 14, message[4], message[5])
            mix(3, 7, 11, 15, message[6], message[7])
            mix(0, 5, 10, 15, message[8], message[9])
            mix(1, 6, 11, 12, message[10], message[11])
            mix(2, 7, 8, 13, message[12], message[13])
            mix(3, 4, 9, 14, message[14], message[15])
            if (round < 6) {
                val next = IntArray(16) { i -> message[PERMUTATION[i]] }
                message = next
            }
        }

        return IntArray(16) { idx ->
            if (idx < 8) state[idx] xor state[idx + 8] else state[idx] xor cv[idx - 8]
        }
    }
}
