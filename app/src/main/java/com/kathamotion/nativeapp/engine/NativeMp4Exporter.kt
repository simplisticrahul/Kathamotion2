package com.kathamotion.nativeapp.engine

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.kathamotion.nativeapp.model.KathaProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil

object NativeMp4Exporter {

    data class ExportResult(
        val success: Boolean,
        val displayName: String = "",
        val message: String = ""
    )

    suspend fun exportToMp4(
        context: Context,
        project: KathaProject,
        width: Int,
        height: Int,
        fps: Int,
        onProgress: (Float, Int, Int) -> Unit
    ): ExportResult = withContext(Dispatchers.Default) {
        val safeW = (width / 16) * 16
        val safeH = (height / 16) * 16
        val totalFrames = ceil(project.totalDurationSec * fps).toInt().coerceAtLeast(1)
        val tempFile = File(context.cacheDir, "kathamotion_render_${System.currentTimeMillis()}.mp4")

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var writtenFrames = 0

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, safeW, safeH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec = encoder
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            val mediaMuxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mediaMuxer
            val bufferInfo = MediaCodec.BufferInfo()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    encoder.signalEndOfInputStream()
                }
                while (true) {
                    val outIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = mediaMuxer.addTrack(encoder.outputFormat)
                                mediaMuxer.start()
                                muxerStarted = true
                            }
                        }
                        outIndex >= 0 -> {
                            val encodedData = encoder.getOutputBuffer(outIndex)
                            if (encodedData != null && bufferInfo.size > 0) {
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                    encodedData.position(bufferInfo.offset)
                                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                    bufferInfo.presentationTimeUs = (writtenFrames * 1_000_000L) / fps
                                    mediaMuxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                                    writtenFrames++
                                }
                            }
                            encoder.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            for (frame in 0 until totalFrames) {
                if (!isActive) {
                    return@withContext ExportResult(false, message = "Export cancelled")
                }
                val timeSec = frame.toFloat() / fps.toFloat()
                val canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    inputSurface.lockHardwareCanvas()
                } else {
                    inputSurface.lockCanvas(null)
                }
                try {
                    KathaCanvasRenderer.renderFrame(canvas, safeW, safeH, project, timeSec)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }
                drainEncoder(false)
                onProgress((frame + 1).toFloat() / totalFrames.toFloat(), frame + 1, totalFrames)
            }

            drainEncoder(true)
            inputSurface.release()

            encoder.stop()
            encoder.release()
            codec = null

            if (muxerStarted) {
                mediaMuxer.stop()
            }
            mediaMuxer.release()
            muxer = null

            val fileName = "KathaMotion_${System.currentTimeMillis()}.mp4"
            saveToDownloads(context, tempFile, fileName)
            tempFile.delete()

            ExportResult(true, displayName = fileName, message = "Saved to Downloads/$fileName")
        } catch (e: Exception) {
            tempFile.delete()
            ExportResult(false, message = "Export failed: ${e.message}")
        } finally {
            try { codec?.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private fun saveToDownloads(context: Context, source: File, fileName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create MediaStore entry")
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            source.copyTo(File(dir, fileName), overwrite = true)
        }
    }
}
