package com.turkiptvplayer2027.app

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

enum class ContentCategory {
    LIVE, MOVIES, SERIES
}

data class MediaItemEntry(
    val title: String,
    val streamUrl: String,
    val isLive: Boolean
)

class MainActivity : AppCompatActivity() {

    private val liveM3uUrl = "https://tv-list.serlanhocamtekno2023.workers.dev/"
    private val moviesM3uUrl = "https://dearbulut.github.io/iptv/playlists/vod/movies.m3u"
    private val seriesM3uUrl = "https://dearbulut.github.io/iptv/playlists/vod/series.m3u"

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var leftPanel: LinearLayout
    private lateinit var listView: ListView
    private lateinit var statusText: TextView
    private lateinit var timeshiftBadge: TextView

    private lateinit var btnLive: Button
    private lateinit var btnMovies: Button
    private lateinit var btnSeries: Button

    private var currentCategory = ContentCategory.LIVE
    private var currentIndex = 0
    private var hasStartedInitialLiveStream = false

    private val liveChannels = mutableListOf<MediaItemEntry>()
    private val movieItems = mutableListOf<MediaItemEntry>()
    private val seriesItems = mutableListOf<MediaItemEntry>()

    private val handler = Handler(Looper.getMainLooper())
    private val window = Timeline.Window()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        playerView = findViewById(R.id.player_view)
        leftPanel = findViewById(R.id.left_panel)
        listView = findViewById(R.id.channel_list)
        statusText = findViewById(R.id.status_text)
        timeshiftBadge = findViewById(R.id.timeshift_badge)

        btnLive = findViewById(R.id.btn_cat_live)
        btnMovies = findViewById(R.id.btn_cat_movies)
        btnSeries = findViewById(R.id.btn_cat_series)

        btnLive.setOnClickListener {
            switchCategory(ContentCategory.LIVE)
            if (liveChannels.isEmpty()) {
                fetchM3uPlaylist(liveM3uUrl, ContentCategory.LIVE)
            }
        }
        btnMovies.setOnClickListener {
            switchCategory(ContentCategory.MOVIES)
            if (movieItems.isEmpty()) {
                fetchM3uPlaylist(moviesM3uUrl, ContentCategory.MOVIES)
            }
        }
        btnSeries.setOnClickListener {
            switchCategory(ContentCategory.SERIES)
            if (seriesItems.isEmpty()) {
                fetchM3uPlaylist(seriesM3uUrl, ContentCategory.SERIES)
            }
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            val list = getCurrentList()
            if (position in list.indices) {
                currentIndex = position
                playMedia(list[position])
            }
        }

        switchCategory(ContentCategory.LIVE, autoSelectFirst = false)
        listView.requestFocus()

        fetchM3uPlaylist(liveM3uUrl, ContentCategory.LIVE)
        fetchM3uPlaylist(moviesM3uUrl, ContentCategory.MOVIES)
        fetchM3uPlaylist(seriesM3uUrl, ContentCategory.SERIES)
    }

    private fun getCurrentList(): List<MediaItemEntry> = when (currentCategory) {
        ContentCategory.LIVE -> liveChannels
        ContentCategory.MOVIES -> movieItems
        ContentCategory.SERIES -> seriesItems
    }

    private fun switchCategory(category: ContentCategory, autoSelectFirst: Boolean = false) {
        currentCategory = category
        currentIndex = 0

        btnLive.setBackgroundColor(if (category == ContentCategory.LIVE) Color.parseColor("#B71C1C") else Color.parseColor("#2C2C2C"))
        btnMovies.setBackgroundColor(if (category == ContentCategory.MOVIES) Color.parseColor("#B71C1C") else Color.parseColor("#2C2C2C"))
        btnSeries.setBackgroundColor(if (category == ContentCategory.SERIES) Color.parseColor("#B71C1C") else Color.parseColor("#2C2C2C"))

        refreshListAdapter()

        if (autoSelectFirst) {
            val list = getCurrentList()
            if (list.isNotEmpty()) {
                playMedia(list[0])
            }
        }
    }

    private fun refreshListAdapter() {
        val list = getCurrentList()
        val titles = if (list.isEmpty()) {
            listOf("Liste yükleniyor veya boş...")
        } else {
            list.map { it.title }
        }

        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, titles) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.setTextColor(Color.WHITE)
                view.textSize = 16f
                return view
            }
        }
        listView.adapter = adapter
    }

    private fun fetchM3uPlaylist(m3uUrl: String, targetCategory: ContentCategory) {
        val label = when (targetCategory) {
            ContentCategory.LIVE -> "Canlı TV"
            ContentCategory.MOVIES -> "Film"
            ContentCategory.SERIES -> "Dizi"
        }
        val isLiveCategory = targetCategory == ContentCategory.LIVE

        runOnUiThread {
            statusText.visibility = View.VISIBLE
            statusText.text = "$label listesi güncelleniyor..."
        }

        Thread {
            try {
                val url = URL(m3uUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "TurkIPTVPlayer2027/1.0")
                }

                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                    val parsed = parseM3uLines(reader.readLines(), isLive = isLiveCategory)
                    reader.close()

                    runOnUiThread {
                        when (targetCategory) {
                            ContentCategory.LIVE -> {
                                liveChannels.clear()
                                liveChannels.addAll(parsed)
                                if (parsed.isNotEmpty() && !hasStartedInitialLiveStream && player != null) {
                                    hasStartedInitialLiveStream = true
                                    currentIndex = 0
                                    playMedia(parsed[0])
                                }
                            }
                            ContentCategory.MOVIES -> {
                                movieItems.clear()
                                movieItems.addAll(parsed)
                            }
                            ContentCategory.SERIES -> {
                                seriesItems.clear()
                                seriesItems.addAll(parsed)
                            }
                        }

                        if (currentCategory == targetCategory) {
                            refreshListAdapter()
                        }
                        statusText.text = "$label: ${parsed.size} içerik yüklendi"
                        handler.postDelayed({ statusText.visibility = View.GONE }, 3000L)
                    }
                } else {
                    runOnUiThread {
                        statusText.text = "$label listesi alınamadı (Kod: ${conn.responseCode})"
                    }
                }
                conn.disconnect()
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "$label bağlantı hatası"
                }
            }
        }.start()
    }

    private fun parseM3uLines(lines: List<String>, isLive: Boolean): List<MediaItemEntry> {
        val result = mutableListOf<MediaItemEntry>()
        var pendingTitle: String? = null

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val commaIdx = line.lastIndexOf(',')
                pendingTitle = if (commaIdx != -1 && commaIdx + 1 < line.length) {
                    line.substring(commaIdx + 1).trim()
                } else {
                    "Bilinmeyen İçerik"
                }
            } else if (!line.startsWith("#")) {
                val title = pendingTitle ?: "İçerik ${result.size + 1}"
                result.add(MediaItemEntry(title = title, streamUrl = line, isLive = isLive))
                pendingTitle = null
            }
        }
        return result
    }

    @OptIn(UnstableApi::class)
    private fun initializePlayer() {
        player = ExoPlayer.Builder(this)
            .setSeekBackIncrementMs(60_000L)
            .setSeekForwardIncrementMs(60_000L)
            .build()
            .also { exoPlayer ->
                playerView.player = exoPlayer

                exoPlayer.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        updateTimeshiftStatus()
                    }
                })

                if (currentCategory == ContentCategory.LIVE && liveChannels.isNotEmpty()) {
                    hasStartedInitialLiveStream = true
                    playMedia(liveChannels[currentIndex.coerceIn(0, liveChannels.lastIndex)])
                }
            }

        startStatusUpdater()
    }

    @OptIn(UnstableApi::class)
    private fun playMedia(item: MediaItemEntry) {
        val mediaItem = MediaItem.fromUri(item.streamUrl)
        player?.setMediaItem(mediaItem)
        player?.prepare()
        player?.playWhenReady = true
        updateTimeshiftStatus()
    }

    private fun seekByOffset(offsetMs: Long) {
        val exo = player ?: return
        if (!exo.isCurrentMediaItemSeekable) {
            Toast.makeText(this, "Bu yayın kaynağı geriye sarmayı desteklemiyor", Toast.LENGTH_SHORT).show()
            return
        }

        val max24HoursMs = TimeUnit.HOURS.toMillis(24)
        val duration = exo.duration.coerceAtLeast(0L)
        val targetPosition = (exo.currentPosition + offsetMs).coerceIn(0L, duration)

        if (duration > 0 && (duration - targetPosition) > max24HoursMs) {
            exo.seekTo(duration - max24HoursMs)
        } else {
            exo.seekTo(targetPosition)
        }

        playerView.showController()
        updateTimeshiftStatus()
    }

    private fun jumpToLive() {
        player?.seekToDefaultPosition()
        playerView.showController()
        updateTimeshiftStatus()
        Toast.makeText(this, "Canlı yayına dönüldü", Toast.LENGTH_SHORT).show()
    }

    private fun updateTimeshiftStatus() {
        val exo = player ?: return
        val timeline = exo.currentTimeline
        if (timeline.isEmpty) return

        timeline.getWindow(exo.currentMediaItemIndex, window)
        if (!window.isLive) {
            timeshiftBadge.text = "VOD / ARŞİV"
            timeshiftBadge.setTextColor(Color.YELLOW)
            return
        }

        val behindLiveMs = (exo.duration - exo.currentPosition).coerceAtLeast(0L)
        if (behindLiveMs < 15_000L) {
            timeshiftBadge.text = "● CANLI"
            timeshiftBadge.setTextColor(Color.parseColor("#4CAF50"))
        } else {
            val hours = TimeUnit.MILLISECONDS.toHours(behindLiveMs)
            val minutes = TimeUnit.MILLISECONDS.toMinutes(behindLiveMs) % 60
            timeshiftBadge.text = String.format("⏪ -%02d sa %02d dk geride (Canlı için 0)", hours, minutes)
            timeshiftBadge.setTextColor(Color.parseColor("#FF9800"))
        }
    }

    private fun startStatusUpdater() {
        handler.post(object : Runnable {
            override fun run() {
                updateTimeshiftStatus()
                handler.postDelayed(this, 1000L)
            }
        })
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val isMenuOpen = leftPanel.visibility == View.VISIBLE
        val currentList = getCurrentList()

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isMenuOpen) {
                    leftPanel.visibility = View.GONE
                    playerView.requestFocus()
                    return true
                } else {
                    seekByOffset(60_000L)
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!isMenuOpen) {
                    seekByOffset(-60_000L)
                    return true
                }
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekByOffset(-300_000L)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekByOffset(300_000L)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!isMenuOpen) {
                    seekByOffset(900_000L)
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!isMenuOpen) {
                    seekByOffset(-900_000L)
                    return true
                }
            }
            KeyEvent.KEYCODE_0 -> {
                jumpToLive()
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_UP -> {
                if (currentList.isNotEmpty()) {
                    currentIndex = (currentIndex + 1) % currentList.size
                    playMedia(currentList[currentIndex])
                    listView.setSelection(currentIndex)
                }
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                if (currentList.isNotEmpty()) {
                    currentIndex = if (currentIndex - 1 < 0) currentList.size - 1 else currentIndex - 1
                    playMedia(currentList[currentIndex])
                    listView.setSelection(currentIndex)
                }
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (leftPanel.visibility == View.GONE) {
            leftPanel.visibility = View.VISIBLE
            listView.requestFocus()
        } else {
            super.onBackPressed()
        }
    }

    override fun onStart() {
        super.onStart()
        initializePlayer()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }
}
