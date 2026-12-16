package id.co.alphanusa.perisaipilot.core.rtsp

import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.util.Log
import android.view.Surface
import id.co.alphanusa.perisaipilot.core.rtsp.protocol.AnnexB
import kotlin.concurrent.thread

/**
 * Encoder H.264 dengan input Surface: frame [Bitmap] digambar langsung ke
 * surface encoder (lockHardwareCanvas, API 23+) — tanpa konversi warna manual.
 *
 * Keluaran dikirim ke [onAccessUnit] per frame sebagai daftar NAL (tanpa start
 * code). SPS/PPS disimpan di [sps]/[pps] untuk SDP dan disisipkan sebelum IDR.
 */
internal class H264SurfaceEncoder(
    val width: Int,
    val height: Int,
    private val fps: Int,
    private val bitrate: Int,
    private val onAccessUnit: (nals: List<ByteArray>, presentationUs: Long, keyFrame: Boolean) -> Unit,
) {
    @Volatile var sps: ByteArray? = null
        private set

    @Volatile var pps: ByteArray? = null
        private set

    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val inputSurface: Surface
    private val destination = Rect(0, 0, width, height)

    @Volatile private var running = true
    private val drainThread: Thread

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        drainThread = thread(name = "rtsp-encoder", isDaemon = true) { drain() }
    }

    /** Gambar satu frame ke encoder. Ukuran bitmap boleh beda; diskalakan ke [width]x[height]. */
    fun encode(bitmap: Bitmap) {
        if (!running) return
        runCatching {
            val canvas = inputSurface.lockHardwareCanvas()
            try {
                canvas.drawBitmap(bitmap, null, destination, null)
            } finally {
                inputSurface.unlockCanvasAndPost(canvas)
            }
        }.onFailure { Log.w(TAG, "Gagal menggambar frame ke encoder", it) }
    }

    /** Minta IDR secepatnya — dipanggil saat klien baru mulai PLAY. */
    fun requestKeyFrame() {
        if (!running) return
        runCatching {
            codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    fun release() {
        running = false
        runCatching { drainThread.join(500) }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { inputSurface.release() }
    }

    private fun drain() {
        val info = MediaCodec.BufferInfo()
        while (running) {
            val index = try {
                codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Encoder berhenti", e)
                return
            }
            if (index < 0) continue

            val buffer = codec.getOutputBuffer(index)
            if (buffer != null && info.size > 0) {
                val data = ByteArray(info.size)
                buffer.position(info.offset)
                buffer.get(data, 0, info.size)
                val nals = AnnexB.split(data)
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    nals.forEach { nal ->
                        when (AnnexB.nalType(nal)) {
                            AnnexB.NAL_SPS -> sps = nal
                            AnnexB.NAL_PPS -> pps = nal
                        }
                    }
                } else {
                    val keyFrame = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    onAccessUnit(nals, info.presentationTimeUs, keyFrame)
                }
            }
            codec.releaseOutputBuffer(index, false)
        }
    }

    private companion object {
        const val TAG = "H264SurfaceEncoder"
        const val DEQUEUE_TIMEOUT_US = 10_000L
    }
}
