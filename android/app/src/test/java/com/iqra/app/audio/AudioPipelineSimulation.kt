package com.iqra.app.audio

import kotlin.math.PI
import kotlin.math.sin

/**
 * محاكاة يدوية لخط الصوت في 1.0.69، بنفس أسلوب محاكاة البوابة:
 * main بلا JUnit، وتتجمع مع testReleaseUnitTest.
 */
object AudioPipelineSimulation {
  private var checks = 0

  private fun check(condition: Boolean, name: String) {
    checks++
    check(condition) { "FAILED: $name" }
  }

  private fun frame(amplitude: Double, freq: Double = 180.0): ShortArray =
    ShortArray(800) { i ->
      (amplitude * 32767 * sin(2 * PI * freq * i / 16000.0)).toInt()
        .toShort()
    }

  private fun silence(): ShortArray = ShortArray(800)

  @JvmStatic
  fun main(args: Array<String>) {
    // VAD: إحماء يدفع الكل، وقفة ثانية تعدي، وقلب سكوت طويل يتحذف
    val vad = VoiceActivityDetector()
    repeat(VoiceActivityDetector.WARMUP_FRAMES) {
      check(
        vad.accept(silence(), 800) ==
          VoiceActivityDetector.Decision.PUSH,
        "warmup pushes silence",
      )
    }
    check(
      vad.accept(frame(0.08), 800) ==
        VoiceActivityDetector.Decision.PUSH,
      "speech pushes",
    )
    repeat(20) {
      check(
        vad.accept(silence(), 800) ==
          VoiceActivityDetector.Decision.PUSH,
        "one second pause passes in hangover",
      )
    }
    var dropped = 0
    repeat(30) {
      if (vad.accept(silence(), 800) ==
        VoiceActivityDetector.Decision.DROP_SILENCE
      ) {
        dropped++
      }
    }
    check(dropped > 0, "long silence heart drops")
    check(
      vad.accept(frame(0.02), 800) ==
        VoiceActivityDetector.Decision.PUSH_PREROLL_THEN_CURRENT,
      "speech after long silence pushes preroll first",
    )
    // مد/غنة واطي مستمر يفضل مفتوحًا
    repeat(40) {
      check(
        vad.accept(frame(0.012, 140.0), 800) ==
          VoiceActivityDetector.Decision.PUSH,
        "continuous low voiced sound stays open",
      )
    }
    // reset بعد كتم: إحماء استئناف يدفع الكل
    vad.reset(resumeWarmup = true)
    repeat(VoiceActivityDetector.RESUME_WARMUP_FRAMES) {
      check(
        vad.accept(silence(), 800) ==
          VoiceActivityDetector.Decision.PUSH,
        "resume warmup pushes",
      )
    }

    // طابور: FIFO وطرد أقدم سكوت لا كلام ودمج بحد عينات
    val queue = AudioFrameQueue(3)
    fun audioFrame(seq: Long, speech: Boolean) =
      AudioFrame(seq, seq * 1_000_000L, FloatArray(800), speech)
    check(queue.offer(audioFrame(1, true)), "queue offer speech 1")
    check(queue.offer(audioFrame(2, false)), "queue offer silence")
    check(queue.offer(audioFrame(3, true)), "queue offer speech 3")
    check(queue.offer(audioFrame(4, true)), "full queue evicts silence")
    check(queue.evictedSilenceFrames == 1L, "evicted silence counted")
    val batch = queue.takeCoalesced(2400, 10)
    check(batch.map { it.seq } == listOf(1L, 3L, 4L), "FIFO order kept")
    val fullSpeech = AudioFrameQueue(2)
    check(fullSpeech.offer(audioFrame(1, true)), "full speech 1")
    check(fullSpeech.offer(audioFrame(2, true)), "full speech 2")
    check(!fullSpeech.offer(audioFrame(3, true)), "all speech backpressure")
    check(
      fullSpeech.takeCoalesced(800, 10).map { it.seq } == listOf(1L),
      "coalesce sample limit",
    )

    // MicGain holdGain: الكسب ما يهبطش أثناء سكوت محذوف
    val held = MicGain()
    repeat(20) { held.process(frame(0.01), 800) }
    val before = held.process(frame(0.01), 800)
    repeat(30) { held.process(silence(), 800, holdGain = true) }
    val after = held.process(frame(0.01), 800)
    fun rms(values: FloatArray): Double {
      var sum = 0.0
      for (v in values) sum += (v * v).toDouble()
      return kotlin.math.sqrt(sum / values.size)
    }
    check(rms(after) > rms(before) * 0.7, "held gain survives dropped silence")

    // النقطة البرتقالية: دوشة محيط عالية ما ترفعش أرضية VAD
    // فوق صوت قراءة واطي فيترمي للأبد
    val vad2 = VoiceActivityDetector()
    repeat(VoiceActivityDetector.WARMUP_FRAMES) { vad2.accept(frame(0.03, 120.0), 800) }
    repeat(200) { vad2.accept(frame(0.03, 120.0), 800) }
    var quietPushed = 0
    repeat(20) {
      if (vad2.accept(frame(0.006, 180.0), 800) !=
        VoiceActivityDetector.Decision.DROP_SILENCE
      ) quietPushed++
    }
    check(quietPushed > 0, "quiet speech not dropped forever after noise floor")

    // MicGain: صوت واطي جدًا يتضخم لمستوى يسمعه المحرك
    check(
      MicGain.simulatedRms(0.004f) > 0.03f,
      "very quiet voice amplified",
    )

    println("AudioPipelineSimulation OK: $checks checks")
  }
}
