package com.sonora.tv

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sonora.tv.data.AudioFiles
import com.sonora.tv.data.GoogleDriveClient
import com.sonora.tv.data.ItunesSearchClient
import com.sonora.tv.data.LyricLine
import com.sonora.tv.data.LyricsClient
import com.sonora.tv.data.MusicTrack
import com.sonora.tv.data.RemoteEntry
import com.sonora.tv.data.SettingsRepository
import com.sonora.tv.data.SourceKind
import com.sonora.tv.data.SourceSettings
import com.sonora.tv.data.WebDavClient
import com.sonora.tv.player.PlaybackController
import com.sonora.tv.ui.ArtworkLoader
import com.sonora.tv.ui.MusicItemAdapter
import com.sonora.tv.ui.MusicListItem
import com.sonora.tv.ui.TvUi
import java.util.concurrent.Executors

/** Single-activity TV UI: Apple Music dark style, D-pad focus, low-end friendly. */
class MainActivity : Activity(), PlaybackController.Callbacks {
    private lateinit var settings: SettingsRepository
    private lateinit var playback: PlaybackController
    private lateinit var artwork: ArtworkLoader
    private lateinit var content: FrameLayout
    private lateinit var status: TextView
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var queue: List<MusicTrack> = emptyList()
    private var queueIndex = -1
    private var current: MusicTrack? = null
    private var lyrics: List<LyricLine> = emptyList()
    private var lyricViews: List<TextView> = emptyList()
    private var seekBar: SeekBar? = null
    private var timeLabel: TextView? = null
    private var playButton: TextView? = null
    private val ticker = object : Runnable {
        override fun run() { updateProgress(); main.postDelayed(this, 500) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsRepository(this)
        playback = PlaybackController(this, this)
        artwork = ArtworkLoader(settings.artworkCacheMb)
        val root = TvUi.vertical(this).apply {
            setBackgroundColor(TvUi.BG)
            setPadding(dp(40), dp(26), dp(40), dp(20))
        }
        val nav = TvUi.horizontal(this, 14)
        nav.addView(TvUi.text(this, "Sonora", 26f, true, TvUi.RED))
        listOf("主页" to { showHome() }, "搜索" to { showSearch() },
            "来源" to { showSources() }, "播放" to { showNowPlaying() },
            "队列" to { showQueue() }).forEach { (label, action) ->
            nav.addView(TvUi.button(this, label) { action() })
        }
        status = TvUi.text(this, "", 14f, color = TvUi.MUTED)
        content = FrameLayout(this)
        root.addView(nav)
        root.addView(status, LinearLayout.LayoutParams(-1, dp(26)))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        showHome()
    }

    private fun dp(v: Int) = TvUi.dp(this, v.toFloat())
    private fun setStatus(s: String) { status.text = s }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun grid(items: List<MusicListItem>, onPick: (MusicListItem) -> Unit): RecyclerView {
        val rv = RecyclerView(this)
        rv.layoutManager = GridLayoutManager(this, 5)
        rv.adapter = MusicItemAdapter(this, artwork, onPick).apply { submit(items) }
        rv.setHasFixedSize(true)
        return rv
    }

    private fun showHome() {
        content.removeAllViews()
        val s = settings.sources()
        val items = mutableListOf<MusicListItem>()
        if (s.driveRefreshToken.isNotBlank()) items += MusicListItem("Google Drive", "浏览云盘音乐", icon = "☁", payload = "drive")
        if (s.webDavUrl.isNotBlank()) items += MusicListItem("WebDAV", s.webDavUrl, icon = "🗄", payload = "webdav")
        items += MusicListItem("网络歌曲", "搜索在线音乐（iTunes 试听）", icon = "🔍", payload = "search")
        items += MusicListItem("添加来源", "配置 Drive / WebDAV", icon = "＋", payload = "sources")
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, "资料库", 34f, true))
        col.addView(grid(items) { item ->
            when (item.payload) {
                "drive" -> browseDrive(null)
                "webdav" -> browseWebDav(null)
                "search" -> showSearch()
                else -> showSources()
            }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col)
        setStatus(if (items.size <= 2) "还没配置来源，先到「来源」填 Drive 或 WebDAV" else "遥控方向键移动，OK 打开")
    }

    private fun browseDrive(folderId: String?) {
        setStatus("正在读取 Google Drive…")
        io.execute {
            runCatching { GoogleDriveClient(settings.sources()).list(folderId) }
                .onSuccess { entries -> main.post { showEntries(entries, SourceKind.DRIVE) } }
                .onFailure { e -> main.post { setStatus("Drive 读取失败：${e.message}") } }
        }
    }

    private fun browseWebDav(href: String?) {
        setStatus("正在读取 WebDAV…")
        io.execute {
            runCatching { WebDavClient(settings.sources()).list(href) }
                .onSuccess { entries -> main.post { showEntries(entries, SourceKind.WEBDAV) } }
                .onFailure { e -> main.post { setStatus("WebDAV 读取失败：${e.message}") } }
        }
    }

    private fun showEntries(entries: List<RemoteEntry>, kind: SourceKind) {
        content.removeAllViews()
        val playable = entries.filter { !it.isDirectory && AudioFiles.isPlayable(it.name, it.mimeType) }
        val items = entries.filter { it.isDirectory || AudioFiles.isPlayable(it.name, it.mimeType) }
            .map { e ->
                MusicListItem(
                    e.name,
                    if (e.isDirectory) "文件夹" else kind.name,
                    icon = if (e.isDirectory) "📁" else "♫",
                    payload = e,
                )
            }
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, if (kind == SourceKind.DRIVE) "Google Drive" else "WebDAV", 30f, true))
        col.addView(grid(items) { item ->
            val e = item.payload as RemoteEntry
            if (e.isDirectory) {
                if (kind == SourceKind.DRIVE) browseDrive(e.path) else browseWebDav(e.path)
            } else {
                val tracks = playable.map { p -> entryToTrack(p, kind) }
                playQueue(tracks, tracks.indexOfFirst { it.id == e.path }.coerceAtLeast(0))
            }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col)
        setStatus("${items.size} 项")
    }

    private fun entryToTrack(e: RemoteEntry, kind: SourceKind): MusicTrack {
        val s = settings.sources()
        val url = if (kind == SourceKind.DRIVE) GoogleDriveClient(s).mediaUrl(e.path)
        else WebDavClient(s).uriFor(e.path)
        return MusicTrack(
            id = e.path, title = e.name.substringBeforeLast('.'), artist = "",
            source = kind, sourcePath = url, mimeType = e.mimeType ?: AudioFiles.mimeFor(e.name),
        )
    }

    private fun showSearch() {
        content.removeAllViews()
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, "搜索网络歌曲", 30f, true))
        val input = EditText(this).apply {
            hint = "歌名 / 歌手，回车搜索"
            setTextColor(Color.WHITE); setHintTextColor(TvUi.MUTED); textSize = 20f
            background = TvUi.rounded(TvUi.PANEL, dp(14).toFloat())
            setPadding(dp(20), dp(14), dp(20), dp(14))
            setOnKeyListener { _, code, ev ->
                if (code == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN) {
                    doSearch(text.toString()); true
                } else false
            }
        }
        val results = FrameLayout(this)
        col.addView(input, LinearLayout.LayoutParams(-1, dp(64)))
        col.addView(results, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col)
        input.requestFocus()
        searchResultsHolder = results
        setStatus("默认音源 iTunes 30 秒试听，已标注；完整歌曲请用 Drive/WebDAV")
    }
    private var searchResultsHolder: FrameLayout? = null

    private fun doSearch(term: String) {
        if (term.isBlank()) return
        setStatus("搜索中…")
        io.execute {
            runCatching { ItunesSearchClient().search(term) }
                .onSuccess { tracks -> main.post {
                    val holder = searchResultsHolder ?: return@post
                    holder.removeAllViews()
                    holder.addView(grid(tracks.map {
                        MusicListItem(it.title, it.subtitle + if (it.previewOnly) " · 30秒试听" else "", it.artworkUrl, payload = it)
                    }) { item ->
                        val t = item.payload as MusicTrack
                        playQueue(tracks, tracks.indexOf(t))
                    })
                    setStatus("找到 ${tracks.size} 首")
                } }
                .onFailure { e -> main.post { setStatus("搜索失败：${e.message}") } }
        }
    }

    private fun playQueue(tracks: List<MusicTrack>, index: Int) {
        if (tracks.isEmpty()) return
        queue = tracks; queueIndex = index
        playCurrent()
    }

    private fun playCurrent() {
        val track = queue.getOrNull(queueIndex) ?: return
        current = track
        val s = settings.sources()
        val headers = when (track.source) {
            SourceKind.DRIVE -> GoogleDriveClient(s).playbackHeaders()
            SourceKind.WEBDAV -> WebDavClient(s).playbackHeaders()
            SourceKind.ITUNES -> emptyMap()
        }
        playback.play(track, headers)
        lyrics = emptyList()
        showNowPlaying()
        io.execute {
            runCatching { LyricsClient().fetch(track) }
                .onSuccess { lines -> main.post { if (current == track) { lyrics = lines; showNowPlaying() } } }
        }
    }

    private fun showNowPlaying() {
        content.removeAllViews()
        val track = current
        if (track == null) {
            content.addView(TvUi.text(this, "还没播放，先去资料库或搜索选一首", 22f, color = TvUi.MUTED))
            return
        }
        val row = TvUi.horizontal(this, 40)
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = TvUi.rounded(TvUi.PANEL_HI, dp(20).toFloat())
            contentDescription = "封面"
        }
        artwork.load(track.artworkUrl, cover, dp(520))
        row.addView(cover, LinearLayout.LayoutParams(dp(430), dp(430)))
        val right = TvUi.vertical(this)
        right.addView(TvUi.text(this, track.title, 36f, true))
        right.addView(TvUi.text(this, track.subtitle + if (track.previewOnly) " · 30秒试听" else "", 20f, color = TvUi.RED))
        val lyricBox = TvUi.vertical(this)
        lyricViews = if (lyrics.isEmpty()) {
            listOf(TvUi.text(this, "歌词加载中 / 无同步歌词", 18f, color = TvUi.MUTED))
        } else lyrics.map { TvUi.text(this, it.text, 19f, color = TvUi.MUTED) }
        lyricViews.forEach { lyricBox.addView(it) }
        val scroll = ScrollView(this).apply { addView(lyricBox); isFocusable = false }
        right.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        seekBar = SeekBar(this).apply {
            max = 1000; isFocusable = true
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && playback.duration() > 0) playback.seekTo(playback.duration() * p / 1000)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        right.addView(seekBar)
        timeLabel = TvUi.text(this, "0:00 / 0:00", 15f, color = TvUi.MUTED)
        right.addView(timeLabel)
        val ctrls = TvUi.horizontal(this, 16)
        ctrls.addView(TvUi.button(this, "⏮ 上一首") { step(-1) })
        playButton = TvUi.button(this, "⏸ 暂停") { playback.togglePlayPause() }
        ctrls.addView(playButton)
        ctrls.addView(TvUi.button(this, "下一首 ⏭") { step(1) })
        right.addView(ctrls)
        row.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        content.addView(row)
        playButton?.requestFocus()
        main.removeCallbacks(ticker); main.post(ticker)
    }

    private fun step(delta: Int) {
        if (queue.isEmpty()) return
        queueIndex = (queueIndex + delta).coerceIn(0, queue.lastIndex)
        playCurrent()
    }

    private fun updateProgress() {
        val dur = playback.duration(); val pos = playback.currentPosition()
        if (dur > 0) seekBar?.progress = (pos * 1000 / dur).toInt()
        timeLabel?.text = "${fmt(pos)} / ${fmt(dur)}"
        if (lyrics.isNotEmpty() && lyricViews.size == lyrics.size) {
            val idx = lyrics.indexOfLast { it.timeMs <= pos }
            lyricViews.forEachIndexed { i, v ->
                v.setTextColor(if (i == idx) Color.WHITE else TvUi.MUTED)
                v.textSize = if (i == idx) 24f else 19f
            }
        }
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60)
    }

    private fun showQueue() {
        content.removeAllViews()
        if (queue.isEmpty()) {
            content.addView(TvUi.text(this, "队列是空的", 22f, color = TvUi.MUTED)); return
        }
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, "播放队列", 30f, true))
        col.addView(grid(queue.mapIndexed { i, t ->
            MusicListItem(t.title, (if (i == queueIndex) "▶ " else "") + t.subtitle, t.artworkUrl, payload = i)
        }) { item -> queueIndex = item.payload as Int; playCurrent() },
            LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col)
    }

    private fun showSources() {
        content.removeAllViews()
        val s = settings.sources()
        val fields = linkedMapOf<String, EditText>()
        fun field(label: String, value: String, password: Boolean = false): LinearLayout {
            val row = TvUi.horizontal(this, 16)
            row.addView(TvUi.text(this, label, 17f), LinearLayout.LayoutParams(dp(300), -2))
            val et = EditText(this).apply {
                setText(value); setTextColor(Color.WHITE); textSize = 16f
                if (password) inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                background = TvUi.rounded(TvUi.PANEL, dp(10).toFloat())
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            fields[label] = et
            row.addView(et, LinearLayout.LayoutParams(0, dp(52), 1f))
            return row
        }
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, "来源设置（凭证只存本机）", 28f, true))
        col.addView(field("Drive Client ID", s.driveClientId))
        col.addView(field("Drive Client Secret", s.driveClientSecret, true))
        col.addView(field("Drive Refresh Token", s.driveRefreshToken, true))
        col.addView(field("Drive 根文件夹 ID(可空)", s.driveRootFolderId))
        col.addView(field("WebDAV 地址", s.webDavUrl))
        col.addView(field("WebDAV 用户名", s.webDavUsername))
        col.addView(field("WebDAV 密码", s.webDavPassword, true))
        val btns = TvUi.horizontal(this, 16)
        btns.addView(TvUi.button(this, "保存") {
            settings.saveSources(SourceSettings(
                fields["Drive Client ID"]!!.text.toString(),
                fields["Drive Client Secret"]!!.text.toString(),
                fields["Drive Refresh Token"]!!.text.toString(),
                fields["Drive 根文件夹 ID(可空)"]!!.text.toString(),
                fields["WebDAV 地址"]!!.text.toString(),
                fields["WebDAV 用户名"]!!.text.toString(),
                fields["WebDAV 密码"]!!.text.toString(),
            ))
            toast("已保存"); showHome()
        })
        btns.addView(TvUi.button(this, "性能模式：${if (settings.performanceMode) "开" else "关"}") {
            settings.performanceMode = !settings.performanceMode; showSources()
        })
        col.addView(btns)
        col.addView(TvUi.text(this, "Drive 凭证获取方法见 README（桌面浏览器 OAuth 拿 refresh_token 后填进来）", 14f, color = TvUi.MUTED))
        content.addView(ScrollView(this).apply { addView(col) })
    }

    override fun onPlayingChanged(playing: Boolean) {
        main.post { playButton?.text = if (playing) "⏸ 暂停" else "▶ 播放" }
    }
    override fun onEnded() { main.post { if (queueIndex < queue.lastIndex) step(1) } }
    override fun onPlayerError(message: String) { main.post { setStatus("播放失败：$message") } }

    override fun onDestroy() {
        main.removeCallbacks(ticker)
        playback.release()
        io.shutdownNow()
        super.onDestroy()
    }
}
