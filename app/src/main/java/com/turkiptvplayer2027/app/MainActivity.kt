package com.turkiptvplayer2027.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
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
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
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
    val referer: String? = null,
    val isCustomAdded: Boolean = false
)

data class CustomSourceEntry(
    val id: String,
    val title: String,
    val url: String,
    val category: ContentCategory,
    val isPlaylist: Boolean,
    val groupTitle: String = "Özel M3U8",
    val userAgent: String? = null,
    val referer: String? = null
)

class MainActivity : AppCompatActivity() {

    private val liveM3uUrl = "https://tv-list.serlanhocamtekno2023.workers.dev/"
    private val moviesM3uUrl = "https://dearbulut.github.io/iptv/playlists/vod/movies.m3u"
    private val seriesM3uUrl = "https://dearbulut.github.io/iptv/playlists/vod/series.m3u"

    private val defaultUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private var player: ExoPlayer? = null
    private var activePlayerUserAgent: String? = null
    private var activePlayerReferer: String? = null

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

    private lateinit var btnAddM3u8: Button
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

    private val baseLiveChannels = mutableListOf<MediaItemEntry>()
    private val baseMovieItems = mutableListOf<MediaItemEntry>()
    private val baseSeriesItems = mutableListOf<MediaItemEntry>()
    private val customSources = mutableListOf<CustomSourceEntry>()
    private val customDirectItems = mutableListOf<MediaItemEntry>()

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
            rebuildCustomDirectItems()
            mergeCategoryItems(ContentCategory.LIVE)
            mergeCategoryItems(ContentCategory.MOVIES)
            mergeCategoryItems(ContentCategory.SERIES)
            switchMainTab(ContentCategory.LIVE)
            listView.requestFocus()
            refreshAllPlaylists()
        } catch (t: Throwable) {
            Toast.makeText(this, "Başlatma hatası: ${t.localizedMessage ?: "Hata"}", Toast.LENGTH_LONG).show()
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

        btnAddM3u8 = findViewById(R.id.btn_add_m3u8)
        btnLive = findViewById(R.id.btn_cat_live)
        btnMovies = findViewById(R.id.btn_cat_movies)
        btnSeries = findViewById(R.id.btn_cat_series)
        btnFavorites = findViewById(R.id.btn_favorites)
        btnRefreshAll = findViewById(R.id.btn_refresh_all)
    }

    private fun setupListeners() {
        btnAddM3u8.setOnClickListener {
            showAddM3u8Dialog()
        }
        btnLive.setOnClickListener {
            showOnlyFavorites = false
            switchMainTab(ContentCategory.LIVE)
            if (baseLiveChannels.isEmpty()) fetchM3uPlaylist(liveM3uUrl, ContentCategory.LIVE)
        }
        btnMovies.setOnClickListener {
            showOnlyFavorites = false
            switchMainTab(ContentCategory.MOVIES)
            if (baseMovieItems.isEmpty()) fetchM3uPlaylist(moviesM3uUrl, ContentCategory.MOVIES)
        }
        btnSeries.setOnClickListener {
            showOnlyFavorites = false
            switchMainTab(ContentCategory.SERIES)
            if (baseSeriesItems.isEmpty()) fetchM3uPlaylist(seriesM3uUrl, ContentCategory.SERIES)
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
                val item = displayedList[position]
                if (item.isCustomAdded) {
                    showCustomItemOptions(item)
                } else {
                    toggleFavorite(item)
                }
            }
            true
        }
    }

    private fun showAddM3u8Dialog() {
        if (isFinishing || isDestroyed) return

        val pad = (16 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        val etTitle = EditText(this).apply {
            hint = "Yayın veya Liste Adı (ör. Özel Kanal / Spor M3U8)"
            singleLine = true
        }
        val etUrl = EditText(this).apply {
            hint = "M3U / M3U8 / Stream Linki (https://...)"
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            singleLine = true
        }
        val etGroup = EditText(this).apply {
            hint = "Kategori Adı (ör. Özel M3U8, Spor, Sinema)"
            setText("Özel M3U8")
            singleLine = true
        }
        val etUserAgent = EditText(this).apply {
            hint = "Özel User-Agent (opsiyonel)"
            singleLine = true
        }
        val etReferer = EditText(this).apply {
            hint = "Özel Referer (opsiyonel)"
            singleLine = true
        }
        val cbIsPlaylist = CheckBox(this).apply {
            text = "Bu adres çoklu kanal/içerik içeren bir M3U/M3U8 listesidir"
            isChecked = true
        }

        val rgCategory = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val rbLive = RadioButton(this).apply { text = "Canlı TV"; id = View.generateViewId(); isChecked = true }
        val rbMovies = RadioButton(this).apply { text = "Film"; id = View.generateViewId() }
        val rbSeries = RadioButton(this).apply { text = "Dizi"; id = View.generateViewId() }
        rgCategory.addView(rbLive)
        rgCategory.addView(rbMovies)
        rgCategory.addView(rbSeries)

        container.addView(etTitle)
        container.addView(etUrl)
        container.addView(etGroup)
        container.addView(etUserAgent)
        container.addView(etReferer)
        container.addView(cbIsPlaylist)
        container.addView(rgCategory)

        AlertDialog.Builder(this)
            .setTitle("M3U / M3U8 Bağlantısı Ekle")
            .setView(container)
            .setPositiveButton("Kaydet ve Yükle") { _, _ ->
                val rawUrl = etUrl.text.toString().trim()
                if (rawUrl.isEmpty() || (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true))) {
                    Toast.makeText(this, "Geçerli bir http:// veya https:// bağlantısı girin", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val chosenCategory = when (rgCategory.checkedRadioButtonId) {
                    rbMovies.id -> ContentCategory.MOVIES
                    rbSeries.id -> ContentCategory.SERIES
                    else -> ContentCategory.LIVE
                }
                val titleText = etTitle.text.toString().trim().ifEmpty {
                    if (cbIsPlaylist.isChecked) "Özel M3U8 Listesi" else "Özel M3U8 Yayın"
                }
                val groupText = etGroup.text.toString().trim().ifEmpty { "Özel M3U8" }
                val uaText = etUserAgent.text.toString().trim().ifEmpty { null }
                val refText = etReferer.text.toString().trim().ifEmpty { null }

                val entry = CustomSourceEntry(
                    id = System.currentTimeMillis().toString(),
                    title = titleText,
                    url = rawUrl,
                    category = chosenCategory,
                    isPlaylist = cbIsPlaylist.isChecked,
                    groupTitle = groupText,
                    userAgent = uaText,
                    referer = refText
                )
                customSources.add(entry)
                saveCustomSources()
                rebuildCustomDirectItems()
                mergeCategoryItems(chosenCategory)
                switchMainTab(chosenCategory)
                if (entry.isPlaylist) {
                    fetchSingleCustomPlaylist(entry)
                } else {
                    val directItem = MediaItemEntry(
                        title = entry.title,
                        streamUrl = entry.url,
                        groupTitle = entry.groupTitle,
                        isLive = entry.category == ContentCategory.LIVE,
                        userAgent = entry.userAgent,
                        referer = entry.referer,
                        isCustomAdded = true
                    )
                    playMedia(directItem)
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showCustomItemOptions(item: MediaItemEntry) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setItems(arrayOf("Favorilere Ekle / Çıkar", "Eklenen Özel Kaynakları Temizle")) { _, which ->
                if (which == 0) {
                    toggleFavorite(item)
                } else if (which == 1) {
                    customSources.clear()
                    saveCustomSources()
                    rebuildCustomDirectItems()
                    mergeCategoryItems(ContentCategory.LIVE)
                    mergeCategoryItems(ContentCategory.MOVIES)
                    mergeCategoryItems(ContentCategory.SERIES)
                    Toast.makeText(this, "Özel M3U8 kaynakları temizlendi", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun refreshAllPlaylists() {
        fetchM3uPlaylist(liveM3uUrl, ContentCategory.LIVE, isCustom = false)
        fetchM3uPlaylist(moviesM3uUrl, ContentCategory.MOVIES, isCustom = false)
        fetchM3uPlaylist(seriesM3uUrl, ContentCategory.SERIES, isCustom = false)
        customSources.filter { it.isPlaylist }.forEach { src ->
            fetchSingleCustomPlaylist(src)
        }
    }

    private fun fetchSingleCustomPlaylist(src: CustomSourceEntry) {
        fetchM3uPlaylist(
            m3uUrl = src.url,
            targetCategory = src.category,
            isCustom = true,
            overrideGroup = src.groupTitle,
            overrideUserAgent = src.userAgent,
            overrideReferer = src.referer
        )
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
                    resumePositions[k] = v
                }
            }
            val rawSources = prefs.getString("custom_sources_v1", "") ?: ""
            if (rawSources.isNotBlank()) {
                rawSources.split("\n").forEach { line ->
                    val cols = line.split("\t")
                    if (cols.size >= 5) {
                        val cat = when (cols[3]) {
                            "MOVIES" -> ContentCategory.MOVIES
                            "SERIES" -> ContentCategory.SERIES
                            else -> ContentCategory.LIVE
                        }
                        customSources.add(
                            CustomSourceEntry(
                                id = cols[0],
                                title = cols[1],
                                url = cols[2],
                                category = cat,
                                isPlaylist = cols[4] == "1",
                                groupTitle = cols.getOrNull(5)?.ifBlank { "Özel M3U8" } ?: "Özel M3U8",
                                userAgent = cols.getOrNull(6)?.ifBlank { null },
                                referer = cols.getOrNull(7)?.ifBlank { null }
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    private fun saveCustomSources() {
        try {
            val serialized = customSources.joinToString("\n") { s ->
                listOf(
                    s.id.replace("\t", " "),
                    s.title.replace("\t", " "),
                    s.url.replace("\t", " "),
                    s.category.name,
                    if (s.isPlaylist) "1" else "0",
                    s.groupTitle.replace("\t", " "),
                    (s.userAgent ?: "").replace("\t", " "),
                    (s.referer ?: "").replace("\t", " ")
                ).joinToString("\t")
            }
            getSharedPreferences("turk_iptv_2027_prefs", Context.MODE_PRIVATE)
                .edit().putString("custom_sources_v1", serialized).apply()
        } catch (_: Throwable) {}
    }

    private fun rebuildCustomDirectItems() {
        customDirectItems.clear()
        customSources.filter { !it.isPlaylist }.forEach { src ->
            customDirectItems.add(
                MediaItemEntry(
                    title = src.title,
                    streamUrl = src.url,
                    groupTitle = src.groupTitle,
                    isLive = src.category == ContentCategory.LIVE,
                    userAgent = src.userAgent,
                    referer = src.referer,
                    isCustomAdded = true
                )
            )
        }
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
        if (tab == ContentCategory.LIVE) {
            buildLiveCategoryChips()
        }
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
        if (!groups.contains(selectedLiveGroup)) {
            selectedLiveGroup = "TÜMÜ"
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

    private fun mergeCategoryItems(category: ContentCategory) {
        val combined = linkedMapOf<String, MediaItemEntry>()
        when (category) {
            ContentCategory.LIVE -> {
                baseLiveChannels.forEach { combined[it.streamUrl] = it }
                customDirectItems.filter { it.isLive }.forEach { combined[it.streamUrl] = it }
                allLiveChannels.clear()
                allLiveChannels.addAll(combined.values)
                if (currentMainTab == ContentCategory.LIVE) {
                    buildLiveCategoryChips()
                    rebuildDisplayedList()
                }
            }
            ContentCategory.MOVIES -> {
                baseMovieItems.forEach { combined[it.streamUrl] = it }
                customDirectItems.filter { !it.isLive }.forEach { combined[it.streamUrl] = it }
                movieItems.clear()
                movieItems.addAll(combined.values)
                if (currentMainTab == ContentCategory.MOVIES) {
                    rebuildDisplayedList()
                }
            }
            ContentCategory.SERIES -> {
                baseSeriesItems.forEach { combined[it.streamUrl] = it }
                seriesItems.clear()
                seriesItems.addAll(combined.values)
                if (currentMainTab == ContentCategory.SERIES) {
                    rebuildDisplayedList()
                }
            }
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
                val customTag = if (item.isCustomAdded) "[M3U8+] " else ""
                if (item.isLive && selectedLiveGroup == "TÜMÜ") {
                    "$star$customTag[${item.groupTitle}]  ${item.title}"
                } else {
                    "$star$customTag${item.title}"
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

    private fun fetchM3uPlaylist(
        m3uUrl: String,
        targetCategory: ContentCategory,
        isCustom: Boolean = false,
        overrideGroup: String? = null,
        overrideUserAgent: String? = null,
        overrideReferer: String? = null
    ) {
        val label = when (targetCategory) {
            ContentCategory.LIVE -> "Canlı TV"
            ContentCategory.MOVIES -> "Film"
            ContentCategory.SERIES -> "Dizi"
        }
        val isLiveCategory = targetCategory == ContentCategory.LIVE

        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                statusText.visibility = View.VISIBLE
                statusText.text = "$label M3U/M3U8 listesi yükleniyor..."
            }
        }

        Thread {
            try {
                val effectiveUa = overrideUserAgent ?: defaultUserAgent
                val conn = (URL(m3uUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 25_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", effectiveUa)
                    setRequestProperty("Accept", "*/*")
                    if (!overrideReferer.isNullOrBlank()) {
                        setRequestProperty("Referer", overrideReferer)
                    }
                }

                if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                    val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                    val parsed = parseM3uLines(
                        lines = reader.readLines(),
                        isLive = isLiveCategory,
                        defaultGroup = overrideGroup ?: "Genel",
                        defaultUa = overrideUserAgent,
                        defaultRef = overrideReferer,
                        isCustom = isCustom
                    )
                    reader.close()

                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        when (targetCategory) {
                            ContentCategory.LIVE -> {
                                if (!isCustom) {
                                    baseLiveChannels.clear()
                                    baseLiveChannels.addAll(parsed)
                                } else {
                                    baseLiveChannels.addAll(parsed)
                                }
                                mergeCategoryItems(ContentCategory.LIVE)
                            }
                            ContentCategory.MOVIES -> {
                                if (!isCustom) {
                                    baseMovieItems.clear()
                                    baseMovieItems.addAll(parsed)
                                } else {
                                    baseMovieItems.addAll(parsed)
                                }
                                mergeCategoryItems(ContentCategory.MOVIES)
                            }
                            ContentCategory.SERIES -> {
                                if (!isCustom) {
                                    baseSeriesItems.clear()
                                    baseSeriesItems.addAll(parsed)
                                } else {
                                    baseSeriesItems.addAll(parsed)
                                }
                                mergeCategoryItems(ContentCategory.SERIES)
                            }
                        }

                        statusText.text = "$label: ${parsed.size} yayın yüklendi"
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
            } catch (t: Throwable) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        statusText.text = "$label bağlantı hatası: ${t.localizedMessage ?: "Ağ hatası"}"
                    }
                }
            }
        }.start()
    }

    private fun extractGroupTitle(extinfLine: String, fallback: String): String {
        val marker = "group-title=\""
        val idx = extinfLine.indexOf(marker, ignoreCase = true)
        if (idx == -1) return fallback
        val start = idx + marker.length
        val end = extinfLine.indexOf('"', start)
        if (end <= start) return fallback
        val value = extinfLine.substring(start, end).trim()
        return if (value.isEmpty()) fallback else value
    }

    private fun parseM3uLines(
        lines: List<String>,
        isLive: Boolean,
        defaultGroup: String = "Genel",
        defaultUa: String? = null,
        defaultRef: String? = null,
        isCustom: Boolean = false
    ): List<MediaItemEntry> {
        val result = mutableListOf<MediaItemEntry>()
        var pendingTitle: String? = null
        var pendingGroup = defaultGroup
        var pendingUserAgent: String? = defaultUa
        var pendingReferer: String? = defaultRef

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingGroup = extractGroupTitle(line, defaultGroup)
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
                            referer = inlineRef,
                            isCustomAdded = isCustom
                        )
                    )
                    pendingTitle = null
                    pendingGroup = defaultGroup
                    pendingUserAgent = defaultUa
                    pendingReferer = defaultRef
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
        headers["Accept"] = "*/*"

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent ?: defaultUserAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(25_000)
            .setDefaultRequestProperties(headers)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 30_000, 1000, 2000)
            .build()

        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(60_000L)
            .setSeekForwardIncrementMs(60_000L)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun ensurePlayerReady(userAgent: String? = null, referer: String? = null): ExoPlayer? {
        if (isFinishing || isDestroyed) return null
        val targetUa = userAgent ?: defaultUserAgent
        val targetRef = referer
        if (player != null && (activePlayerUserAgent != targetUa || activePlayerReferer != targetRef)) {
            player?.release()
            player = null
        }
        return try {
            if (player == null) {
                activePlayerUserAgent = targetUa
                activePlayerReferer = targetRef
                player = buildExoPlayer(targetUa, targetRef).also { exoPlayer ->
                    playerView.player = exoPlayer
                    exoPlayer.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            updateTimeshiftStatus()
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            if (!isFinishing && !isDestroyed) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Yayın hatası: ${error.errorCodeName}",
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
                Toast.makeText(this, "Oynatıcı başlatılamadı: ${t.localizedMessage ?: "Hata"}", Toast.LENGTH_LONG).show()
            }
            null
        }
    }

    private fun buildMediaItemForStream(item: MediaItemEntry): MediaItem {
        val builder = MediaItem.Builder().setUri(Uri.parse(item.streamUrl))
        val lower = item.streamUrl.lowercase()
        if (lower.contains(".m3u8")) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        if (item.isLive) {
            builder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setMaxPlaybackSpeed(1.02f)
                    .build()
            )
        }
        return builder.build()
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

            val activePlayer = ensurePlayerReady(item.userAgent, item.referer) ?: return
            val mediaItem = buildMediaItemForStream(item)
            val savedPos = if (!item.isLive) resumePositions["pos_" + item.streamUrl.hashCode().toString()] ?: 0L else 0L

            if (savedPos > 10_000L) {
                AlertDialog.Builder(this)
                    .setTitle("Kaldığınız Yerden Devam Et")
                    .setMessage("${item.title} içeriğinde kaldığınız yerden devam etmek ister misiniz?")
                    .setPositiveButton("Devam Et") { _, _ ->
                        activePlayer.setMediaItem(mediaItem)
                        activePlayer.seekTo(savedPos)
                        activePlayer.prepare()
                        activePlayer.playWhenReady = true
                    }
                    .setNegativeButton("Baştan") { _, _ ->
                        activePlayer.setMediaItem(mediaItem)
                        activePlayer.prepare()
                        activePlayer.playWhenReady = true
                    }
                    .show()
            } else {
                activePlayer.setMediaItem(mediaItem)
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
        activePlayerUserAgent = null
        activePlayerReferer = null
    }
}
