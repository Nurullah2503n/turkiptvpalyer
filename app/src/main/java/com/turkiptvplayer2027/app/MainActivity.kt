package com.turkiptvplayer2027.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
    val groupTitle: String,
    val isLive: Boolean,
    val userAgent: String? = null,
    val referer: String? = null
)

class MainActivity : AppCompatActivity() {

    private val liveM3uUrl = "https://tv-list.serlanhocamtekno2023.workers.dev/"
    private val moviesM3uUrl = "https://dearbulut.github.io/iptv/playlists/vod/movies.m3u"
    private val seriesM3uUrl = "https://dearbulut.github.io/iptv/playlists/vod/series.m3u"

    private val defaultUserAgent =
        "Mozilla/5.0 (Linux; Android 14; SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private var player: ExoPlayer? = null
    private lateinit var rootContainer: LinearLayout
    private lateinit var playerContainer: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var leftPanel: LinearLayout
    private lateinit var categoryScroll: HorizontalScrollView
    private lateinit var categoryChipsContainer: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var listView: ListView
    private lateinit var statusText: TextView
    private lateinit var timeshiftBadge: TextView
    private lateinit var nowPlayingLabel: TextView

    private lateinit var btnLive: Button
    private lateinit var btnMovies: Button
    private lateinit var btnSeries: Button
    private lateinit var btnFavorites: Button
    private lateinit var btnRefreshAll: Button

    private var currentMainTab = ContentCategory.LIVE
    private var selectedLiveGroup = "TÜMÜ"
    private var showOnlyFavorites = false
    private var searchQuery = ""
    private var currentIndex = 0
    private var currentPlayingItem: MediaItemEntry? = null

    private val allLiveChannels = mutableListOf<MediaItemEntry>()
    private val movieItems = mutableListOf<MediaItemEntry>()
    private val seriesItems = mutableListOf<MediaItemEntry>()
    private val displayedList = mutableListOf<MediaItemEntry>()
    private val favoriteUrls = linkedSetOf<String>()
    private val resumePositions = mutableMapOf<String, Long>()

    private val handler = Handler(Looper.getMainLooper())
    private val window = Timeline.Window()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_main)
            loadSavedPrefs()
            bindViews()
            applyResponsiveLayout(resources.configuration.orientation)
            setupListeners()
            switchMainTab(ContentCategory.LIVE)
            listView.requestFocus()
            refreshAllPlaylists()
        } catch (e: Exception) {
            Toast.makeText(this, "Başlatma hatası: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.root_container)
        playerContainer = findViewById(R.id.player_container)
        playerView = findViewById(R.id.player_view)
        leftPanel = findViewById(R.id.left_panel)
        categoryScroll = findViewById(R.id.category_scroll)
        categoryChipsContainer = findViewById(R.id.category_chips_container)
        searchInput = findViewById(R.id.search_input)
        listView = findViewById(R.id.channel_list)
        statusText = findViewById(R.id.status_text)
        timeshiftBadge = findViewById(R.id.timeshift_badge)
        nowPlayingLabel = findViewById(R.id.now_playing_label)

        btnLive = findViewById(R.id.btn_cat_live)
        btnMovies = findViewById(R.id.btn_cat_movies)
        btnSeries = findViewById(R.id.btn_cat_series)
        btnFavorites = findViewById(R.id.btn_favorites)
        btnRefreshAll = findViewById(R.id.btn_refresh_all)
    }

    private fun setupListeners() {
        btnLive.setOnClickListener {
            showOnlyFavorites = false
            switchMainTab(ContentCategory.LIVE)
            if (allLiveChannels.isEmpty()) fetchM3uPlaylist(liveM3uUrl, ContentCategory.LIVE)
        }
        btnMovies.setOnClickListener {
            showOnlyFavorites = false
            switchMainTab(ContentCategory.MOVIES)
            if (movieItems.isEmpty()) fetchM3uPlaylist(moviesM3uUrl, ContentCategory.MOVIES)
        }
        btnSeries.setOnClickListener {
            showOnlyFavorites = false
            switchMainTab(ContentCategory.SERIES)
            if (seriesItems.isEmpty()) fetchM3uPlaylist(seriesM3uUrl, ContentCategory.SERIES)
        }
        btnFavorites.setOnClickListener {
            showOnlyFavorites = !showOnlyFavorites
            btnFavorites.setBackgroundColor(
                if (showOnlyFavorites) Color.parseColor("#FFB300") else Color.parseColor("#252B3B")
            )
            rebuildDisplayedList()
        }
        btnRefreshAll.setOnClickListener {
            refreshAllPlaylists()
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                rebuildDisplayedList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        listView.setOnItemClickListener { _, _, position, _ ->
            if (position in displayedList.indices) {
                currentIndex = position
                playMedia(displayedList[position])
            }
        }

        listView.setOnItemLongClickListener { _, _, position, _ ->
            if (position in displayedList.indices) {
                toggleFavorite(displayedList[position])
            }
            true
        }
    }

    private fun refreshAllPlaylists() {
        fetchM3uPlaylist(liveM3uUrl, ContentCategory.LIVE)
        fetchM3uPlaylist(moviesM3uUrl, ContentCategory.MOVIES)
        fetchM3uPlaylist(seriesM3uUrl, ContentCategory.SERIES)
    }

    private fun loadSavedPrefs() {
        try {
            val prefs = getSharedPreferences("turk_iptv_2027_prefs", Context.MODE_PRIVATE)
            prefs.getStringSet("favorites", emptySet())?.let {
                favoriteUrls.clear()
                favoriteUrls.addAll(it)
            }
            prefs.all.forEach { (k, v) ->
                if (k.startsWith("pos_") && v is Long) {
                    resumePositions[k.removePrefix("pos_")] = v
                }
            }
        } catch (_: Throwable) {}
    }

    private fun saveResumePosition(url: String, posMs: Long) {
        if (posMs > 10_000L) {
            try {
                val safeKey = "pos_" + url.hashCode().toString()
                resumePositions[safeKey] = posMs
                getSharedPreferences("turk_iptv_2027_prefs", Context.MODE_PRIVATE)
                    .edit().putLong(safeKey, posMs).apply()
            } catch (_: Throwable) {}
        }
    }

    private fun toggleFavorite(item: MediaItemEntry) {
        val added = if (favoriteUrls.contains(item.streamUrl)) {
            favoriteUrls.remove(item.streamUrl)
            false
        } else {
            favoriteUrls.add(item.streamUrl)
            true
        }
        try {
            getSharedPreferences("turk_iptv_2027_prefs", Context.MODE_PRIVATE)
                .edit().putStringSet("favorites", favoriteUrls.toSet()).apply()
        } catch (_: Throwable) {}
        Toast.makeText(
            this,
            if (added) "Favorilere eklendi: ${item.title}" else "Favorilerden çıkarıldı: ${item.title}",
            Toast.LENGTH_SHORT
        ).show()
        rebuildDisplayedList()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout(newConfig.orientation)
    }

    private fun applyResponsiveLayout(orientation: Int) {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape) {
            rootContainer.orientation = LinearLayout.HORIZONTAL
            rootContainer.removeAllViews()
            rootContainer.addView(leftPanel)
            rootContainer.addView(playerContainer)

            val panelWidth = (340 * resources.displayMetrics.density).toInt()
            leftPanel.layoutParams = LinearLayout.LayoutParams(
                panelWidth,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            playerContainer.layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
            )
        } else {
            rootContainer.orientation = LinearLayout.VERTICAL
            rootContainer.removeAllViews()
            rootContainer.addView(playerContainer)
            rootContainer.addView(leftPanel)

            val playerHeight = (230 * resources.displayMetrics.density).toInt()
            playerContainer.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                playerHeight
            )
            leftPanel.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
    }

    private fun switchMainTab(tab: ContentCategory) {
        currentMainTab = tab
        currentIndex = 0

        btnLive.setBackgroundColor(if (tab == ContentCategory.LIVE) Color.parseColor("#D32F2F") else Color.parseColor("#232836"))
        btnMovies.setBackgroundColor(if (tab == ContentCategory.MOVIES) Color.parseColor("#D32F2F") else Color.parseColor("#232836"))
        btnSeries.setBackgroundColor(if (tab == ContentCategory.SERIES) Color.parseColor("#D32F2F") else Color.parseColor("#232836"))

        categoryScroll.visibility = if (tab == ContentCategory.LIVE) View.VISIBLE else View.GONE
        rebuildDisplayedList()
    }

    private fun buildLiveCategoryChips() {
        categoryChipsContainer.removeAllViews()
        val groups = linkedSetOf("TÜMÜ")
        allLiveChannels.forEach { entry ->
            if (entry.groupTitle.isNotBlank()) {
                groups.add(entry.groupTitle)
            }
        }

        for (groupName in groups) {
            val chip = Button(this).apply {
                text = groupName
                textSize = 11f
                isAllCaps = false
                setTextColor(Color.WHITE)
                isFocusable = true
                setPadding(22, 6, 22, 6)
                setBackgroundColor(
                    if (groupName == selectedLiveGroup) Color.parseColor("#D32F2F")
                    else Color.parseColor("#2A3142")
                )
                val params = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    (36 * resources.displayMetrics.density).toInt()
                )
                params.marginEnd = 8
                layoutParams = params

                setOnClickListener {
                    selectedLiveGroup = groupName
                    buildLiveCategoryChips()
                    rebuildDisplayedList()
                }
            }
            categoryChipsContainer.addView(chip)
        }
    }

    private fun rebuildDisplayedList() {
        val baseList = when (currentMainTab) {
            ContentCategory.LIVE -> {
                if (selectedLiveGroup == "TÜMÜ") allLiveChannels
                else allLiveChannels.filter { it.groupTitle.equals(selectedLiveGroup, ignoreCase = true) }
            }
            ContentCategory.MOVIES -> movieItems
            ContentCategory.SERIES -> seriesItems
        }

        val filtered = baseList.filter { item ->
            val matchesFav = !showOnlyFavorites || favoriteUrls.contains(item.streamUrl)
            val matchesQuery = searchQuery.isEmpty() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.groupTitle.contains(searchQuery, ignoreCase = true)
            matchesFav && matchesQuery
        }

        displayedList.clear()
        displayedList.addAll(filtered)
        currentIndex = 0
        refreshListAdapter()
    }

    private fun refreshListAdapter() {
        val displayRows = if (displayedList.isEmpty()) {
            listOf("Liste yükleniyor veya eşleşen içerik bulunamadı...")
        } else {
            displayedList.map { item ->
                val star = if (favoriteUrls.contains(item.streamUrl)) "★ " else ""
                if (item.isLive && selectedLiveGroup == "TÜMÜ") {
                    "$star[${item.groupTitle}]  ${item.title}"
                } else {
                    "$star${item.title}"
                }
            }
        }

        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, displayRows) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.setTextColor(Color.WHITE)
                view.textSize = 15f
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
            if (!isFinishing && !isDestroyed) {
                statusText.visibility = View.VISIBLE
                statusText.text = "$label listesi güncelleniyor..."
            }
        }

        Thread {
            try {
                val conn = (URL(m3uUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 25_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", defaultUserAgent)
                    setRequestProperty("Accept", "*/*")
                }

                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                    val parsed = parseM3uLines(reader.readLines(), isLive = isLiveCategory)
                    reader.close()

                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        when (targetCategory) {
                            ContentCategory.LIVE -> {
                                allLiveChannels.clear()
                                allLiveChannels.addAll(parsed)
                                selectedLiveGroup = "TÜMÜ"
                                buildLiveCategoryChips()
                                if (currentMainTab == ContentCategory.LIVE) rebuildDisplayedList()
                            }
                            ContentCategory.MOVIES -> {
                                movieItems.clear()
                                movieItems.addAll(parsed)
                                if (currentMainTab == ContentCategory.MOVIES) rebuildDisplayedList()
                            }
                            ContentCategory.SERIES -> {
                                seriesItems.clear()
                                seriesItems.addAll(parsed)
                                if (currentMainTab == ContentCategory.SERIES) rebuildDisplayedList()
                            }
                        }

                        statusText.text = "$label: ${parsed.size} içerik yüklendi"
                        handler.postDelayed({
                            if (!isFinishing && !isDestroyed) statusText.visibility = View.GONE
                        }, 3000L)
                    }
                } else {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            statusText.text = "$label listesi alınamadı (HTTP ${conn.responseCode})"
                        }
                    }
                }
                conn.disconnect()
            } catch (e: Throwable) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        statusText.text = "$label bağlantı hatası: ${e.localizedMessage ?: "Ağ hatası"}"
                    }
                }
            }
        }.start()
    }

    private fun extractGroupTitle(extinfLine: String): String {
        val marker = "group-title=\""
        val idx = extinfLine.indexOf(marker, ignoreCase = true)
        if (idx == -1) return "Genel"
        val start = idx + marker.length
        val end = extinfLine.indexOf('"', start)
        if (end <= start) return "Genel"
        val value = extinfLine.substring(start, end).trim()
        return if (value.isEmpty()) "Genel" else value
    }

    private fun parseM3uLines(lines: List<String>, isLive: Boolean): List<MediaItemEntry> {
        val result = mutableListOf<MediaItemEntry>()
        var pendingTitle: String? = null
        var pendingGroup = "Genel"
        var pendingUserAgent: String? = null
        var pendingReferer: String? = null

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingGroup = extractGroupTitle(line)
                    val commaIdx = line.lastIndexOf(',')
                    pendingTitle = if (commaIdx != -1 && commaIdx + 1 < line.length) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        "Kanal ${result.size + 1}"
                    }
                }
                line.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) -> {
                    pendingUserAgent = line.substringAfter("=").trim()
                }
                line.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true) -> {
                    pendingReferer = line.substringAfter("=").trim()
                }
                !line.startsWith("#") -> {
                    var cleanUrl = line
                    var inlineUa = pendingUserAgent
                    var inlineRef = pendingReferer

                    if (line.contains("|")) {
                        val parts = line.split("|", limit = 2)
                        cleanUrl = parts[0].trim()
                        val params = parts[1].split("&")
                        for (p in params) {
                            when {
                                p.startsWith("User-Agent=", ignoreCase = true) ->
                                    inlineUa = p.substringAfter("=").trim()
                                p.startsWith("Referer=", ignoreCase = true) ->
                                    inlineRef = p.substringAfter("=").trim()
                            }
                        }
                    }

                    val title = pendingTitle ?: "İçerik ${result.size + 1}"
                    result.add(
                        MediaItemEntry(
                            title = title,
                            streamUrl = cleanUrl,
                            groupTitle = pendingGroup,
                            isLive = isLive,
                            userAgent = inlineUa,
                            referer = inlineRef
                        )
                    )
                    pendingTitle = null
                    pendingGroup = "Genel"
                    pendingUserAgent = null
                    pendingReferer = null
                }
            }
        }
        return result
    }

    @OptIn(UnstableApi::class)
    private fun buildExoPlayer(userAgent: String?, referer: String?): ExoPlayer {
        val headers = mutableMapOf<String, String>()
        if (!referer.isNullOrBlank()) {
            headers["Referer"] = referer
        }

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent ?: defaultUserAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setDefaultRequestProperties(headers)

        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
            .setSeekBackIncrementMs(60_000L)
            .setSeekForwardIncrementMs(60_000L)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun ensurePlayerReady(userAgent: String? = null, referer: String? = null): ExoPlayer? {
        if (isFinishing || isDestroyed) return null
        return try {
            if (player == null) {
                player = buildExoPlayer(userAgent, referer).also { exoPlayer ->
                    playerView.player = exoPlayer
                    exoPlayer.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            updateTimeshiftStatus()
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            if (!isFinishing && !isDestroyed) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Yayın açılamadı (${error.errorCodeName})",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    })
                }
                startStatusUpdater()
            }
            player
        } catch (t: Throwable) {
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, "Oynatıcı başlatılamadı: ${t.localizedMessage ?: "Bilinmeyen hata"}", Toast.LENGTH_LONG).show()
            }
            null
        }
    }

    @OptIn(UnstableApi::class)
    private fun playMedia(item: MediaItemEntry) {
        if (isFinishing || isDestroyed) return
        try {
            player?.let { currentExo ->
                currentPlayingItem?.let { prev ->
                    if (!prev.isLive && currentExo.currentPosition > 0L) {
                        saveResumePosition(prev.streamUrl, currentExo.currentPosition)
                    }
                }
            }

            currentPlayingItem = item
            nowPlayingLabel.text = item.title

            if (!item.userAgent.isNullOrBlank() || !item.referer.isNullOrBlank()) {
                player?.release()
                player = null
            }

            val activePlayer = ensurePlayerReady(item.userAgent, item.referer) ?: return

            val mediaBuilder = MediaItem.Builder().setUri(item.streamUrl)
            if (item.streamUrl.contains(".m3u8", ignoreCase = true)) {
                mediaBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }

            val savedPos = if (!item.isLive) resumePositions["pos_" + item.streamUrl.hashCode().toString()] ?: 0L else 0L
            if (savedPos > 10_000L) {
                AlertDialog.Builder(this)
                    .setTitle("Kaldığınız Yerden Devam Et")
                    .setMessage("${item.title} içeriğinde kaldığınız yerden devam etmek ister misiniz?")
                    .setPositiveButton("Devam Et") { _, _ ->
                        activePlayer.setMediaItem(mediaBuilder.build())
                        activePlayer.seekTo(savedPos)
                        activePlayer.prepare()
                        activePlayer.playWhenReady = true
                    }
                    .setNegativeButton("Baştan") { _, _ ->
                        activePlayer.setMediaItem(mediaBuilder.build())
                        activePlayer.prepare()
                        activePlayer.playWhenReady = true
                    }
                    .show()
            } else {
                activePlayer.setMediaItem(mediaBuilder.build())
                activePlayer.prepare()
                activePlayer.playWhenReady = true
            }
            updateTimeshiftStatus()
        } catch (t: Throwable) {
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, "Oynatıcı başlatılamadı: ${t.localizedMessage ?: "Hata"}", Toast.LENGTH_SHORT).show()
            }
        }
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
        handler.removeCallbacksAndMessages(null)
        handler.post(object : Runnable {
            override fun run() {
                updateTimeshiftStatus()
                handler.postDelayed(this, 1000L)
            }
        })
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val isMenuOpen = leftPanel.visibility == View.VISIBLE

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isMenuOpen && listView.hasFocus()) {
                    leftPanel.visibility = View.GONE
                    playerView.requestFocus()
                    return true
                } else if (!isMenuOpen) {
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
                if (displayedList.isNotEmpty()) {
                    currentIndex = (currentIndex + 1) % displayedList.size
                    playMedia(displayedList[currentIndex])
                    listView.setSelection(currentIndex)
                }
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                if (displayedList.isNotEmpty()) {
                    currentIndex = if (currentIndex - 1 < 0) displayedList.size - 1 else currentIndex - 1
                    playMedia(displayedList[currentIndex])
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
        ensurePlayerReady()
    }

    override fun onStop() {
        super.onStop()
        player?.let { currentExo ->
            currentPlayingItem?.let { item ->
                if (!item.isLive && currentExo.currentPosition > 0L) {
                    saveResumePosition(item.streamUrl, currentExo.currentPosition)
                }
            }
        }
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }
}
