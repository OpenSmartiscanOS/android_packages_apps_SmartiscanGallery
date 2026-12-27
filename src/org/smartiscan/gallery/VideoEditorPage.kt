package org.smartiscan.gallery

import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.view.Gravity
import android.view.SurfaceHolder
import android.widget.*
import android.widget.LinearLayout.LayoutParams as LP

internal class VideoEditorPage(private val a: GalleryActivity, item: Media) {
    val root = a.column().apply { setBackgroundColor(Color.BLACK) }
    private val uri = Uri.parse(item.uri)
    private val player = VideoView(a)
    private var media: MediaPlayer? = null
    private val title = a.label("正在载入…", 30).apply { setTextColor(0x7fffffff) }
    private val coarse = TrimBar(a, false, ::move)
    private val fine = TrimBar(a, true, ::move)
    private val bars = listOf(coarse, fine)
    private val play = a.label("▶", 55) { if (playing) pause() else start() }
    private val done = EditorIcon(a, EditorAction.DONE, Color.WHITE).apply {
        contentDescription = "完成"
        setOnClickListener { export() }
    }
    private lateinit var source: VideoSource
    private lateinit var clip: ClipRange
    private lateinit var confirmed: ClipRange
    private lateinit var lastTitle: ClipRange
    private var position = 0L
    private var playing = false
    private var resolving = false
    private var saving = false
    @Volatile private var closed = false
    @Volatile private var revision = 0
    private val tick = object : Runnable {
        override fun run() {
            if (!playing || closed) return
            val time = player.currentPosition * 1000L
            if (time >= clip.end) return rewind()
            if (time >= clip.start) update(time)
            root.postDelayed(this, 32)
        }
    }

    init {
        root.isMotionEventSplittingEnabled = false
        player.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                media = null
                if (!closed) pause()
            }
        })
        root.addView(title, -1, a.p(80))
        root.addView(coarse, -1, a.p(188))
        val center = FrameLayout(a)
        center.addView(player, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        root.addView(center, LP(-1, 0, 1f))
        root.addView(fine, -1, a.p(253))
        root.addView(a.bar(true).apply {
            addView(EditorIcon(a, EditorAction.CANCEL, Color.WHITE).apply {
                contentDescription = "取消"
                setOnClickListener { back() }
            }, a.p(165), -1)
            fill(play)
            addView(done, a.p(165), -1)
        }, -1, a.p(156))
        controls()
        player.setOnCompletionListener { if (!closed && playing) rewind() }
        player.setOnErrorListener { _, _, _ ->
            if (!closed && !saving) fail("无法播放视频")
            true
        }
        player.setOnPreparedListener {
            if (!closed) {
                media = it
                seek(position)
                controls()
            }
        }
        a.background {
            val data = mediaOrNull { a.contentResolver.videoSource(uri) }
            a.runOnUiThread {
                if (closed) return@runOnUiThread
                if (data == null) return@runOnUiThread fail("此视频格式暂不支持剪辑")
                data.unsupported?.let { return@runOnUiThread fail(it) }
                source = data
                clip = source.full
                confirmed = clip
                coarse.range = clip
                fine.range = clip
                update(0)
                player.setVideoURI(uri)
                loadFrames(source.full, true)
            }
        }
    }

    private fun fail(reason: String) { a.message(reason); a.finishEditor() }
    private fun controls() {
        val ready = ::source.isInitialized && media != null && !saving && !resolving
        coarse.isEnabled = ready
        fine.isEnabled = ready
        play.isEnabled = ready
        play.text = if (playing) "Ⅱ" else "▶"
        play.contentDescription = if (playing) "暂停" else "播放"
        done.isEnabled = ready && confirmed != source.full
        done.alpha = if (done.isEnabled) 1f else 0.25f
    }
    private fun loadFrames(range: ClipRange, full: Boolean) {
        val ticket = ++revision
        if (!full && range == source.full && coarse.frames.isNotEmpty()) {
            fine.frames = coarse.frames
            fine.invalidate()
            return
        }
        a.background {
            val frames = mediaOrNull { a.contentResolver.videoFrames(uri, range) { closed || (!full && revision != ticket) } }
            a.runOnUiThread {
                if (closed || frames == null) return@runOnUiThread
                if (full) { coarse.frames = frames; coarse.invalidate() }
                if (range == fine.range) { fine.frames = frames; fine.invalidate() }
            }
        }
    }
    private fun update(time: Long) {
        position = time
        if (!saving && (!::lastTitle.isInitialized || lastTitle != clip)) {
            title.text = "时长 " + clipTime(clip.length)
            lastTitle = clip
        }
        for (bar in bars) {
            bar.clip = clip
            bar.position = time
            bar.invalidate()
        }
    }
    private fun seek(time: Long) {
        media?.seekTo((time.coerceAtMost(clip.end - 1) / 1000), MediaPlayer.SEEK_CLOSEST)
    }
    private fun move(next: ClipRange, time: Long, finish: Boolean) {
        if (playing) pause()
        clip = next
        update(time)
        seek(time)
        if (!finish || next == confirmed) return
        fun accept(range: ClipRange, target: Long) {
            confirmed = range
            clip = range
            fine.range = range
            loadFrames(range, false)
            update(target)
            seek(target)
            controls()
        }
        if (next.start == confirmed.start) return accept(next, time)
        resolving = true
        controls()
        a.background {
            val snapped = mediaOrNull { a.contentResolver.snapStart(uri, source, next) }
            a.runOnUiThread {
                if (closed) return@runOnUiThread
                resolving = false
                val result = snapped ?: confirmed
                if (snapped == null) a.message("无法定位视频关键帧")
                accept(result, result.start)
            }
        }
    }
    private fun start() {
        if (position >= clip.end - 30_000) rewind()
        playing = true
        player.start()
        controls()
        root.postDelayed(tick, 32)
    }
    private fun rewind() { pause(); update(clip.start); seek(clip.start) }
    fun pause() {
        playing = false
        root.removeCallbacks(tick)
        player.pause()
        controls()
    }
    private fun export() {
        if (!done.isEnabled) return
        pause()
        saving = true
        controls()
        title.text = "正在保存视频…"
        val range = confirmed
        a.background {
            val ok = mediaOrNull { a.contentResolver.exportVideo(uri, source, range) { closed } } != null
            a.runOnUiThread {
                if (closed) return@runOnUiThread
                saving = false
                if (ok) {
                    a.message("视频剪辑已保存到相册文件夹“视频”中")
                    a.finishEditor()
                } else {
                    a.message("视频剪辑保存失败")
                    controls()
                    title.text = "时长 " + clipTime(clip.length)
                }
            }
        }
    }
    fun back() { if (!saving) a.finishEditor() }
    fun close() {
        closed = true
        root.removeCallbacks(tick)
        player.stopPlayback()
        media = null
    }
}
