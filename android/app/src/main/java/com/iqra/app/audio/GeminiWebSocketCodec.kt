package com.iqra.app.audio

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * عميل WebSocket صغير RFC 6455 لمحرك Gemini، بلا مكتبة جديدة
 * تثقّل التطبيق على التليفونات الضعيفة. منطق نقي بلا أندرويد
 * عشان يتختبر لوحده: ترميز إطارات العميل المقنّعة، وفك إطارات
 * الخادم مع التجميع (fragmentation) والبينج/بونج والقفل.
 */
object GeminiWebSocketCodec {
  const val OP_CONTINUATION = 0x0
  const val OP_TEXT = 0x1
  const val OP_BINARY = 0x2
  const val OP_CLOSE = 0x8
  const val OP_PING = 0x9
  const val OP_PONG = 0xA

  private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
  const val MAX_MESSAGE_BYTES = 1_048_576

  private val random = SecureRandom()

  fun newClientKey(): String {
    val bytes = ByteArray(16).also { random.nextBytes(it) }
    return base64Encode(bytes)
  }

  /** التحقق من Sec-WebSocket-Accept بتاع الخادم في المصافحة. */
  fun expectedAccept(clientKey: String): String {
    val digest = MessageDigest.getInstance("SHA-1")
      .digest((clientKey + WS_GUID).toByteArray(Charsets.US_ASCII))
    return base64Encode(digest)
  }

  /** إطار عميل واحد مقنّع زي ما RFC 6455 بيفرض على العميل. */
  fun encodeFrame(opcode: Int, payload: ByteArray): ByteArray {
    val mask = ByteArray(4).also { random.nextBytes(it) }
    val out = ByteArrayOutputStream(payload.size + 14)
    out.write(0x80 or opcode)
    when {
      payload.size < 126 -> out.write(0x80 or payload.size)
      payload.size <= 0xFFFF -> {
        out.write(0x80 or 126)
        out.write(payload.size ushr 8)
        out.write(payload.size)
      }
      else -> {
        out.write(0x80 or 127)
        var size = payload.size.toLong()
        val lengthBytes = ByteArray(8)
        for (i in 7 downTo 0) {
          lengthBytes[i] = (size and 0xFF).toByte()
          size = size ushr 8
        }
        out.write(lengthBytes)
      }
    }
    out.write(mask)
    for (i in payload.indices) {
      out.write(payload[i].toInt() xor mask[i % 4].toInt())
    }
    return out.toByteArray()
  }

  fun encodeText(text: String): ByteArray =
    encodeFrame(OP_TEXT, text.toByteArray(Charsets.UTF_8))

  // Base64 يدوي: java.util.Base64 مش متاح قبل أندرويد ٨
  // والتطبيق بيشتغل من أندرويد ٧.
  private const val B64 =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

  fun base64Encode(data: ByteArray): String {
    val out = StringBuilder((data.size + 2) / 3 * 4)
    var i = 0
    while (i + 3 <= data.size) {
      val n = (data[i].toInt() and 0xFF shl 16) or
        (data[i + 1].toInt() and 0xFF shl 8) or
        (data[i + 2].toInt() and 0xFF)
      out.append(B64[n ushr 18 and 63]).append(B64[n ushr 12 and 63])
        .append(B64[n ushr 6 and 63]).append(B64[n and 63])
      i += 3
    }
    when (data.size - i) {
      1 -> {
        val n = data[i].toInt() and 0xFF shl 16
        out.append(B64[n ushr 18 and 63]).append(B64[n ushr 12 and 63])
          .append("==")
      }
      2 -> {
        val n = (data[i].toInt() and 0xFF shl 16) or
          (data[i + 1].toInt() and 0xFF shl 8)
        out.append(B64[n ushr 18 and 63]).append(B64[n ushr 12 and 63])
          .append(B64[n ushr 6 and 63]).append('=')
      }
    }
    return out.toString()
  }
}

/** حدث واحد من فك إطارات الخادم. */
sealed interface GeminiWsEvent {
  data class Text(val text: String) : GeminiWsEvent
  data class Ping(val payload: ByteArray) : GeminiWsEvent
  data class Pong(val payload: ByteArray) : GeminiWsEvent
  data class Close(val code: Int, val reason: String) : GeminiWsEvent
}

/**
 * مفكك تدفقي: بياخد بايتات زي ما توصل من السوكت ويرجع أحداث
 * كاملة بس. رسالة أكبر من الحد أو إطار بايظ = استثناء،
 * والمستدعي يقفل الاتصال ويرجع للمحركات المحلية بصمت.
 */
class GeminiWsDecoder {
  private var buffer = ByteArray(0)
  private var fragmentOpcode = -1
  private val fragmentData = ByteArrayOutputStream()

  fun feed(chunk: ByteArray, length: Int): List<GeminiWsEvent> {
    if (length <= 0) return emptyList()
    buffer += chunk.copyOf(length)
    val events = mutableListOf<GeminiWsEvent>()
    while (true) {
      val frame = tryParseFrame() ?: break
      val (fin, opcode, payload) = frame
      when (opcode) {
        GeminiWebSocketCodec.OP_PING ->
          events += GeminiWsEvent.Ping(payload)
        GeminiWebSocketCodec.OP_PONG ->
          events += GeminiWsEvent.Pong(payload)
        GeminiWebSocketCodec.OP_CLOSE -> {
          val code = if (payload.size >= 2) {
            ((payload[0].toInt() and 0xFF) shl 8) or
              (payload[1].toInt() and 0xFF)
          } else {
            1005
          }
          val reason = if (payload.size > 2) {
            String(payload, 2, payload.size - 2, Charsets.UTF_8)
          } else {
            ""
          }
          events += GeminiWsEvent.Close(code, reason)
        }
        GeminiWebSocketCodec.OP_TEXT,
        GeminiWebSocketCodec.OP_BINARY,
        -> {
          check(fragmentOpcode == -1) { "new message inside fragment" }
          if (fin) {
            events += GeminiWsEvent.Text(String(payload, Charsets.UTF_8))
          } else {
            fragmentOpcode = opcode
            fragmentData.reset()
            fragmentData.write(payload)
          }
        }
        GeminiWebSocketCodec.OP_CONTINUATION -> {
          check(fragmentOpcode != -1) { "continuation without start" }
          fragmentData.write(payload)
          check(
            fragmentData.size() <= GeminiWebSocketCodec.MAX_MESSAGE_BYTES,
          ) { "message too large" }
          if (fin) {
            events += GeminiWsEvent.Text(
              String(fragmentData.toByteArray(), Charsets.UTF_8),
            )
            fragmentOpcode = -1
            fragmentData.reset()
          }
        }
        else -> error("unknown websocket opcode $opcode")
      }
    }
    return events
  }

  private data class Frame(
    val fin: Boolean,
    val opcode: Int,
    val payload: ByteArray,
  )

  private fun tryParseFrame(): Frame? {
    if (buffer.size < 2) return null
    val b0 = buffer[0].toInt() and 0xFF
    val b1 = buffer[1].toInt() and 0xFF
    val fin = b0 and 0x80 != 0
    val opcode = b0 and 0x0F
    val masked = b1 and 0x80 != 0
    var length = (b1 and 0x7F).toLong()
    var offset = 2
    when (length) {
      126L -> {
        if (buffer.size < offset + 2) return null
        length = ((buffer[offset].toInt() and 0xFF) shl 8 or
          (buffer[offset + 1].toInt() and 0xFF)).toLong()
        offset += 2
      }
      127L -> {
        if (buffer.size < offset + 8) return null
        length = 0
        for (i in 0 until 8) {
          length = (length shl 8) or (buffer[offset + i].toLong() and 0xFF)
        }
        offset += 8
      }
    }
    check(length in 0..GeminiWebSocketCodec.MAX_MESSAGE_BYTES) {
      "frame too large"
    }
    val mask = if (masked) {
      if (buffer.size < offset + 4) return null
      buffer.copyOfRange(offset, offset + 4).also { offset += 4 }
    } else {
      null
    }
    if (buffer.size < offset + length) return null
    val payload = buffer.copyOfRange(offset, offset + length.toInt())
    if (mask != null) {
      for (i in payload.indices) {
        payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
      }
    }
    buffer = buffer.copyOfRange(offset + length.toInt(), buffer.size)
    return Frame(fin, opcode, payload)
  }
}
