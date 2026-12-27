package org.smartiscan.gallery

import android.content.ContentResolver
import android.content.ContentValues
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as Col
import java.nio.ByteBuffer

private const val MAX_SAMPLE = 16 * 1024 * 1024
private const val MAX_DURATION = Int.MAX_VALUE * 1000L
internal data class VideoSource(val video: Int, val audio: Int?, val duration: Long,
                                val rotation: Int, val width: Int, val height: Int) {
    val full get() = ClipRange(0, duration)
    val unsupported get() = when {
        maxOf(width, height) >= 7680 -> "8k视频暂不支持视频编辑"
        maxOf(width, height) >= 3840 -> "4k视频暂不支持视频编辑"
        duration <= ClipRange.MIN_CLIP -> "视频太短，无法剪辑"
        else -> null
    }
}

// Keep reads on the granted descriptor, including offsets from asset providers.
internal inline fun <T> ContentResolver.extract(uri: Uri, block: (MediaExtractor) -> T): T {
    val extractor = MediaExtractor()
    try {
        checkNotNull(openAssetFileDescriptor(uri, "r")).use { extractor.setDataSource(it) }
        return block(extractor)
    } finally { extractor.release() }
}

private fun MediaExtractor.describe(): VideoSource {
    check(trackCount in 1..32)
    val tracks = (0 until trackCount).map { getTrackFormat(it) }
    val types = tracks.map { it.getString(MediaFormat.KEY_MIME).orEmpty() }
    val video = types.indices.single { types[it].startsWith("video/") }
    val sound = types.indices.filter { types[it].startsWith("audio/") }
    val format = tracks[video]
    val width = format.getInteger(MediaFormat.KEY_WIDTH)
    val height = format.getInteger(MediaFormat.KEY_HEIGHT)
    val duration = format.getLong(MediaFormat.KEY_DURATION)
    val rotation = format.getInteger(MediaFormat.KEY_ROTATION, 0)
    check(width > 0 && height > 0 && duration in 1..MAX_DURATION && rotation in listOf(0, 90, 180, 270))
    val source = VideoSource(video, sound.firstOrNull(), duration, rotation, width, height)
    if (source.unsupported == null) {
        check(types[video] in setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC))
        check(sound.size <= 1 && sound.all { types[it] == MediaFormat.MIMETYPE_AUDIO_AAC })
    }
    return source
}

internal fun ContentResolver.videoSource(uri: Uri) = extract(uri) { it.describe() }

// Duration can extend past the last video frame, especially with a longer audio track.
// Inspect just the final GOP. Bound work for providers with incomplete seek tables.
internal fun ContentResolver.lastFrameMillis(uri: Uri): Int = extract(uri) { extractor ->
    check(extractor.trackCount in 1..32)
    val index = (0 until extractor.trackCount).first {
        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
    }
    val duration = extractor.getTrackFormat(index).getLong(MediaFormat.KEY_DURATION)
    check(duration in 1..MAX_DURATION)
    extractor.selectTrack(index)
    extractor.seekTo(duration - 1, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
    var last = 0L
    for (i in 0 until 1024) {
        val time = extractor.sampleTime
        if (time in last until duration) last = time
        if (time < 0 || !extractor.advance()) break
    }
    (last / 1000).toInt()
}

internal fun ContentResolver.snapStart(uri: Uri, source: VideoSource, clip: ClipRange) = extract(uri) { extractor ->
    extractor.selectTrack(source.video)
    fun sync(mode: Int): Long {
        extractor.seekTo(clip.start, mode)
        return if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) extractor.sampleTime else -1L
    }
    clip.snap(sync(MediaExtractor.SEEK_TO_PREVIOUS_SYNC), sync(MediaExtractor.SEEK_TO_NEXT_SYNC))
}

internal fun ContentResolver.videoFrames(uri: Uri, range: ClipRange, stale: () -> Boolean) =
    MediaMetadataRetriever().use { retriever ->
        checkNotNull(openAssetFileDescriptor(uri, "r")).use { asset ->
            if (asset.declaredLength < 0) retriever.setDataSource(asset.fileDescriptor)
            else retriever.setDataSource(asset.fileDescriptor, asset.startOffset, asset.declaredLength)
        }
        List(8) { index ->
            check(!stale())
            retriever.getScaledFrameAtTime(range.timeAt((index + 0.5f) / 8),
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 240, 240)
        }
    }

private fun MediaExtractor.copyClip(muxer: MediaMuxer, source: VideoSource, clip: ClipRange,
                                    canceled: () -> Boolean) {
    val tracks = listOfNotNull(source.video, source.audio)
    val outputs = tracks.associateWith { index ->
        selectTrack(index)
        muxer.addTrack(getTrackFormat(index))
    }
    muxer.setOrientationHint(source.rotation)
    muxer.start()
    seekTo(clip.start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
    val info = MediaCodec.BufferInfo()
    var buffer = ByteBuffer.allocateDirect(256 * 1024)
    val started = mutableSetOf<Int>()
    var count = 0
    while (sampleTrackIndex >= 0) {
        check(!canceled() && ++count <= 5_000_000)
        val index = sampleTrackIndex
        val time = sampleTime
        if (time >= clip.end) {
            // Stop each track independently. A later B-frame may need this excluded frame.
            unselectTrack(index)
            continue
        }
        if (time >= clip.start) {
            val flags = sampleFlags
            check(flags and (MediaExtractor.SAMPLE_FLAG_ENCRYPTED or MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) == 0)
            val sync = flags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            if (started.add(index) && index == source.video) check(sync && time == clip.start)
            val size = sampleSize
            check(size in 1..MAX_SAMPLE.toLong())
            if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size.toInt())
            buffer.clear()
            check(readSampleData(buffer, 0) == size.toInt())
            info.set(0, size.toInt(), time - clip.start, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(outputs.getValue(index), buffer, info)
        }
        if (!advance()) break
    }
    check(started.containsAll(tracks))
    // Explicitly end the last frame at the selection boundary. Otherwise MP4
    // repeats the preceding sample duration, even when only a fraction remains.
    info.set(0, 0, clip.length, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    buffer.clear()
    muxer.writeSampleData(outputs.getValue(source.video), buffer, info)
    muxer.stop()
}

internal fun ContentResolver.exportVideo(uri: Uri, source: VideoSource, clip: ClipRange, canceled: () -> Boolean) {
    check(clip.length >= ClipRange.MIN_CLIP && clip.end <= source.duration && clip != source.full)
    val row = ContentValues().apply {
        put(Col.DISPLAY_NAME, "VID_" + System.currentTimeMillis() + ".mp4")
        put(Col.MIME_TYPE, "video/mp4")
        put(Col.RELATIVE_PATH, "Movies/Edited/")
        put(Col.IS_PENDING, 1)
    }
    val target = checkNotNull(insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), row))
    var published = false
    try {
        extract(uri) { extractor ->
            check(extractor.describe() == source && source.unsupported == null && !canceled())
            checkNotNull(openFileDescriptor(target, "rw")).use { fd ->
                val muxer = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try { extractor.copyClip(muxer, source, clip, canceled) } finally { muxer.release() }
            }
        }
        val output = videoSource(target)
        check(kotlin.math.abs(output.duration - clip.length) <= 100_000L)
        check(output.width == source.width && output.height == source.height && output.rotation == source.rotation)
        check((output.audio == null) == (source.audio == null) && !canceled())
        row.clear()
        row.put(Col.IS_PENDING, 0)
        check(update(target, row, null, null) == 1)
        published = true
    } finally { if (!published) delete(target, null, null) }
}
