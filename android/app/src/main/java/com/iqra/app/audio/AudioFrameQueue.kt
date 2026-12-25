package com.iqra.app.audio

import java.util.ArrayDeque

/** إطار صوت ملتقط بترتيبه ووقته وعلم الكلام/السكوت من VAD. */
class AudioFrame(
  val seq: Long,
  val capturedAtNanos: Long,
  val samples: FloatArray,
  val speech: Boolean,
)

/**
 * طابور محدود بين قارئ المايك ودافع المحرك (1.0.69).
 *
 * الترتيب FIFO دائمًا. عند الامتلاء يطرد أقدم سكوت فقط؛ لو كله
 * كلام يرجع false للقارئ فينتظر (backpressure) بدل رمي كلام.
 * الدمج عند التراكم فقط وبحد عينات، بلا انتظار إضافي.
 */
class AudioFrameQueue(private val capacityFrames: Int) {
  private val lock = Object()
  private val frames = ArrayDeque<AudioFrame>(capacityFrames)

  var maxDepth: Int = 0
    private set
  var evictedSilenceFrames: Long = 0
    private set

  val depth: Int get() = synchronized(lock) { frames.size }

  /** true لو دخل، false لو مليان كله كلام وعلى القارئ الانتظار. */
  fun offer(frame: AudioFrame): Boolean = synchronized(lock) {
    if (frames.size >= capacityFrames) {
      val iterator = frames.iterator()
      var evicted = false
      while (iterator.hasNext()) {
        if (!iterator.next().speech) {
          iterator.remove()
          evictedSilenceFrames++
          evicted = true
          break
        }
      }
      if (!evicted) return false
    }
    frames.addLast(frame)
    if (frames.size > maxDepth) maxDepth = frames.size
    lock.notifyAll()
    true
  }

  /** ينتظر أول إطار، ثم يدمج الموجود فعلًا حتى حد العينات. */
  fun takeCoalesced(maxSamples: Int, timeoutMs: Long): List<AudioFrame> {
    synchronized(lock) {
      val deadline = System.currentTimeMillis() + timeoutMs
      while (frames.isEmpty()) {
        val left = deadline - System.currentTimeMillis()
        if (left <= 0) return emptyList()
        lock.wait(left)
      }
      val out = ArrayList<AudioFrame>()
      var samples = 0
      while (frames.isNotEmpty()) {
        val next = frames.peekFirst() ?: break
        if (out.isNotEmpty() && samples + next.samples.size > maxSamples) break
        out.add(frames.removeFirst())
        samples += next.samples.size
        if (samples >= maxSamples) break
      }
      lock.notifyAll()
      return out
    }
  }

  fun clear() {
    synchronized(lock) {
      frames.clear()
      lock.notifyAll()
    }
  }

  fun wake() {
    synchronized(lock) { lock.notifyAll() }
  }
}
