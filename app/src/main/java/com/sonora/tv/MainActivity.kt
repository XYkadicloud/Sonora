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
import com.sonora.tv.data.FtpClient
import com.sonora.tv.data.GoogleDriveClient
import com.sonora.tv.data.LibraryStore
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
    private lateinit var library: LibraryStore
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
        library = LibraryStore(this)
        playback = PlaybackController(this, this)
        artwork = ArtworkLoader(settings.artworkCacheMb)
        val root = TvUi.vertical(this).apply {
            setBackgroundColor(TvUi.BG)
            setPadding(dp(36), dp(18), dp(36), dp(16))
        }
        val nav = TvUi.horizontal(this, 14)
        nav.addView(TvUi.text(this, "Sonora", 26f, true, TvUi.RED))
        listOf("主页" to { showHome() }, "搜索" to { showSearch() },
            "来源" to { showSources() }, "播放" to { showNowPlaying() },
            "队列" to { showQueue() }, "设置" to { showSettings() }).forEach { (label, action) ->
            nav.addView(TvUi.button(this, label) { action() })
        }
        status = TvUi.text(this, "", 14f, color = TvUi.MUTED)
        content = FrameLayout(this)
        root.addView(nav)
        root.addView(status, LinearLayout.LayoutParams(-1, dp(22)))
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
        if (s.ftpHost.isNotBlank()) items += MusicListItem("FTP", s.ftpHost, icon = "🗂", payload = "ftp")
        items += MusicListItem("本地音乐", "电视 / U盘 / Download", icon = "💾", payload = "local")
        items += MusicListItem("收藏", "${library.favorites().size} 首", icon = "♥", payload = "favorites")
        items += MusicListItem("最近播放", "${library.history().size} 首", icon = "🕘", payload = "history")
        items += MusicListItem("播放列表", "${library.playlistNames().size} 个", icon = "☰", payload = "playlists")
        items += MusicListItem("网络歌曲", "搜索在线音乐（iTunes 试听）", icon = "🔍", payload = "search")
        items += MusicListItem("添加来源", "配置 Drive / WebDAV", icon = "＋", payload = "sources")
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, "资料库", 34f, true))
        col.addView(grid(items) { item ->
            when (item.payload) {
                "drive" -> browseDrive(null)
                "webdav" -> browseWebDav(null)
                "ftp" -> browseFtp(null)
                "local" -> showLocal()
                "favorites" -> showTrackList("收藏", library.favorites())
                "history" -> showTrackList("最近播放", library.history())
                "playlists" -> showPlaylists()
                "search" -> showSearch()
                else -> showSources()
            }
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col)
        setStatus(if (s.driveRefreshToken.isBlank() && s.webDavUrl.isBlank() && s.ftpHost.isBlank()) "还没配置来源，先到「来源」填 Drive 或 WebDAV" else "遥控方向键移动，OK 打开")
    }


    private fun showTrackList(title: String, tracks: List<MusicTrack>) {
        content.removeAllViews()
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, title, 30f, true))
        if (tracks.isEmpty()) col.addView(TvUi.text(this, "空的，先去播放几首", 18f, color = TvUi.MUTED))
        col.addView(grid(tracks.map { MusicListItem(it.title, it.subtitle, it.artworkUrl, payload = it) }) { item ->
            val t = item.payload as MusicTrack
            playQueue(tracks, tracks.indexOf(t))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col)
        setStatus("${tracks.size} 首")
    }

    private fun showPlaylists() {
        content.removeAllViews()
        val names = library.playlistNames()
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, "播放列表", 30f, true))
        if (names.isEmpty()) col.addView(TvUi.text(this, "还没有，播放页点「存为列表」", 18f, color = TvUi.MUTED))
        col.addView(grid(names.map { MusicListItem(it, "${library.playlist(it).size} 首", icon = "☰", payload = it) }) { item ->
            showTrackList(item.payload as String, library.playlist(item.payload as String))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(col)
    }

    private fun showLocal() {
        setStatus("扫描本地音乐…")
        io.execute {
            val tracks = mutableListOf<MusicTrack>()
            runCatching {
                val uri = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                contentResolver.query(uri, arrayOf(
                    android.provider.MediaStore.Audio.Media._ID,
                    android.provider.MediaStore.Audio.Media.TITLE,
                    android.provider.MediaStore.Audio.Media.ARTIST,
                    android.provider.MediaStore.Audio.Media.ALBUM,
                    android.provider.MediaStore.Audio.Media.DURATION,
                ), null, null, android.provider.MediaStore.Audio.Media.TITLE)?.use { c ->
                    while (c.moveToNext() && tracks.size < 500) {
                        val id = c.getLong(0)
                        tracks += MusicTrack(
                            id = "local-$id", title = c.getString(1) ?: "未知",
                            artist = c.getString(2) ?: "", album = c.getString(3) ?: "",
                            source = SourceKind.LOCAL,
                            sourcePath = android.content.ContentUris.withAppendedId(uri, id).toString(),
                            durationMs = c.getLong(4),
                        )
                    }
                }
            }
            if (tracks.isEmpty()) {
                val roots = listOf("/sdcard/Music", "/sdcard/Download", "/storage/emulated/0/Music", "/storage/emulated/0/Download")
                roots.forEach { r -> scanDir(java.io.File(r), tracks, 0) }
            }
            main.post { showTrackList("本地音乐", tracks) }
        }
    }

    private fun scanDir(dir: java.io.File, out: MutableList<MusicTrack>, depth: Int) {
        if (depth > 3 || out.size >= 500 || !dir.isDirectory) return
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) scanDir(f, out, depth + 1)
            else if (com.sonora.tv.data.AudioFiles.isPlayable(f.name)) {
                out += MusicTrack(id = f.absolutePath, title = f.name.substringBeforeLast('.'),
                    artist = "", source = SourceKind.LOCAL, sourcePath = f.absolutePath,
                    mimeType = com.sonora.tv.data.AudioFiles.mimeFor(f.name))
            }
        }
    }

    private fun browseFtp(path: String?) {
        setStatus("正在读取 FTP…")
        io.execute {
            runCatching { FtpClient(settings.sources()).list(path) }
                .onSuccess { entries -> main.post { showEntries(entries, SourceKind.FTP) } }
                .onFailure { e -> main.post { setStatus("FTP 读取失败：${e.message}") } }
        }
    }

    private fun showSettings() {
        content.removeAllViews()
        val col = TvUi.vertical(this)
        col.addView(TvUi.text(this, "设置", 30f, true))
        fun row(label: String, btnLabel: String, action: () -> Unit) {
            val r = TvUi.horizontal(this, 16)
            r.addView(TvUi.text(this, label, 17f), LinearLayout.LayoutParams(dp(340), dp(52)))
            r.addView(TvUi.button(this, btnLabel) { action() })
            col.addView(r)
        }
        row("歌词字号", "${settings.lyricSize.toInt()}（点按切换）") {
            settings.lyricSize = if (settings.lyricSize >= 26f) 16f else settings.lyricSize + 3f; showSettings()
        }
        row("封面缓存", "${settings.artworkCacheMb}MB（点按切换）") {
            settings.artworkCacheMb = if (settings.artworkCacheMb >= 64) 16 else settings.artworkCacheMb * 2; showSettings()
        }
        row("性能模式", if (settings.performanceMode) "开" else "关") {
            settings.performanceMode = !settings.performanceMode; showSettings()
        }
        row("随机播放", if (settings.shuffle) "开" else "关") {
            settings.shuffle = !settings.shuffle; showSettings()
        }
        row("循环模式", listOf("关", "列表循环", "单曲循环")[settings.repeatMode]) {
            settings.repeatMode = settings.repeatMode + 1; showSettings()
        }
        col.addView(TvUi.text(this, "Sonora TV · Apple Music 风格 · Drive/WebDAV/FTP/本地/网络", 14f, color = TvUi.MUTED))
        content.addView(col)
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
        col.addView(TvUi.text(this, when (kind) { SourceKind.DRIVE -> "Google Drive"; SourceKind.FTP -> "FTP"; else -> "WebDAV" }, 30f, true))
        col.addView(grid(items) { item ->
            val e = item.payload as RemoteEntry
            if (e.isDirectory) {
                when (kind) { SourceKind.DRIVE -> browseDrive(e.path); SourceKind.FTP -> browseFtp(e.path); else -> browseWebDav(e.path) }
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
        val url = when (kind) {
            SourceKind.DRIVE -> GoogleDriveClient(s).mediaUrl(e.path)
            SourceKind.FTP -> FtpClient.proxyUrl(s, e.path)
            else -> WebDavClient(s).uriFor(e.path)
        }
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
            setTextColor(Color.WHITE); setHintTextColor(TvUi.MUTED); TvUi.textPx(this@MainActivity, this, 19f); setSingleLine(true)
            background = TvUi.rounded(TvUi.PANEL, dp(14).toFloat())
            setPadding(dp(20), dp(14), dp(20), dp(14))
            setOnKeyListener { _, code, ev ->
                if (code == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN) {
                    doSearch(text.toString()); true
                } else false
            }
        }
        val results = FrameLayout(this)
        col.addView(input, LinearLayout.LayoutParams(-1, dp(52)))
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
            SourceKind.ITUNES, SourceKind.FTP, SourceKind.LOCAL -> emptyMap()
        }
        playback.play(track, headers)
        library.addHistory(track)
        lyrics = emptyList()
        showNowPlaying()
        io.execute {
            runCatching { LyricsClient().fetch(track) }
                .onSuccess { lines -> main.post { if (current == track) { lyrics = lines; showNowPlaying() } } }
        }
    }

    private var lyricBox: LinearLayout? = null
    private var lastLyricIdx = Int.MIN_VALUE

    private fun showNowPlaying() {
        content.removeAllViews()
        val track = current
        if (track == null) {
            content.addView(TvUi.text(this, "还没播放，先去资料库或搜索选一首", 20f, color = TvUi.MUTED))
            return
        }
        val dm = resources.displayMetrics
        // Cover: ~40% width max, and never taller than 60% of screen height (720p-safe).
        val coverSize = minOf(dp(400), (dm.heightPixels * 0.60f).toInt(), (dm.widthPixels * 0.36f).toInt())
        val row = TvUi.horizontal(this, 36)
        row.gravity = Gravity.CENTER_VERTICAL
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = TvUi.rounded(TvUi.PANEL_HI, dp(18).toFloat())
            contentDescription = "封面"
        }
        artwork.load(track.artworkUrl, cover, coverSize)
        row.addView(cover, LinearLayout.LayoutParams(coverSize, coverSize))
        val spacer = View(this)
        row.addView(spacer, LinearLayout.LayoutParams(dp(36), 1))
        val right = TvUi.vertical(this)
        right.addView(TvUi.text(this, track.title, 32f, true).apply {
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        right.addView(TvUi.text(this, track.subtitle + if (track.previewOnly) " · 30秒试听" else "", 18f, color = TvUi.RED).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        // Lyrics: fixed window of 7 lines around current, clipped, own area.
        val box = TvUi.vertical(this)
        box.clipChildren = true
        lyricBox = box
        lyricViews = (0 until 7).map {
            TvUi.text(this, "", 19f, color = TvUi.MUTED).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, dp(3))
            }.also { box.addView(it) }
        }
        lastLyricIdx = Int.MIN_VALUE
        right.addView(box, LinearLayout.LayoutParams(-1, 0, 1f))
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
        right.addView(seekBar, LinearLayout.LayoutParams(-1, dp(28)))
        val bottom = TvUi.horizontal(this, 16)
        timeLabel = TvUi.text(this, "0:00 / 0:00", 15f, color = TvUi.MUTED)
        bottom.addView(timeLabel, LinearLayout.LayoutParams(dp(150), -2))
        bottom.addView(TvUi.button(this, "⏮ 上一首") { step(-1) })
        val sp1 = View(this); bottom.addView(sp1, LinearLayout.LayoutParams(dp(14), 1))
        playButton = TvUi.button(this, "⏸ 暂停") { playback.togglePlayPause() }
        bottom.addView(playButton)
        val sp2 = View(this); bottom.addView(sp2, LinearLayout.LayoutParams(dp(14), 1))
        bottom.addView(TvUi.button(this, "下一首 ⏭") { step(1) })
        right.addView(bottom)
        val extra = TvUi.horizontal(this, 14)
        extra.addView(TvUi.button(this, if (library.isFavorite(track)) "♥ 已收藏" else "♡ 收藏") {
            val fav = library.toggleFavorite(track); toast(if (fav) "已收藏" else "已取消收藏"); showNowPlaying()
        })
        val esp = View(this); extra.addView(esp, LinearLayout.LayoutParams(dp(12), 1))
        extra.addView(TvUi.button(this, if (settings.shuffle) "🔀 随机开" else "🔀 随机关") {
            settings.shuffle = !settings.shuffle; showNowPlaying()
        })
        val esp2 = View(this); extra.addView(esp2, LinearLayout.LayoutParams(dp(12), 1))
        extra.addView(TvUi.button(this, "🔁 " + listOf("循环关", "列表循环", "单曲循环")[settings.repeatMode]) {
            settings.repeatMode = settings.repeatMode + 1; showNowPlaying()
        })
        val esp3 = View(this); extra.addView(esp3, LinearLayout.LayoutParams(dp(12), 1))
        extra.addView(TvUi.button(this, "存为列表") {
            val name = "列表" + (library.playlistNames().size + 1)
            library.savePlaylist(name, queue); toast("已存为 $name")
        })
        right.addView(extra)
        row.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        content.addView(row, FrameLayout.LayoutParams(-1, -1))
        renderLyrics(playback.currentPosition())
        playButton?.requestFocus()
        main.removeCallbacks(ticker); main.post(ticker)
    }

    private fun renderLyrics(pos: Long) {
        if (lyricViews.size != 7) return
        if (lyrics.isEmpty()) {
            lyricViews.forEachIndexed { i, v ->
                v.text = if (i == 3) "歌词加载中 / 无同步歌词" else ""
                TvUi.textPx(this, v, 18f); v.setTextColor(TvUi.MUTED)
            }
            return
        }
        val idx = lyrics.indexOfLast { it.timeMs <= pos }.coerceAtLeast(0)
        if (idx == lastLyricIdx) return
        lastLyricIdx = idx
        for (slot in 0 until 7) {
            val li = idx + slot - 3
            val v = lyricViews[slot]
            v.text = lyrics.getOrNull(li)?.text ?: ""
            val cur = slot == 3
            v.setTextColor(if (cur) Color.WHITE else TvUi.MUTED)
            TvUi.textPx(this, v, if (cur) settings.lyricSize + 6f else settings.lyricSize)
            v.setTypeface(v.typeface, if (cur) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    private fun step(delta: Int) {
        if (queue.isEmpty()) return
        queueIndex = if (settings.shuffle && delta > 0 && queue.size > 1) {
            var n = queueIndex; while (n == queueIndex) n = queue.indices.random(); n
        } else (queueIndex + delta).coerceIn(0, queue.lastIndex)
        playCurrent()
    }

    private fun updateProgress() {
        val dur = playback.duration(); val pos = playback.currentPosition()
        if (dur > 0) seekBar?.progress = (pos * 1000 / dur).toInt()
        timeLabel?.text = "${fmt(pos)} / ${fmt(dur)}"
        renderLyrics(pos)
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
            row.addView(TvUi.text(this, label, 16f), LinearLayout.LayoutParams(dp(280), dp(48)))
            val et = EditText(this).apply {
                setText(value); setTextColor(Color.WHITE); TvUi.textPx(this@MainActivity, this, 16f); setSingleLine(true)
                if (password) inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                background = TvUi.rounded(TvUi.PANEL, dp(10).toFloat())
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            fields[label] = et
            row.layoutParams = LinearLayout.LayoutParams(-1, dp(56))
            row.addView(et, LinearLayout.LayoutParams(0, dp(48), 1f))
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
        col.addView(field("FTP 主机", s.ftpHost))
        col.addView(field("FTP 端口", s.ftpPort.toString()))
        col.addView(field("FTP 用户名", s.ftpUsername))
        col.addView(field("FTP 密码", s.ftpPassword, true))
        col.addView(field("FTP 根目录", s.ftpRoot))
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
                fields["FTP 主机"]!!.text.toString(),
                fields["FTP 端口"]!!.text.toString().toIntOrNull() ?: 21,
                fields["FTP 用户名"]!!.text.toString(),
                fields["FTP 密码"]!!.text.toString(),
                fields["FTP 根目录"]!!.text.toString(),
            ))
            toast("已保存"); showHome()
        })
        btns.addView(TvUi.button(this, "性能模式：${if (settings.performanceMode) "开" else "关"}") {
            settings.performanceMode = !settings.performanceMode; showSources()
        })
        btns.addView(TvUi.button(this, "导入 google_drive.json") { importDriveJson() })
        col.addView(btns)
        col.addView(TvUi.text(this, "Drive 凭证获取方法见 README（桌面浏览器 OAuth 拿 refresh_token 后填进来）", 14f, color = TvUi.MUTED))
        content.addView(ScrollView(this).apply { isFocusable = false; addView(col, FrameLayout.LayoutParams(-1, -2)) }, FrameLayout.LayoutParams(-1, -1))
    }

    /** Import myune_music google_drive.json (clientId/clientSecret/refreshToken/rootFolderId). */
    private fun importDriveJson() {
        val candidates = listOf(
            "/sdcard/Download/google_drive.json", "/sdcard/google_drive.json",
            "/storage/emulated/0/Download/google_drive.json",
            "/storage/emulated/0/Documents/google_drive.json",
            "/storage/emulated/0/google_drive.json",
        )
        val file = candidates.map { java.io.File(it) }.firstOrNull { it.isFile }
        if (file == null) {
            toast("没找到 google_drive.json，放 Download 文件夹再试"); return
        }
        runCatching {
            val o = org.json.JSONObject(file.readText())
            fun pick(vararg names: String) = names.firstNotNullOfOrNull { o.optString(it).ifBlank { null } } ?: ""
            val cur = settings.sources()
            settings.saveSources(cur.copy(
                driveClientId = pick("clientId", "client_id"),
                driveClientSecret = pick("clientSecret", "client_secret"),
                driveRefreshToken = pick("refreshToken", "refresh_token"),
                driveRootFolderId = pick("rootFolderId", "root_folder_id"),
            ))
        }.onSuccess { toast("Drive 配置已导入"); showHome() }
            .onFailure { toast("导入失败：${it.message}") }
    }

    override fun onPlayingChanged(playing: Boolean) {
        main.post { playButton?.text = if (playing) "⏸ 暂停" else "▶ 播放" }
    }
    override fun onEnded() { main.post {
        when {
            settings.repeatMode == 2 -> playCurrent()
            queueIndex < queue.lastIndex || settings.shuffle -> step(1)
            settings.repeatMode == 1 && queue.isNotEmpty() -> { queueIndex = 0; playCurrent() }
        }
    } }
    override fun onPlayerError(message: String) { main.post { setStatus("播放失败：$message") } }

    override fun onDestroy() {
        main.removeCallbacks(ticker)
        playback.release()
        io.shutdownNow()
        super.onDestroy()
    }
}
