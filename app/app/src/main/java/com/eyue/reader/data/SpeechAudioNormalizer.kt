package com.eyue.reader.data

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 把逐块合成的语音整成“同一响度、没有死气”的可播放片段，播放前临时生成。
 *
 * 为什么需要：AI 朗读按 240 字切块、每块单独请求，服务端返回的电平互不相同
 * （同一音色实测块间 RMS 最大差 5.7 dB），逐块播放就是忽大忽小。这里在播放前把
 * 块解码成 PCM，按 RMS 归一到同一目标，再写成临时 WAV。
 *
 * 顺带裁掉首尾静音：服务端每块稳定带 0.128 s 首静音和 0.06 s 尾静音，本身不一致
 * 的问题不大，但它们会叠加在播放器换块的空隙上，逐个边界累积成明显的“顿”。
 * 裁到 20 ms / 60 ms 后，每个边界的死气少了约 0.19 s。
 *
 * 谁持有数据：缓存里仍然是服务端返回的原始音频，这里只产出一次性的播放副本，
 * 播放结束立即删除。因此缓存键、失效规则和已有音频都不受影响，也不需要重新生成。
 */
internal object SpeechAudioNormalizer {

    /** ≈ −24 dBFS。低于实测最响的块，归一以衰减为主，避免把安静的块推爆。 */
    private const val TARGET_RMS = 0.06f
    /** 峰值上限，留一点余量给重采样和播放链路。 */
    private const val MAX_PEAK = 0.89f
    /** ≈ −42 dBFS。低于此值当作静音，用于裁剪首尾。 */
    private const val SILENCE = 0.008f
    private const val MIN_GAIN = 0.25f
    private const val MAX_GAIN = 2.5f
    /** 裁完补一点点静音，避免起音被削掉和句尾戛然而止。 */
    private const val LEAD_PAD_MS = 20
    private const val TAIL_PAD_MS = 60
    private const val TIMEOUT_US = 10_000L

    /**
     * 解码 [source] 并写出到 [target]。返回 false 表示容器/解码器不支持；
     * 调用方应当退回播放原始文件，而不是把这次朗读当失败。
     */
    fun normalize(source: File, target: File): Boolean {
        val pcm = decode(source) ?: return false
        val trimmed = trimSilence(pcm) ?: return false
        val gained = applyGain(trimmed)
        writeWav(target, gained, pcm.sampleRate)
        return target.isFile && target.length() > 44
    }

    private class Pcm(val samples: ShortArray, val sampleRate: Int)

    private fun decode(file: File): Pcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var out = ShortArray(1 shl 16)
            var frames = 0
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)
                        val size = if (buffer == null) -1 else extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                when (val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val changed = codec.outputFormat
                        sampleRate = changed.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = changed.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (index >= 0) {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val count = shorts.remaining()
                            if (frames + count > out.size) out = out.copyOf(maxOf(out.size * 2, frames + count))
                            shorts.get(out, frames, count)
                            frames += count
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            if (frames == 0) return null
            return Pcm(downmix(out, frames, channels), sampleRate)
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** 多声道按算术平均降到单声道；TTS 回传本来就是单声道，这里只做兜底。 */
    private fun downmix(samples: ShortArray, frames: Int, channels: Int): ShortArray {
        if (channels <= 1) return samples.copyOf(frames)
        val mono = ShortArray(frames / channels)
        var out = 0
        var index = 0
        while (index + channels <= frames) {
            var sum = 0
            repeat(channels) { sum += samples[index + it] }
            mono[out++] = (sum / channels).toShort()
            index += channels
        }
        return mono
    }

    private fun trimSilence(pcm: Pcm): ShortArray? {
        val samples = pcm.samples
        val threshold = (SILENCE * Short.MAX_VALUE).toInt()
        var first = 0
        while (first < samples.size && kotlin.math.abs(samples[first].toInt()) < threshold) first++
        if (first >= samples.size) return null
        var last = samples.size - 1
        while (last > first && kotlin.math.abs(samples[last].toInt()) < threshold) last--

        val lead = pcm.sampleRate * LEAD_PAD_MS / 1000
        val tail = pcm.sampleRate * TAIL_PAD_MS / 1000
        val start = (first - lead).coerceAtLeast(0)
        val end = (last + tail).coerceAtMost(samples.size - 1)
        return samples.copyOfRange(start, end + 1)
    }

    private fun applyGain(samples: ShortArray): ShortArray {
        // 用 RMS 而不是峰值定音量：语音的峰值受单个爆破音影响，RMS 更接近听感。
        var sum = 0.0
        for (sample in samples) sum += sample.toDouble() * sample
        val rms = kotlin.math.sqrt(sum / samples.size) / Short.MAX_VALUE
        var gain = if (rms > 1e-4) (TARGET_RMS / rms).toFloat() else 1f
        var peak = 0
        for (sample in samples) peak = maxOf(peak, kotlin.math.abs(sample.toInt()))
        if (peak > 0) gain = minOf(gain, MAX_PEAK * Short.MAX_VALUE / peak)
        gain = gain.coerceIn(MIN_GAIN, MAX_GAIN)

        val scaled = ShortArray(samples.size)
        for (index in samples.indices) {
            val value = (samples[index] * gain).toInt().coerceIn(-Short.MAX_VALUE.toInt(), Short.MAX_VALUE.toInt())
            scaled[index] = value.toShort()
        }
        return scaled
    }

    private fun writeWav(target: File, samples: ShortArray, sampleRate: Int) {
        val dataBytes = samples.size * 2
        RandomAccessFile(target, "rw").use { file ->
            file.setLength(0)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataBytes)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)              // PCM 头长度
            header.putShort(1)             // PCM
            header.putShort(1)             // 单声道
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)  // 字节率
            header.putShort(2)             // 块对齐
            header.putShort(16)            // 位深
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataBytes)
            file.write(header.array())
            val pcm = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (sample in samples) pcm.putShort(sample)
            file.write(pcm.array())
        }
    }
}
