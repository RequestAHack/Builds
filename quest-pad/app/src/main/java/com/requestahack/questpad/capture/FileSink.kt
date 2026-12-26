package com.requestahack.questpad.capture

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.nio.ByteBuffer

/** An .mp4 in the phone's Movies/Quest Pad, shown in the gallery once it is whole. */
class FileSink(private val context: Context, val name: String) : Sink {
  var uri: Uri? = null
    private set
  private var fd: ParcelFileDescriptor? = null
  private val muxer: MediaMuxer
  private var v = -1
  private var a = -1
  private var wrote = false

  init {
    muxer = if (Build.VERSION.SDK_INT >= 29) {
      val made = context.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Quest Pad")
        put(MediaStore.Video.Media.IS_PENDING, 1)
      }) ?: error("The video couldn't be made.")
      uri = made
      val f = context.contentResolver.openFileDescriptor(made, "rw") ?: error("The video couldn't be made.")
      fd = f
      MediaMuxer(f.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    } else {
      MediaMuxer(File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "$name.mp4").path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }
  }

  @Synchronized override fun formats(video: MediaFormat, audio: MediaFormat) {
    v = muxer.addTrack(video)
    a = muxer.addTrack(audio)
    muxer.start()
  }

  @Synchronized override fun video(data: ByteBuffer, info: MediaCodec.BufferInfo) {
    muxer.writeSampleData(v, data, info)
    wrote = true
  }

  @Synchronized override fun audio(data: ByteBuffer, info: MediaCodec.BufferInfo) = muxer.writeSampleData(a, data, info)

  @Synchronized override fun close() {
    val good = wrote && runCatching { muxer.stop() }.isSuccess
    runCatching { muxer.release() }
    fd?.close()
    uri?.let {
      if (good) context.contentResolver.update(it, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
      else context.contentResolver.delete(it, null, null)
    }
    if (!good) error("Nothing was recorded.")
  }
}
