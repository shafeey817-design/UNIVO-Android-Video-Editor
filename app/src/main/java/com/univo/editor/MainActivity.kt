
package com.univo.editor

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.database.Cursor
import android.graphics.Color
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.FrameLayout
import android.view.MotionEvent
import android.widget.*
import android.view.View
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private lateinit var videoView: PlayerView
    private lateinit var status: TextView

    private var liked = false
    private var likeCount = 0
    private var lastTapTime = 0L
    private val feedTapHandler = Handler(Looper.getMainLooper())
    private var pendingSingleTap: Runnable? = null
    private var likeButtonView: Button? = null
    private var likeCountView: TextView? = null
    private var playbackButtonView: TextView? = null
    private var doubleTapHeartView: TextView? = null
    private var followButtonView: Button? = null
    private var feedCreatorView: TextView? = null
    private var feedCaptionView: TextView? = null
    private var followingCurrentCreator = false
    private var currentVideoUri: Uri? = null
    private var publishedVideoUrl: String? = null
    private var currentAvatarUrl: String? = null
    private var pendingAvatarUri: Uri? = null

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    private val executor = Executors.newSingleThreadExecutor()

    private val supabaseUrl =
        "https://lehiuftnbkktonmkgxik.supabase.co"

    private val supabaseKey by lazy {
        getString(R.string.supabase_publishable_key)
    }

    private var supabaseAccessToken: String? = null
    private var supabaseUserId: String? = null

    // SUPABASE VIDEO FEED
    private val feedVideoUrls = mutableListOf<String>()
    private val feedVideoIds = mutableListOf<String>()
    private val feedOwnerIds = mutableListOf<String>()
    private val feedTitles = mutableListOf<String>()
    private var feedIndex = 0
    private var touchStartY = 0f
    private var touchStartX = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 12, 16, 12)
        }

        fun topTab(label: String, size: Float = 17f, bold: Boolean = false, action: (() -> Unit)? = null) =
            TextView(this).apply {
                text = label
                textSize = size
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(5, 8, 5, 8)
                action?.let { setOnClickListener { it() } }
            }
        header.addView(topTab("Community", 15f), LinearLayout.LayoutParams(0, -2, 1.20f))
        header.addView(topTab("Following", 16f) { openFollowingFeed() }, LinearLayout.LayoutParams(0, -2, 1.15f))
        header.addView(topTab("For You", 18f, true), LinearLayout.LayoutParams(0, -2, 1.05f))
        header.addView(topTab("⌕", 30f) { openDiscover() }, LinearLayout.LayoutParams(0, -2, 0.55f))

        videoView = PlayerView(this).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        // SWIPE UP / DOWN; single tap toggles playback; double tap likes.
        videoView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    touchStartY = event.y
                    touchStartX = event.x
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val differenceY = event.y - touchStartY
                    val differenceX = event.x - touchStartX
                    if (abs(differenceY) > 80 && abs(differenceY) > abs(differenceX)) {
                        pendingSingleTap?.let { feedTapHandler.removeCallbacks(it) }
                        pendingSingleTap = null
                        lastTapTime = 0L
                        if (differenceY < 0) playNextVideo() else playPreviousVideo()
                    } else if (abs(differenceY) < 25 && abs(differenceX) < 25) {
                        val now = System.currentTimeMillis()
                        if (lastTapTime != 0L && now - lastTapTime < 320L) {
                            pendingSingleTap?.let { feedTapHandler.removeCallbacks(it) }
                            pendingSingleTap = null
                            lastTapTime = 0L
                            if (!liked) toggleLike()
                            doubleTapHeartView?.let { heart ->
                                heart.animate().cancel()
                                heart.alpha = 1f
                                heart.scaleX = 0.65f
                                heart.scaleY = 0.65f
                                heart.visibility = View.VISIBLE
                                heart.animate().scaleX(1.18f).scaleY(1.18f).setDuration(180)
                                    .withEndAction {
                                        heart.animate().alpha(0f).setDuration(450)
                                            .withEndAction { heart.visibility = View.GONE; heart.alpha = 1f }
                                            .start()
                                    }.start()
                            }
                        } else {
                            lastTapTime = now
                            val tapAction = Runnable {
                                val activePlayer = player
                                if (activePlayer != null) {
                                    activePlayer.playWhenReady = !activePlayer.isPlaying
                                    updatePlaybackControl()
                                }
                                pendingSingleTap = null
                                lastTapTime = 0L
                            }
                            pendingSingleTap = tapAction
                            feedTapHandler.postDelayed(tapAction, 330L)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pendingSingleTap?.let { feedTapHandler.removeCallbacks(it) }
                    pendingSingleTap = null
                    lastTapTime = 0L
                    true
                }
                else -> true
            }
        }

        // TikTok-style overlay: actions on the right, creator/caption at bottom-left.
        val videoLayer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(Color.BLACK)
        }
        videoView.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        videoLayer.addView(videoView)

        val overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = false
        }
        val doubleTapHeart = TextView(this).apply {
            text = "😻"
            textSize = 76f
            gravity = Gravity.CENTER
            visibility = View.GONE
            setShadowLayer(10f, 0f, 3f, Color.BLACK)
        }
        doubleTapHeartView = doubleTapHeart
        overlay.addView(doubleTapHeart, FrameLayout.LayoutParams(150, 150, Gravity.CENTER))

        // Always-visible TikTok-style pause/play control for the current video.
        val playbackControl = TextView(this).apply {
            text = "▶"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setShadowLayer(4f, 1f, 1f, Color.BLACK)
            setOnClickListener {
                val activePlayer = player
                if (activePlayer != null) {
                    activePlayer.playWhenReady = true
                    updatePlaybackControl()
                }
            }
        }
        playbackButtonView = playbackControl
        overlay.addView(playbackControl, FrameLayout.LayoutParams(56, 56, Gravity.CENTER))

        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(16, 8, 92, 18)
        }
        val creatorName = TextView(this).apply {
            text = "@UNIVO_creator"
            textSize = 17f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setShadowLayer(3f, 1f, 1f, Color.BLACK)
        }
        val caption = TextView(this).apply {
            text = "Discover and share videos on UNIVO ✨"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 6, 0, 8)
            setShadowLayer(3f, 1f, 1f, Color.BLACK)
        }
        status = TextView(this).apply {
            text = "Welcome to UNIVO!"
            textSize = 11f
            setTextColor(Color.WHITE)
            setShadowLayer(3f, 1f, 1f, Color.BLACK)
        }
        feedCreatorView = creatorName
        feedCaptionView = caption
        details.addView(creatorName)
        details.addView(caption)
        details.addView(status)
        overlay.addView(details, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START
        ))

        val actionRail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(2, 4, 4, 4)
        }
        // Keep every feed action glyph at the same visual size; labels stay smaller.
        fun actionText(label: String, onTap: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 2, 0, 2)
            minWidth = 48
            minHeight = 44
            setShadowLayer(3f, 1f, 1f, Color.BLACK)
            isClickable = true
            setOnClickListener { onTap() }
        }
        fun actionItem(icon: String, label: String, onTap: () -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = 52
            minimumHeight = 54
            isClickable = true
            isFocusable = true
            setOnClickListener { onTap() }
            addView(TextView(this@MainActivity).apply {
                text = icon
                textSize = 28f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
            }, LinearLayout.LayoutParams(-1, 32))
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 10f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTypeface(null, android.graphics.Typeface.BOLD)
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
            }, LinearLayout.LayoutParams(-1, 16))
        }

        followButtonView = Button(this).apply {
            text = "+ Follow"
            textSize = 9f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(0, 0, 0, 0)
            minWidth = 48
            minHeight = 30
            setOnClickListener { toggleFollow() }
        }
        actionRail.addView(actionText("👤") { openProfile() })
        actionRail.addView(followButtonView)

        likeButtonView = Button(this).apply {
            text = "♥"
            textSize = 28f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(0, 0, 0, 0)
            minWidth = 48
            minHeight = 42
            includeFontPadding = false
            setOnClickListener { toggleLike() }
        }
        likeCountView = TextView(this).apply {
            text = "0"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setShadowLayer(3f, 1f, 1f, Color.BLACK)
        }
        actionRail.addView(likeButtonView)
        actionRail.addView(likeCountView)
        actionRail.addView(actionItem("💬", "Comment") { openComments() })
        actionRail.addView(actionItem("🔖", "Save") { saveVideo() })
        actionRail.addView(actionItem("↗", "Share") { openSharePage() })
        actionRail.addView(actionText("⋮") { openVideoOptions() })

        val actionRailParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.END or Gravity.BOTTOM
        ).apply {
            bottomMargin = 16
            rightMargin = 8
        }
        overlay.addView(actionRail, actionRailParams)
        videoLayer.addView(overlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val bottom = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 3, 0, 3)
            setBackgroundColor(Color.BLACK)
        }
        fun nav(icon: String, label: String, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(0, 3, 0, 2)
                setOnClickListener { action() }
            }
            item.addView(TextView(this).apply {
                text = icon
                textSize = 28f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setShadowLayer(1.5f, 0f, 1f, Color.DKGRAY)
            }, LinearLayout.LayoutParams(-1, 32))
            item.addView(TextView(this).apply {
                text = label
                textSize = 10f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTypeface(null, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(-1, 16))
            bottom.addView(item, LinearLayout.LayoutParams(0, 56, 1f))
        }
        nav("⌂", "Home") { loadFeedVideos() }
        nav("♧", "Friends") { openDiscover() }
        nav("＋", "Upload") { chooseVideo() }
        nav("▢", "Inbox") { openInbox() }
        nav("♙", "Profile") { openProfile() }

        root.addView(header)
        root.addView(videoLayer)
        root.addView(bottom)

        setContentView(root)

        try {
            FirebaseApp.initializeApp(this)
            auth = FirebaseAuth.getInstance()
            db = FirebaseFirestore.getInstance()
            status.text = "UNIVO is ready!"
            signInUser()
        } catch (e: Exception) {
            status.text = "Firebase setup issue"
        }

        signInSupabase()
        playSampleVideo()
        loadFeedVideos()
    }

    // FIREBASE LOGIN

    private fun signInUser() {
        if (auth.currentUser != null) return

        auth.signInAnonymously()
            .addOnSuccessListener {
                status.text = "UNIVO is ready!"
            }
            .addOnFailureListener {
                Toast.makeText(
                    this,
                    "Firebase sign-in failed",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // SUPABASE ANONYMOUS LOGIN

    private fun signInSupabase() {
        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                val prefs = getSharedPreferences("univo_auth", MODE_PRIVATE)
                val savedRefresh = prefs.getString("refresh_token", null)
                val endpoint: String
                val payload: JSONObject
                if (!savedRefresh.isNullOrBlank()) {
                    endpoint = "$supabaseUrl/auth/v1/token?grant_type=refresh_token"
                    payload = JSONObject().put("refresh_token", savedRefresh)
                } else {
                    endpoint = "$supabaseUrl/auth/v1/signup"
                    payload = JSONObject().put("data", JSONObject())
                }
                connection = URL(endpoint).openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("apikey", supabaseKey)
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) throw Exception(response)
                val json = JSONObject(response)
                val user = json.optJSONObject("user") ?: throw Exception("Account details missing")
                supabaseAccessToken = json.getString("access_token")
                supabaseUserId = user.getString("id")
                prefs.edit()
                    .putString("access_token", supabaseAccessToken)
                    .putString("refresh_token", json.optString("refresh_token"))
                    .putString("user_id", supabaseUserId)
                    .apply()
                runOnUiThread { status.text = "UNIVO connected!" }
            } catch (e: Exception) {
                // Preserve the saved refresh token. Never silently discard the user's old account.
                runOnUiThread {
                    status.text = "Supabase connection needs attention"
                    Toast.makeText(
                        this,
                        "Could not reconnect to your existing UNIVO account. Your saved account details were kept. Please try again later.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally { connection?.disconnect() }
        }
    }

    // LOAD PUBLIC VIDEOS FROM SUPABASE

    private fun loadFeedVideos(newVideoUrl: String? = null) {
        executor.execute {
            var connection: HttpURLConnection? = null

            try {
                connection = URL(
                    "$supabaseUrl/rest/v1/videos" +
                        "?select=id,user_id,video_url,title,created_at" +
                        "&order=created_at.desc&limit=100"
                ).openConnection() as HttpURLConnection

                connection.requestMethod = "GET"
                connection.setRequestProperty("apikey", supabaseKey)
                connection.setRequestProperty("Accept", "application/json")

                val responseCode = connection.responseCode

                val responseStream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val response = responseStream
                    ?.bufferedReader()
                    ?.use { it.readText() } ?: ""

                if (responseCode !in 200..299) {
                    throw Exception(response)
                }

                val jsonArray = JSONArray(response)
                val urls = mutableListOf<String>()
                val ids = mutableListOf<String>()
                val owners = mutableListOf<String>()
                val titles = mutableListOf<String>()

                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.getJSONObject(i)
                    val videoUrl = item.optString("video_url")
                    if (videoUrl.startsWith("https://")) {
                        urls.add(videoUrl)
                        ids.add(item.optString("id"))
                        owners.add(item.optString("user_id"))
                        titles.add(item.optString("title", "UNIVO video"))
                    }
                }

                runOnUiThread {
                    feedVideoUrls.clear()
                    feedVideoIds.clear()
                    feedOwnerIds.clear()
                    feedTitles.clear()
                    feedVideoUrls.addAll(urls)
                    feedVideoIds.addAll(ids)
                    feedOwnerIds.addAll(owners)
                    feedTitles.addAll(titles)

                    if (newVideoUrl != null &&
                        feedVideoUrls.contains(newVideoUrl)
                    ) {
                        feedIndex = feedVideoUrls.indexOf(newVideoUrl)
                    } else {
                        feedIndex = 0
                    }

                    if (feedVideoUrls.isNotEmpty()) {
                        playFeedVideo(feedIndex)
                        status.text =
                            "${feedVideoUrls.size} UNIVO videos loaded"
                    } else {
                        playSampleVideo()
                        status.text = "No public videos yet"
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Could not load videos"
                    Toast.makeText(
                        this,
                        "Feed error: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun updatePlaybackControl() {
        val activePlayer = player
        val control = playbackButtonView ?: return
        val isPlaying = activePlayer?.isPlaying == true || activePlayer?.playWhenReady == true
        control.text = "▶"
        control.visibility = if (isPlaying) View.GONE else View.VISIBLE
    }

    // PLAY SELECTED FEED VIDEO
    // One ExoPlayer instance + playlist avoids rebuilding the player on every swipe.
    private fun playFeedVideo(index: Int) {
        if (feedVideoUrls.isEmpty()) return
        if (index !in feedVideoUrls.indices) return

        feedIndex = index
        val creatorId = feedOwnerIds.getOrNull(index).orEmpty()
        feedCreatorView?.text = if (creatorId.isNotBlank()) "@${creatorId.take(10)}" else "@UNIVO_creator"
        feedCaptionView?.text = feedTitles.getOrNull(index)?.takeIf { it.isNotBlank() } ?: "Discover and share videos on UNIVO ✨"
        val videoUrl = feedVideoUrls[index]
        currentVideoUri = Uri.parse(videoUrl)
        publishedVideoUrl = videoUrl

        val exoPlayer = player ?: ExoPlayer.Builder(this).build().also {
            player = it
            videoView.player = it
            it.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    runOnUiThread { updatePlaybackControl() }
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    runOnUiThread { updatePlaybackControl() }
                }
            })
        }

        val playlist = feedVideoUrls.map { url ->
            MediaItem.fromUri(url)
        }

        exoPlayer.setMediaItems(playlist, index, 0L)
        // ExoPlayer playlist keeps the next item ready for quicker swipes.
        exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        updatePlaybackControl()
        liked = false
        likeCount = 0
        likeButtonView?.text = "♡"
        likeCountView?.text = "Loading likes..."
        refreshLikeState()
        refreshFollowState()
    }

    private fun playNextVideo() {
        val exoPlayer = player
        if (feedVideoUrls.isEmpty() || exoPlayer == null) {
            Toast.makeText(this, "No more videos yet", Toast.LENGTH_SHORT).show()
            return
        }

        if (feedIndex < feedVideoUrls.lastIndex) {
            exoPlayer.seekTo(feedIndex + 1, 0L)
            exoPlayer.playWhenReady = true
            updatePlaybackControl()
            feedIndex = (feedIndex + 1).coerceAtMost(feedVideoUrls.lastIndex)
            val videoUrl = feedVideoUrls[feedIndex]
            currentVideoUri = Uri.parse(videoUrl)
            publishedVideoUrl = videoUrl
            refreshLikeState()
            refreshFollowState()
        } else {
            Toast.makeText(
                this,
                "You are at the latest video",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun playPreviousVideo() {
        val exoPlayer = player ?: return
        if (feedVideoUrls.isEmpty()) return

        if (feedIndex > 0) {
            exoPlayer.seekTo(feedIndex - 1, 0L)
            exoPlayer.playWhenReady = true
            updatePlaybackControl()
            feedIndex = (feedIndex - 1).coerceAtLeast(0)
            val videoUrl = feedVideoUrls[feedIndex]
            currentVideoUri = Uri.parse(videoUrl)
            publishedVideoUrl = videoUrl
            refreshLikeState()
            refreshFollowState()
        }
    }

    // SOCIAL FEATURES: LIKE COUNT, FOLLOW, DISCOVER AND PROFILE

    private fun currentVideoId(): String? = feedVideoIds.getOrNull(feedIndex)?.takeIf { it.isNotBlank() }
    private fun currentCreatorId(): String? = feedOwnerIds.getOrNull(feedIndex)?.takeIf { it.isNotBlank() }

    private fun apiRequest(path: String, method: String = "GET", body: String? = null,
                           prefer: String? = null): String {
        val token = supabaseAccessToken ?: throw Exception("Supabase is still connecting")
        val c = URL("$supabaseUrl/rest/v1/$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("apikey", supabaseKey)
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.setRequestProperty("Content-Type", "application/json")
                c.doOutput = true
                if (prefer != null) c.setRequestProperty("Prefer", prefer)
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val result = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw Exception("HTTP $code: $result")
            return result
        } finally { c.disconnect() }
    }

    private fun refreshLikeState() {
        val videoId = currentVideoId() ?: return
        val uid = supabaseUserId ?: return
        executor.execute {
            try {
                val likes = JSONArray(apiRequest("video_likes?select=user_id&video_id=eq.$videoId"))
                val mine = JSONArray(apiRequest("video_likes?select=user_id&video_id=eq.$videoId&user_id=eq.$uid"))
                runOnUiThread {
                    likeCount = likes.length()
                    liked = mine.length() > 0
                    likeButtonView?.text = if (liked) "♥" else "♡"
                    likeCountView?.text = "$likeCount likes"
                }
            } catch (e: Exception) {
                runOnUiThread { likeCountView?.text = "Likes unavailable" }
            }
        }
    }

    private fun toggleLike() {
        val videoId = currentVideoId()
        val uid = supabaseUserId
        if (videoId == null || uid == null) {
            Toast.makeText(this, "Wait for the video and account to load", Toast.LENGTH_SHORT).show()
            return
        }
        val newLiked = !liked
        liked = newLiked
        likeCount = (likeCount + if (newLiked) 1 else -1).coerceAtLeast(0)
        likeButtonView?.text = if (newLiked) "♥" else "♡"
        likeCountView?.text = "$likeCount likes"
        executor.execute {
            try {
                if (newLiked) {
                    apiRequest("video_likes", "POST",
                        JSONObject().put("video_id", videoId).put("user_id", uid).toString(), "return=minimal")
                    currentCreatorId()?.let { sendNotification(it, "like", "Liked your video", videoId) }
                } else {
                    apiRequest("video_likes?video_id=eq.$videoId&user_id=eq.$uid", "DELETE")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    liked = !newLiked
                    likeCount = (likeCount + if (newLiked) -1 else 1).coerceAtLeast(0)
                    likeButtonView?.text = if (liked) "♥" else "♡"
                    likeCountView?.text = "$likeCount likes"
                    Toast.makeText(this, "Like update failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun refreshFollowState() {
        val creator = currentCreatorId() ?: return
        val uid = supabaseUserId ?: return
        if (creator == uid) {
            followButtonView?.visibility = android.view.View.GONE
            return
        }
        followButtonView?.visibility = android.view.View.VISIBLE
        executor.execute {
            try {
                val rows = JSONArray(apiRequest("follows?select=follower_id&follower_id=eq.$uid&following_id=eq.$creator"))
                runOnUiThread {
                    followingCurrentCreator = rows.length() > 0
                    followButtonView?.text = if (followingCurrentCreator) "Following" else "+ Follow"
                }
            } catch (_: Exception) { }
        }
    }

    private fun toggleFollow() {
        val creator = currentCreatorId() ?: return
        val uid = supabaseUserId ?: return
        if (creator == uid) return
        val next = !followingCurrentCreator
        followingCurrentCreator = next
        followButtonView?.text = if (next) "Following" else "+ Follow"
        executor.execute {
            try {
                if (next) {
                    apiRequest("follows", "POST",
                        JSONObject().put("follower_id", uid).put("following_id", creator).toString(), "return=minimal")
                    sendNotification(creator, "follow", "Started following you", null)
                } else apiRequest("follows?follower_id=eq.$uid&following_id=eq.$creator", "DELETE")
            } catch (e: Exception) {
                runOnUiThread {
                    followingCurrentCreator = !next
                    followButtonView?.text = if (followingCurrentCreator) "Following" else "+ Follow"
                    Toast.makeText(this, "Follow update failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun openFollowingFeed() {
        val uid = supabaseUserId
        if (uid == null) { Toast.makeText(this, "Account is connecting", Toast.LENGTH_SHORT).show(); return }
        status.text = "Loading Following feed..."
        executor.execute {
            try {
                val follows = JSONArray(apiRequest("follows?select=following_id&follower_id=eq.$uid"))
                val followedIds = mutableSetOf<String>()
                for (i in 0 until follows.length()) followedIds.add(follows.getJSONObject(i).optString("following_id"))
                val selected = feedOwnerIds.indices.filter { feedOwnerIds[it] in followedIds }
                runOnUiThread {
                    if (selected.isEmpty()) {
                        status.text = "No followed creators yet. Explore Discover and tap Follow."
                    } else {
                        val urls = selected.map { feedVideoUrls[it] }
                        val ids = selected.map { feedVideoIds[it] }
                        val owners = selected.map { feedOwnerIds[it] }
                        val titles = selected.map { feedTitles[it] }
                        feedVideoUrls.clear(); feedVideoUrls.addAll(urls)
                        feedVideoIds.clear(); feedVideoIds.addAll(ids)
                        feedOwnerIds.clear(); feedOwnerIds.addAll(owners)
                        feedTitles.clear(); feedTitles.addAll(titles)
                        playFeedVideo(0)
                        status.text = "Following • ${selected.size} videos"
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Following feed failed: ${e.message}" }
            }
        }
    }

    private fun openDiscover() {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 10, 16, 10) }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Discover • Trending videos")
            .setView(scroll).setNegativeButton("Close", null).create()
        list.addView(TextView(this).apply {
            text = "Loading public videos and trending activity..."
            textSize = 14f; setTextColor(Color.DKGRAY); setPadding(8, 8, 8, 12)
        })
        dialog.show()
        executor.execute {
            try {
                // Refresh the public video catalogue so Discover includes newly published creators' videos.
                val videos = JSONArray(apiRequest("videos?select=id,user_id,video_url,title,created_at&order=created_at.desc&limit=100"))
                val likes = JSONArray(apiRequest("video_likes?select=video_id"))
                val counts = mutableMapOf<String, Int>()
                for (i in 0 until likes.length()) {
                    val id = likes.getJSONObject(i).optString("video_id")
                    counts[id] = (counts[id] ?: 0) + 1
                }
                val freshUrls = mutableListOf<String>()
                val freshIds = mutableListOf<String>()
                val freshOwners = mutableListOf<String>()
                val freshTitles = mutableListOf<String>()
                for (i in 0 until videos.length()) {
                    val row = videos.getJSONObject(i)
                    val url = row.optString("video_url")
                    if (url.startsWith("https://")) {
                        freshUrls.add(url); freshIds.add(row.optString("id"))
                        freshOwners.add(row.optString("user_id")); freshTitles.add(row.optString("title", "UNIVO video"))
                    }
                }
                val ranked = freshIds.indices.sortedByDescending { index ->
                    (counts[freshIds[index]] ?: 0) * 100 + (freshIds.size - index)
                }
                runOnUiThread {
                    feedVideoUrls.clear(); feedVideoUrls.addAll(freshUrls)
                    feedVideoIds.clear(); feedVideoIds.addAll(freshIds)
                    feedOwnerIds.clear(); feedOwnerIds.addAll(freshOwners)
                    feedTitles.clear(); feedTitles.addAll(freshTitles)
                    list.removeAllViews()
                    list.addView(TextView(this).apply {
                        text = "Public videos • ${ranked.size} videos • Ranked by likes and freshness"
                        textSize = 14f; setTextColor(Color.DKGRAY); setPadding(8, 8, 8, 12)
                    })
                    if (ranked.isEmpty()) list.addView(TextView(this).apply { text = "No public videos yet"; setTextColor(Color.BLACK) })
                    ranked.forEachIndexed { rank, index ->
                        val card = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8, 10, 8, 10) }
                        val title = TextView(this).apply {
                            text = "#${rank + 1}  ${freshTitles[index].ifBlank { "UNIVO video" }}\n${counts[freshIds[index]] ?: 0} likes  •  Creator ${freshOwners[index].take(8)}"
                            textSize = 15f; setTextColor(Color.BLACK); layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        }
                        val watch = Button(this).apply { text = "Watch"; setOnClickListener { dialog.dismiss(); playFeedVideo(index) } }
                        card.addView(title); card.addView(watch); list.addView(card)
                        list.addView(View(this).apply { setBackgroundColor(Color.LTGRAY); layoutParams = LinearLayout.LayoutParams(-1, 1) })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { list.removeAllViews(); list.addView(TextView(this).apply { text = "Discover unavailable: ${e.message}"; setTextColor(Color.RED) }) }
            }
        }
    }

    // Link the current anonymous identities to an email without creating replacement accounts.
    private fun showAccountLinkDialog() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
        }
        val emailInput = EditText(this).apply {
            hint = "Email address"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setSingleLine(true)
            setText("shafeey817@gmail.com")
        }
        val passwordInput = EditText(this).apply {
            hint = "Create a password (minimum 6 characters)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        form.addView(emailInput)
        form.addView(passwordInput)
        android.app.AlertDialog.Builder(this)
            .setTitle("Secure your UNIVO account")
            .setMessage("Use an email and password you control. Enter the password only here on your phone; do not send it to anyone. This keeps your current account instead of creating a new one.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Secure account", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val email = emailInput.text.toString().trim()
                        val password = passwordInput.text.toString()
                        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                            emailInput.error = "Enter a valid email"
                            return@setOnClickListener
                        }
                        if (password.length < 6) {
                            passwordInput.error = "Use at least 6 characters"
                            return@setOnClickListener
                        }
                        dialog.dismiss()
                        linkCurrentAccounts(email, password)
                    }
                }
                dialog.show()
            }
    }

    private fun linkCurrentAccounts(email: String, password: String) {
        val currentFirebaseUser = auth.currentUser
        if (currentFirebaseUser == null) {
            Toast.makeText(this, "Firebase account is not ready. Keep the old app installed and try again.", Toast.LENGTH_LONG).show()
            return
        }

        fun continueWithSupabase() {
            executor.execute {
                var connection: HttpURLConnection? = null
                try {
                    val prefs = getSharedPreferences("univo_auth", MODE_PRIVATE)
                    val token = supabaseAccessToken ?: prefs.getString("access_token", null)
                    if (token.isNullOrBlank()) throw Exception("Your existing Supabase session is not connected yet. Do not uninstall the app; retry after it reconnects.")

                    connection = URL("$supabaseUrl/auth/v1/user").openConnection() as HttpURLConnection
                    connection.requestMethod = "PATCH"
                    connection.setRequestProperty("apikey", supabaseKey)
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.doOutput = true
                    val body = JSONObject().put("email", email).put("password", password)
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
                    if (code !in 200..299) throw Exception(response.take(500))
                    val returnedUser = JSONObject(response)
                    val returnedId = returnedUser.optString("id", "")
                    val existingId = supabaseUserId ?: prefs.getString("user_id", null)
                    if (returnedId.isNotBlank() && !existingId.isNullOrBlank() && returnedId != existingId) {
                        throw Exception("Account identity did not match. Stop and contact support; no new account was created by this app.")
                    }
                    runOnUiThread {
                        Toast.makeText(this, "Account linking submitted. Check your email for any confirmation message. Keep this app installed until you confirm it.", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this, "Firebase email linked, but Supabase linking needs attention: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                } finally {
                    connection?.disconnect()
                }
            }
        }

        if (!currentFirebaseUser.isAnonymous) {
            if (currentFirebaseUser.email.equals(email, ignoreCase = true)) {
                continueWithSupabase()
            } else {
                Toast.makeText(this, "This Firebase account is already linked to a different email. No account was changed.", Toast.LENGTH_LONG).show()
            }
            return
        }

        val credential = EmailAuthProvider.getCredential(email, password)
        currentFirebaseUser.linkWithCredential(credential)
            .addOnSuccessListener { continueWithSupabase() }
            .addOnFailureListener { error ->
                Toast.makeText(
                    this,
                    "Firebase linking failed: ${error.localizedMessage ?: "Please check the email and try again."}. Your existing account was not replaced.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun openProfile() {
        val uid = supabaseUserId
        if (uid == null) {
            Toast.makeText(this, "Account is connecting", Toast.LENGTH_SHORT).show()
            return
        }

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        fun profileText(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                gravity = Gravity.CENTER
                if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            }

        val white = Color.WHITE
        val muted = Color.LTGRAY
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(8), dp(14), dp(8))
            setBackgroundColor(Color.BLACK)
        }
        val brand = TextView(this).apply {
            text = "UNIVO"
            textSize = 23f
            setTextColor(white)
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            gravity = Gravity.CENTER_VERTICAL
        }
        val notifications = TextView(this).apply {
            text = "♧"
            textSize = 27f
            setTextColor(white)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { openNotifications() }
        }
        val close = TextView(this).apply {
            text = "✕"
            textSize = 25f
            setTextColor(white)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(48))
        }
        topBar.addView(brand)
        topBar.addView(notifications)
        topBar.addView(close)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(20))
            setBackgroundColor(Color.BLACK)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }

        val avatarFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(112), dp(112)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10)
            }
        }
        val avatar = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Color.DKGRAY)
            }
            clipToOutline = true
        }
        avatarFrame.addView(avatar)
        val avatarAdd = TextView(this).apply {
            text = "+"
            textSize = 25f
            setTextColor(white)
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Color.rgb(0, 190, 220))
            }
            layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.BOTTOM or Gravity.END)
        }
        avatarFrame.addView(avatarAdd)

        val name = profileText("Loading profile...", 21f, white, true).apply {
            setPadding(0, dp(2), 0, dp(4))
        }
        val username = profileText("@univo", 14f, muted).apply {
            setPadding(0, 0, 0, dp(8))
        }
        val bio = profileText("", 14f, white).apply {
            setPadding(dp(12), dp(4), dp(12), dp(16))
        }

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(16))
        }
        fun addStat(label: String, initial: String, click: (() -> Unit)? = null) {
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setPadding(dp(2), dp(4), dp(2), dp(4))
                if (click != null) setOnClickListener { click() }
            }
            column.addView(profileText(initial, 21f, white, true))
            column.addView(profileText(label, 13f, muted))
            statsRow.addView(column)
        }
        addStat("Following", "0") { openFollowList(false) }
        addStat("Followers", "0") { openFollowList(true) }
        addStat("Posts", "0")

        val editRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(14))
        }
        val edit = Button(this).apply {
            text = "Edit profile"
            isAllCaps = false
            textSize = 15f
            setTextColor(white)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(45, 45, 45))
                cornerRadius = dp(7).toFloat()
                setStroke(dp(1), Color.DKGRAY)
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(5) }
            setOnClickListener { openEditProfile(name, username, bio, avatar) }
        }
        val friendsButton = Button(this).apply {
            text = "Share profile"
            isAllCaps = false
            textSize = 14f
            setTextColor(white)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(45, 45, 45))
                cornerRadius = dp(7).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { leftMargin = dp(5) }
            setOnClickListener {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Check out my UNIVO profile: ${username.text}")
                }
                startActivity(Intent.createChooser(shareIntent, "Share UNIVO profile"))
            }
        }
        editRow.addView(edit)
        editRow.addView(friendsButton)

        val welcome = profileText("Welcome to UNIVO  ♥\nA Global Social Entertainment App 🌍", 14f, white).apply {
            setPadding(dp(4), dp(2), dp(4), dp(18))
        }
        val videoHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val videoTab = TextView(this).apply {
            text = "▦   Videos"
            textSize = 15f
            setTextColor(white)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setBackground(android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(35, 35, 35))
                cornerRadius = dp(5).toFloat()
            })
        }
        videoHeader.addView(videoTab)
        val grid = GridLayout(this).apply {
            columnCount = 3
            useDefaultMargins = false
            alignmentMode = GridLayout.ALIGN_BOUNDS
        }

        content.addView(avatarFrame)
        content.addView(name)
        content.addView(username)
        content.addView(bio)
        content.addView(statsRow)
        content.addView(editRow)

        val secureAccountButton = Button(this).apply {
            text = "Secure account with email"
            isAllCaps = false
            textSize = 14f
            setTextColor(white)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(25, 95, 105))
                cornerRadius = dp(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, dp(46)).apply {
                setMargins(dp(8), dp(2), dp(8), dp(14))
            }
            setOnClickListener { showAccountLinkDialog() }
        }
        content.addView(secureAccountButton)
        content.addView(welcome)
        content.addView(videoHeader)
        content.addView(grid)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(3))
            setBackgroundColor(Color.BLACK)
        }
        fun addProfileNav(icon: String, label: String, selected: Boolean = false, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
            item.addView(TextView(this).apply {
                text = icon
                textSize = 25f
                setTextColor(if (selected) white else Color.LTGRAY)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, dp(30)))
            item.addView(TextView(this).apply {
                text = label
                textSize = 10f
                setTextColor(if (selected) white else Color.LTGRAY)
                gravity = Gravity.CENTER
                setTypeface(null, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(-1, dp(17)))
            bottomBar.addView(item, LinearLayout.LayoutParams(0, dp(50), 1f))
        }
        val dialog = android.app.Dialog(this)
        close.setOnClickListener { dialog.dismiss() }
        addProfileNav("⌂", "Home") { dialog.dismiss(); loadFeedVideos() }
        addProfileNav("♧", "Friends") { dialog.dismiss(); openDiscover() }
        addProfileNav("＋", "Upload") { dialog.dismiss(); chooseVideo() }
        addProfileNav("▢", "Inbox") { dialog.dismiss(); openInbox() }
        addProfileNav("♙", "Profile", true) { /* Already on Profile */ }
        dialog.setContentView(page)
        page.addView(topBar)
        page.addView(scroll)
        page.addView(bottomBar)

        executor.execute {
            try {
                val defaultProfile = JSONObject()
                    .put("id", uid)
                    .put("username", "univo_${uid.take(8)}")
                    .put("display_name", "UNIVO User")
                apiRequest("profiles?on_conflict=id", "POST", defaultProfile.toString(), "resolution=merge-duplicates,return=minimal")

                val profileRows = JSONArray(apiRequest("profiles?select=username,display_name,bio,avatar_url&id=eq.$uid"))
                val profile = if (profileRows.length() > 0) profileRows.getJSONObject(0) else JSONObject()
                val usernameValue = profile.optString("username", "univo_${uid.take(8)}")
                val display = profile.optString("display_name", "UNIVO User")
                val about = profile.optString("bio", "")
                val avatarLink = profile.optString("avatar_url", "")
                val videos = JSONArray(apiRequest("videos?select=id,title,video_url&user_id=eq.$uid&order=created_at.desc"))
                val followersCount = JSONArray(apiRequest("follows?select=follower_id&following_id=eq.$uid")).length()
                val followingCount = JSONArray(apiRequest("follows?select=following_id&follower_id=eq.$uid")).length()

                runOnUiThread {
                    name.text = display
                    username.text = "@$usernameValue"
                    bio.text = if (about.isBlank() || about == "null") "Add a bio to tell people about you." else about
                    currentAvatarUrl = avatarLink.takeIf { it.isNotBlank() && it != "null" }
                    if (currentAvatarUrl != null) loadAvatar(currentAvatarUrl!!, avatar)

                    (statsRow.getChildAt(0) as? LinearLayout)?.let { (it.getChildAt(0) as? TextView)?.text = followingCount.toString() }
                    (statsRow.getChildAt(1) as? LinearLayout)?.let { (it.getChildAt(0) as? TextView)?.text = followersCount.toString() }
                    (statsRow.getChildAt(2) as? LinearLayout)?.let { (it.getChildAt(0) as? TextView)?.text = videos.length().toString() }

                    if (videos.length() == 0) {
                        content.addView(profileText("No videos uploaded yet.", 14f, muted).apply {
                            setPadding(0, dp(28), 0, dp(20))
                        })
                    }
                    for (i in 0 until videos.length()) {
                        val item = videos.getJSONObject(i)
                        val url = item.optString("video_url")
                        val tile = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(1), dp(1), dp(1), dp(1))
                            layoutParams = GridLayout.LayoutParams(
                                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                                GridLayout.spec(GridLayout.UNDEFINED, 1f)
                            ).apply {
                                width = 0
                                height = dp(158)
                            }
                        }
                        val thumb = ImageView(this).apply {
                            layoutParams = LinearLayout.LayoutParams(-1, dp(132))
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setBackgroundColor(Color.rgb(38, 38, 38))
                        }
                        tile.addView(thumb)
                        tile.addView(profileText("▶ ${i + 1}", 11f, white).apply {
                            gravity = Gravity.CENTER_VERTICAL or Gravity.START
                            setPadding(dp(5), 0, 0, 0)
                            layoutParams = LinearLayout.LayoutParams(-1, dp(24))
                        })
                        tile.setOnClickListener {
                            val idx = feedVideoUrls.indexOf(url)
                            dialog.dismiss()
                            if (idx >= 0) playFeedVideo(idx)
                            else Toast.makeText(this@MainActivity, "Refresh HOME to load this video", Toast.LENGTH_SHORT).show()
                        }
                        grid.addView(tile)
                        loadVideoThumbnail(url, thumb)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    content.addView(profileText("Profile load failed: ${e.message}", 13f, Color.RED).apply {
                        setPadding(0, dp(16), 0, dp(16))
                    })
                }
            }
        }

        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.black)
        dialog.window?.setLayout(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT
        )
    }

    private fun openEditProfile(nameView: TextView, usernameView: TextView, bioView: TextView, avatarView: ImageView) {
        val uid = supabaseUserId ?: return
        val usernameInput = EditText(this).apply { hint = "Username"; setSingleLine(true) }
        val displayInput = EditText(this).apply { hint = "Display name"; setSingleLine(true) }
        val bioInput = EditText(this).apply { hint = "Bio"; minLines = 2 }
        val avatarInput = EditText(this).apply { hint = "Profile photo URL (optional)"; setSingleLine(true); setText(currentAvatarUrl ?: "") }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 8); addView(usernameInput); addView(displayInput); addView(bioInput); addView(avatarInput) }
        executor.execute {
            try {
                val rows = JSONArray(apiRequest("profiles?select=username,display_name,bio&id=eq.$uid"))
                if (rows.length() > 0) {
                    val row = rows.getJSONObject(0)
                    runOnUiThread { usernameInput.setText(row.optString("username")); displayInput.setText(row.optString("display_name")); bioInput.setText(row.optString("bio")) }
                }
            } catch (_: Exception) { }
        }
        android.app.AlertDialog.Builder(this).setTitle("Edit UNIVO Profile").setView(content)
            .setNeutralButton("Choose photo") { _, _ ->
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
                startActivityForResult(intent, 102)
            }
            .setPositiveButton("Save") { _, _ ->
                val username = usernameInput.text.toString().trim().ifBlank { "univo_${uid.take(8)}" }
                val display = displayInput.text.toString().trim().ifBlank { "UNIVO User" }
                val about = bioInput.text.toString().trim()
                val avatarUrl = avatarInput.text.toString().trim()
                executor.execute {
                    try {
                        val body = JSONObject().put("id", uid).put("username", username).put("display_name", display).put("bio", about).put("avatar_url", avatarUrl)
                        apiRequest("profiles?on_conflict=id", "POST", body.toString(), "resolution=merge-duplicates,return=minimal")
                        runOnUiThread {
                            nameView.text = display; usernameView.text = "@$username"; bioView.text = about
                            currentAvatarUrl = avatarUrl.takeIf { it.isNotBlank() }
                            if (currentAvatarUrl != null) loadAvatar(currentAvatarUrl!!, avatarView)
                            Toast.makeText(this, "Profile saved", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Profile save failed: ${e.message}", Toast.LENGTH_LONG).show() } }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun loadAvatar(url: String, view: ImageView) {
        executor.execute {
            try { val bitmap = URL(url).openStream().use { BitmapFactory.decodeStream(it) }; runOnUiThread { view.setImageBitmap(bitmap) } }
            catch (_: Exception) { }
        }
    }

    private fun loadVideoThumbnail(url: String, view: ImageView) {
        executor.execute {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(url, HashMap())
                val bitmap = retriever.getFrameAtTime(800000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                runOnUiThread { if (bitmap != null) view.setImageBitmap(bitmap) }
            } catch (_: Exception) { } finally { try { retriever.release() } catch (_: Exception) { } }
        }
    }

    private fun openFollowList(showFollowers: Boolean) {
        val uid = supabaseUserId ?: return
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8) }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = android.app.AlertDialog.Builder(this).setTitle(if (showFollowers) "Followers" else "Following").setView(scroll).setNegativeButton("Close", null).create()
        list.addView(TextView(this).apply { text = "Loading ${if (showFollowers) "followers" else "following"}..."; setTextColor(Color.DKGRAY) })
        dialog.show()
        executor.execute {
            try {
                val rows = if (showFollowers) JSONArray(apiRequest("follows?select=follower_id&following_id=eq.$uid")) else JSONArray(apiRequest("follows?select=following_id&follower_id=eq.$uid"))
                val ids = (0 until rows.length()).map { i -> rows.getJSONObject(i).optString(if (showFollowers) "follower_id" else "following_id") }.filter { it.isNotBlank() }.distinct()
                val profiles = if (ids.isNotEmpty()) JSONArray(apiRequest("profiles?select=id,username,display_name&id=in.(${ids.joinToString(",")})")) else JSONArray()
                val labels = mutableMapOf<String, String>()
                for (i in 0 until profiles.length()) {
                    val profile = profiles.getJSONObject(i)
                    val id = profile.optString("id")
                    val display = profile.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: "UNIVO User"
                    val username = profile.optString("username").takeIf { it.isNotBlank() && it != "null" }
                    labels[id] = if (username != null) "$display  (@$username)" else "$display  •  ${id.take(8)}"
                }
                runOnUiThread {
                    list.removeAllViews()
                    list.addView(TextView(this).apply { text = "${ids.size} ${if (showFollowers) "followers" else "following"}"; setTextColor(Color.DKGRAY); setPadding(4, 4, 4, 10) })
                    if (ids.isEmpty()) list.addView(TextView(this).apply { text = "No ${if (showFollowers) "followers" else "following"} yet."; setTextColor(Color.BLACK) })
                    ids.forEach { id -> list.addView(Button(this).apply {
                        text = labels[id] ?: "UNIVO User ${id.take(8)}"
                        setOnClickListener { openChat(id, labels[id] ?: id.take(8), true) }
                    }) }
                }
            } catch (e: Exception) { runOnUiThread { list.removeAllViews(); list.addView(TextView(this).apply { text = "Could not load list: ${e.message}"; setTextColor(Color.RED) }) } }
        }
    }

    private fun openInbox() {
        val uid = supabaseUserId
        if (uid == null) { Toast.makeText(this, "Account is connecting", Toast.LENGTH_SHORT).show(); return }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        val topBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(16, 10, 12, 10); setBackgroundColor(Color.BLACK) }
        val pageTitle = TextView(this).apply { text = "Inbox"; textSize = 21f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD) }
        val closePage = TextView(this).apply { text = "✕"; textSize = 25f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(16, 4, 8, 4) }
        topBar.addView(pageTitle, LinearLayout.LayoutParams(0, 48, 1f))
        topBar.addView(closePage, LinearLayout.LayoutParams(48, 48))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 16); setBackgroundColor(Color.WHITE) }
        val search = EditText(this).apply { hint = "Search chats or users"; setSingleLine(true) }
        list.addView(search)
        val scroll = ScrollView(this).apply { addView(list); layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        val dialog = android.app.Dialog(this)
        closePage.setOnClickListener { dialog.dismiss() }
        page.addView(topBar)
        page.addView(scroll)
        dialog.setContentView(page)
        list.addView(Button(this).apply { text = "+ New message"; setOnClickListener { dialog.dismiss(); openNewMessage() } })
        list.addView(Button(this).apply { text = "Notifications"; setOnClickListener { dialog.dismiss(); openNotifications() } })
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(content)

        fun loadInbox(filter: String = "") {
            executor.execute {
                try {
                    // Separate sender/receiver queries are more reliable than a PostgREST OR filter.
                    val incoming = JSONArray(apiRequest("messages?select=id,sender_id,receiver_id,body,is_request,is_read,status,created_at&receiver_id=eq.$uid&order=created_at.desc&limit=500"))
                    val outgoing = JSONArray(apiRequest("messages?select=id,sender_id,receiver_id,body,is_request,is_read,status,created_at&sender_id=eq.$uid&order=created_at.desc&limit=500"))
                    val requests = JSONArray(apiRequest("messages?select=id,sender_id,receiver_id,body,created_at&receiver_id=eq.$uid&is_request=eq.true&order=created_at.desc"))
                    val sent = JSONArray(apiRequest("messages?select=id,sender_id,receiver_id,body,created_at&sender_id=eq.$uid&is_request=eq.true&order=created_at.desc"))
                    val hiddenRows = JSONArray(apiRequest("conversation_hides?select=peer_id&user_id=eq.$uid"))
                    val hiddenPeers = mutableSetOf<String>()
                    for (i in 0 until hiddenRows.length()) hiddenPeers.add(hiddenRows.getJSONObject(i).optString("peer_id"))

                    val allRows = mutableListOf<JSONObject>()
                    for (i in 0 until incoming.length()) allRows.add(incoming.getJSONObject(i))
                    for (i in 0 until outgoing.length()) allRows.add(outgoing.getJSONObject(i))
                    val latestByPeer = linkedMapOf<String, JSONObject>()
                    val unread = mutableMapOf<String, Int>()
                    for (row in allRows) {
                        val sender = row.optString("sender_id")
                        val receiver = row.optString("receiver_id")
                        val peer = if (sender == uid) receiver else sender
                        if (peer.isBlank() || hiddenPeers.contains(peer)) continue
                        val previous = latestByPeer[peer]
                        val created = row.optString("created_at")
                        if (previous == null || created > previous.optString("created_at")) latestByPeer[peer] = row
                        if (receiver == uid && !row.optBoolean("is_request") && !row.optBoolean("is_read")) {
                            unread[peer] = (unread[peer] ?: 0) + 1
                        }
                    }
                    val peers = latestByPeer.keys.sortedByDescending { latestByPeer[it]?.optString("created_at") ?: "" }

                    runOnUiThread {
                        if (!dialog.isShowing) return@runOnUiThread
                        content.removeAllViews()
                        fun heading(value: String) { content.addView(TextView(this).apply { text = value; textSize = 18f; setTextColor(Color.BLACK); setPadding(0, 12, 0, 6) }) }
                        val visibleRequests = (0 until requests.length()).map { requests.getJSONObject(it) }.filter { !hiddenPeers.contains(it.optString("sender_id")) }
                        val visibleSent = (0 until sent.length()).map { sent.getJSONObject(it) }.filter { !hiddenPeers.contains(it.optString("receiver_id")) }
                        heading("Message requests (${visibleRequests.size})")
                        if (visibleRequests.isEmpty()) content.addView(TextView(this).apply { text = "No new requests"; setTextColor(Color.DKGRAY) })
                        for (row in visibleRequests) {
                            val peer = row.optString("sender_id")
                            val item = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                            item.addView(Button(this).apply {
                                text = "Accept: ${peer.take(8)} — ${row.optString("body")}" 
                                setOnClickListener { executor.execute { try {
                                    apiRequest("messages?sender_id=eq.$peer&receiver_id=eq.$uid&is_request=eq.true", "PATCH", "{\"is_request\":false}", "return=minimal")
                                    runOnUiThread { loadInbox(search.text.toString()) }
                                } catch (e: Exception) { runOnUiThread { Toast.makeText(this@MainActivity, "Accept failed: ${e.message}", Toast.LENGTH_LONG).show() } } } }
                            }, LinearLayout.LayoutParams(0, -2, 1f))
                            item.addView(Button(this).apply {
                                text = "Reject"
                                setOnClickListener { android.app.AlertDialog.Builder(this@MainActivity).setMessage("Reject this message request?").setPositiveButton("Reject") { _, _ -> executor.execute { try {
                                    apiRequest("messages?id=eq.${row.optString("id")}", "DELETE", null, "return=minimal")
                                    runOnUiThread { loadInbox(search.text.toString()) }
                                } catch (e: Exception) { runOnUiThread { Toast.makeText(this@MainActivity, "Reject failed: ${e.message}", Toast.LENGTH_LONG).show() } } } }.setNegativeButton("Cancel", null).show() }
                            })
                            content.addView(item)
                        }
                        heading("Sent requests (${visibleSent.size})")
                        if (visibleSent.isEmpty()) content.addView(TextView(this).apply { text = "No pending sent requests"; setTextColor(Color.DKGRAY) })
                        for (row in visibleSent) {
                            val peer = row.optString("receiver_id")
                            content.addView(Button(this).apply {
                                text = "Waiting for ${peer.take(8)}: ${row.optString("body")}  •  View"
                                setOnClickListener { dialog.dismiss(); openChat(peer, "UNIVO User ${peer.take(8)}", false) }
                            })
                        }
                        heading("Messages")
                        val filtered = peers.filter { peer ->
                            val latest = latestByPeer[peer]
                            val preview = latest?.optString("body") ?: ""
                            peer.contains(filter, true) || preview.contains(filter, true)
                        }
                        if (filtered.isEmpty()) content.addView(TextView(this).apply { text = "No conversations found."; setTextColor(Color.DKGRAY) })
                        filtered.forEach { peer ->
                            val latest = latestByPeer[peer]
                            val preview = latest?.optString("body") ?: ""
                            val pending = latest?.optBoolean("is_request") == true
                            content.addView(Button(this).apply {
                                text = "UNIVO User ${peer.take(8)}  •  ${if (pending) "Pending request" else preview.take(34)}  •  unread ${unread[peer] ?: 0}"
                                setOnClickListener { dialog.dismiss(); openChat(peer, "UNIVO User ${peer.take(8)}", false) }
                            })
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { if (dialog.isShowing) { content.removeAllViews(); content.addView(TextView(this).apply { text = "Inbox unavailable: ${e.message}"; setTextColor(Color.RED) }) } }
                }
            }
        }

        val refreshHandler = Handler(Looper.getMainLooper())
        val refreshRunnable = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                loadInbox(search.text.toString())
                refreshHandler.postDelayed(this, 5000)
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { loadInbox(s?.toString() ?: "") }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        dialog.setOnShowListener { loadInbox(); refreshHandler.postDelayed(refreshRunnable, 5000) }
        dialog.setOnDismissListener { refreshHandler.removeCallbacks(refreshRunnable) }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.white)
        dialog.window?.setLayout(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.MATCH_PARENT
        )
    }

    private fun openNewMessage() {
        val uid = supabaseUserId ?: return
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8) }
        val search = EditText(this).apply { hint = "Search username or name"; setSingleLine(true) }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        layout.addView(search); layout.addView(scroll)
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Choose a UNIVO user").setView(layout).setNegativeButton("Close", null).create()
        var users = JSONArray()
        fun render(q: String) {
            list.removeAllViews()
            for (i in 0 until users.length()) {
                val row = users.getJSONObject(i); val id = row.optString("id")
                if (id == uid) continue
                val label = row.optString("display_name", "UNIVO User") + "  @" + row.optString("username", id.take(8))
                if (!label.contains(q, true)) continue
                list.addView(Button(this).apply { text = label; setOnClickListener { dialog.dismiss(); openChat(id, label, true) } })
            }
            if (list.childCount == 0) list.addView(TextView(this).apply { text = "No matching users."; setTextColor(Color.BLACK) })
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render(s?.toString() ?: "") }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        executor.execute { try { users = JSONArray(apiRequest("profiles?select=id,username,display_name&limit=100")); runOnUiThread { render("") } } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Could not load users: ${e.message}", Toast.LENGTH_LONG).show() } } }
        dialog.show()
    }

    private fun openChat(peerId: String, peerName: String, startRequest: Boolean, acceptRequest: Boolean = false) {
        val uid = supabaseUserId ?: return
        if (acceptRequest) executor.execute { try { apiRequest("messages?sender_id=eq.$peerId&receiver_id=eq.$uid&is_request=eq.true", "PATCH", "{\"is_request\":false}", "return=minimal") } catch (_: Exception) { } }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8) }
        val messages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(messages); layoutParams = LinearLayout.LayoutParams(-1, 340) }
        val input = EditText(this).apply { hint = "Write a message..." }
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(Button(this).apply { text = "Block"; setOnClickListener { confirmBlockUser(peerId, peerName) } })
        controls.addView(Button(this).apply { text = "Unblock"; setOnClickListener { confirmUnblockUser(peerId, peerName) } })
        controls.addView(Button(this).apply { text = "Report"; setOnClickListener { reportUser(peerId, peerName) } })
        controls.addView(Button(this).apply { text = "Delete chat"; setOnClickListener { android.app.AlertDialog.Builder(this@MainActivity).setMessage("Hide this conversation from your Inbox? The other user will keep their copy.").setPositiveButton("Hide") { _, _ -> executor.execute { try { apiRequest("conversation_hides?user_id=eq.$uid&peer_id=eq.$peerId", "DELETE", null, "return=minimal"); apiRequest("conversation_hides", "POST", JSONObject().put("user_id", uid).put("peer_id", peerId).toString(), "return=minimal"); runOnUiThread { Toast.makeText(this@MainActivity, "Conversation hidden from your Inbox", Toast.LENGTH_SHORT).show() } } catch (e: Exception) { runOnUiThread { Toast.makeText(this@MainActivity, "Delete failed: ${e.message}", Toast.LENGTH_LONG).show() } } } }.setNegativeButton("Cancel", null).show() } })
        layout.addView(controls); layout.addView(scroll); layout.addView(input)
        val dialog = android.app.AlertDialog.Builder(this).setTitle(peerName).setView(layout).setPositiveButton("Send", null).setNegativeButton("Close", null).create()
        val handler = Handler(Looper.getMainLooper())
        var active = true
        val refresh = object : Runnable {
            override fun run() {
                if (!active || !dialog.isShowing) return
                executor.execute {
                    try {
                        val rows = JSONArray(apiRequest("messages?select=id,sender_id,receiver_id,body,created_at,is_read,status,is_request&or=(and(sender_id.eq.$uid,receiver_id.eq.$peerId),and(sender_id.eq.$peerId,receiver_id.eq.$uid))&order=created_at.asc"))
                        apiRequest("messages?sender_id=eq.$peerId&receiver_id=eq.$uid&is_request=eq.false&is_read=eq.false", "PATCH", "{\"is_read\":true,\"status\":\"read\"}", "return=minimal")
                        runOnUiThread {
                            if (!active || !dialog.isShowing) return@runOnUiThread
                            messages.removeAllViews()
                            for (i in 0 until rows.length()) {
                                val row = rows.getJSONObject(i); val mine = row.optString("sender_id") == uid
                                messages.addView(TextView(this@MainActivity).apply { text = (if (mine) "You: " else "$peerName: ") + row.optString("body") + if (mine) { if (row.optBoolean("is_read")) "  ✓✓ Read" else "  ✓ Sent" } else ""; textSize = 16f; setTextColor(Color.BLACK); gravity = if (mine) Gravity.END else Gravity.START; setPadding(6, 8, 6, 8) })
                            }
                            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                        }
                    } catch (e: Exception) { runOnUiThread { if (active) Toast.makeText(this@MainActivity, "Chat refresh failed: ${e.message}", Toast.LENGTH_SHORT).show() } }
                }
                handler.postDelayed(this, 2000)
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val body = input.text.toString().trim(); if (body.isBlank()) { input.error = "Type a message"; return@setOnClickListener }
                executor.execute {
                    try {
                        val blocked = JSONArray(apiRequest("user_blocks?select=blocked_id&or=(and(blocker_id.eq.$uid,blocked_id.eq.$peerId),and(blocker_id.eq.$peerId,blocked_id.eq.$uid))"))
                        if (blocked.length() > 0) throw Exception("Messaging unavailable: this user is blocked")
                        val request = startRequest && !acceptRequest
                        // Sending a fresh message should restore a conversation previously hidden by this user.
                        apiRequest("conversation_hides?user_id=eq.$uid&peer_id=eq.$peerId", "DELETE", null, "return=minimal")
                        apiRequest("messages", "POST", JSONObject().put("sender_id", uid).put("receiver_id", peerId).put("body", body).put("is_request", request).put("is_read", false).put("status", "sent").toString(), "return=minimal")
                        sendNotification(peerId, "message", "Sent you a message", null)
                        runOnUiThread { input.text.clear(); Toast.makeText(this@MainActivity, "Message sent", Toast.LENGTH_SHORT).show() }
                    } catch (e: Exception) { runOnUiThread { Toast.makeText(this@MainActivity, "Message failed: ${e.message}", Toast.LENGTH_LONG).show() } }
                }
            }
            handler.post(refresh)
        }
        dialog.setOnDismissListener { active = false; handler.removeCallbacks(refresh) }
        dialog.show()
    }

    private fun confirmBlockUser(peerId: String, peerName: String) {
        val uid = supabaseUserId ?: return
        android.app.AlertDialog.Builder(this).setMessage("Block $peerName? They won't be able to message you.").setPositiveButton("Block") { _, _ ->
            executor.execute { try {
                val existing = JSONArray(apiRequest("user_blocks?select=id&blocker_id=eq.$uid&blocked_id=eq.$peerId"))
                if (existing.length() > 0) { runOnUiThread { Toast.makeText(this, "User already blocked", Toast.LENGTH_SHORT).show() }; return@execute }
                apiRequest("user_blocks", "POST", JSONObject().put("blocker_id", uid).put("blocked_id", peerId).toString(), "return=minimal")
                runOnUiThread { Toast.makeText(this, "User blocked successfully", Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Block failed: ${e.message}", Toast.LENGTH_LONG).show() } } }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun confirmUnblockUser(peerId: String, peerName: String) {
        val uid = supabaseUserId ?: return
        android.app.AlertDialog.Builder(this).setMessage("Unblock $peerName?").setPositiveButton("Unblock") { _, _ ->
            executor.execute { try {
                apiRequest("user_blocks?blocker_id=eq.$uid&blocked_id=eq.$peerId", "DELETE", null, "return=minimal")
                runOnUiThread { Toast.makeText(this, "User unblocked", Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Unblock failed: ${e.message}", Toast.LENGTH_LONG).show() } } }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun reportUser(peerId: String, peerName: String) {
        val uid = supabaseUserId ?: return
        val reasons = arrayOf("Spam", "Harassment", "Fake account", "Inappropriate content", "Other")
        android.app.AlertDialog.Builder(this).setTitle("Report $peerName").setItems(reasons) { _, which ->
            executor.execute { try { apiRequest("user_reports", "POST", JSONObject().put("reporter_id", uid).put("reported_id", peerId).put("reason", reasons[which]).toString(), "return=minimal"); runOnUiThread { Toast.makeText(this, "Report submitted", Toast.LENGTH_SHORT).show() } } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Report failed: ${e.message}", Toast.LENGTH_LONG).show() } } }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun sendNotification(recipient: String, type: String, body: String, entityId: String?) {
        val actor = supabaseUserId ?: return
        if (recipient == actor) return
        executor.execute {
            try {
                val data = JSONObject().put("recipient_id", recipient).put("actor_id", actor).put("type", type).put("body", body)
                if (entityId != null) data.put("entity_id", entityId)
                apiRequest("notifications", "POST", data.toString(), "return=minimal")
            } catch (_: Exception) { }
        }
    }

    private fun openNotifications() {
        val uid = supabaseUserId ?: return
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8) }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("UNIVO Notifications").setView(scroll).setNegativeButton("Close", null).create()
        list.addView(TextView(this).apply { text = "Loading notifications..."; setTextColor(Color.DKGRAY) })
        dialog.show()
        executor.execute {
            try {
                val rows = JSONArray(apiRequest("notifications?select=body,type,created_at,actor_id&recipient_id=eq.$uid&order=created_at.desc&limit=100"))
                val actorIds = (0 until rows.length()).map { rows.getJSONObject(it).optString("actor_id") }.filter { it.isNotBlank() }.distinct()
                val profiles = if (actorIds.isNotEmpty()) JSONArray(apiRequest("profiles?select=id,username,display_name&id=in.(${actorIds.joinToString(",")})")) else JSONArray()
                val names = mutableMapOf<String, String>()
                for (i in 0 until profiles.length()) {
                    val p = profiles.getJSONObject(i)
                    val display = p.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: "UNIVO User"
                    val username = p.optString("username").takeIf { it.isNotBlank() && it != "null" }
                    names[p.optString("id")] = if (username != null) "$display (@$username)" else display
                }
                runOnUiThread {
                    list.removeAllViews()
                    list.addView(TextView(this).apply { text = "${rows.length()} notifications"; setTextColor(Color.DKGRAY); setPadding(4, 4, 4, 10) })
                    if (rows.length() == 0) list.addView(TextView(this).apply { text = "No notifications yet."; setTextColor(Color.BLACK) })
                    for (i in 0 until rows.length()) {
                        val row = rows.getJSONObject(i)
                        val actor = row.optString("actor_id")
                        val who = names[actor] ?: if (actor.isNotBlank()) "UNIVO User ${actor.take(8)}" else "UNIVO"
                        val body = row.optString("body")
                        val type = row.optString("type").replaceFirstChar { it.uppercase() }
                        list.addView(TextView(this).apply {
                            text = "$who\n$type • $body\n${row.optString("created_at")}"
                            textSize = 15f; setTextColor(Color.BLACK); setPadding(8, 10, 8, 10)
                        })
                        list.addView(View(this).apply { setBackgroundColor(Color.LTGRAY); layoutParams = LinearLayout.LayoutParams(-1, 1) })
                    }
                }
            } catch (e: Exception) { runOnUiThread { list.removeAllViews(); list.addView(TextView(this).apply { text = "Notifications unavailable: ${e.message}"; setTextColor(Color.RED) }) } }
        }
    }

    // VIDEO OPTIONS: OWNER DELETE + COMMUNITY REPORT
    private fun openVideoOptions() {
        val options = if (currentCreatorId() == supabaseUserId) {
            arrayOf("Delete my video", "Cancel")
        } else {
            arrayOf("Report video", "Cancel")
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Video options")
            .setItems(options) { dialog, which ->
                if (which == 0) {
                    if (currentCreatorId() == supabaseUserId) confirmDeleteCurrentVideo()
                    else reportCurrentVideo()
                }
            }.show()
    }

    private fun confirmDeleteCurrentVideo() {
        val id = currentVideoId() ?: run {
            Toast.makeText(this, "Video details unavailable", Toast.LENGTH_SHORT).show(); return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Delete video?")
            .setMessage("This will remove your video from UNIVO. This cannot be undone.")
            .setPositiveButton("Delete") { _, _ -> deleteCurrentVideo(id) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteCurrentVideo(videoId: String) {
        val uid = supabaseUserId ?: return
        executor.execute {
            try {
                val rows = JSONArray(apiRequest("videos?select=id,user_id,storage_path&id=eq.$videoId&user_id=eq.$uid"))
                if (rows.length() == 0) throw Exception("Only the video owner can delete this video")
                val path = rows.getJSONObject(0).optString("storage_path")
                apiRequest("videos?id=eq.$videoId&user_id=eq.$uid", "DELETE", null, "return=minimal")
                if (path.isNotBlank() && path != "null") {
                    val encodedPath = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                    val connection = URL("$supabaseUrl/storage/v1/object/videos/$encodedPath").openConnection() as HttpURLConnection
                    try {
                        connection.requestMethod = "DELETE"
                        connection.setRequestProperty("apikey", supabaseKey)
                        connection.setRequestProperty("Authorization", "Bearer ${supabaseAccessToken ?: ""}")
                        val code = connection.responseCode
                        if (code !in 200..299 && code != 404) throw Exception("Storage delete failed: HTTP $code")
                    } finally { connection.disconnect() }
                }
                runOnUiThread {
                    Toast.makeText(this, "Video deleted", Toast.LENGTH_SHORT).show()
                    loadFeedVideos()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Delete failed: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun reportCurrentVideo() {
        val videoId = currentVideoId() ?: run {
            Toast.makeText(this, "Video details unavailable", Toast.LENGTH_SHORT).show(); return
        }
        val reasons = arrayOf("Spam", "Harassment", "Fake account", "Inappropriate content", "Copyright", "Other")
        android.app.AlertDialog.Builder(this)
            .setTitle("Report video")
            .setItems(reasons) { _, which ->
                val uid = supabaseUserId ?: return@setItems
                executor.execute {
                    try {
                        val payload = JSONObject()
                            .put("reporter_id", uid)
                            .put("video_id", videoId)
                            .put("reason", reasons[which])
                        apiRequest("video_reports", "POST", payload.toString(), "return=minimal")
                        runOnUiThread { Toast.makeText(this, "Report submitted. Thank you.", Toast.LENGTH_LONG).show() }
                    } catch (e: Exception) {
                        runOnUiThread { Toast.makeText(this, "Report could not be submitted: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    // VIDEO UPLOAD + DATABASE SAVE

    private fun uploadVideo(uri: Uri) {
        val token = supabaseAccessToken
        val uid = supabaseUserId

        if (token == null || uid == null) {
            Toast.makeText(
                this,
                "Please wait for Supabase login",
                Toast.LENGTH_LONG
            ).show()
            signInSupabase()
            return
        }

        val fileName = getVideoName(uri)

        if (!fileName.lowercase().endsWith(".mp4")) {
            Toast.makeText(
                this,
                "Please select an MP4 video",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        status.text = "Uploading video..."

        executor.execute {
            var storageConnection: HttpURLConnection? = null

            try {
                val safeName =
                    "${UUID.randomUUID()}_${fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}"

                val objectPath = "$uid/$safeName"

                val uploadUrl =
                    "$supabaseUrl/storage/v1/object/videos/$objectPath"

                storageConnection = URL(uploadUrl)
                    .openConnection() as HttpURLConnection

                storageConnection.requestMethod = "POST"
                storageConnection.setRequestProperty("apikey", supabaseKey)
                storageConnection.setRequestProperty(
                    "Authorization",
                    "Bearer $token"
                )
                storageConnection.setRequestProperty(
                    "Content-Type",
                    "video/mp4"
                )
                storageConnection.setRequestProperty("x-upsert", "false")
                storageConnection.doOutput = true
                storageConnection.setChunkedStreamingMode(64 * 1024)

                val input = contentResolver.openInputStream(uri)
                    ?: throw Exception("Cannot open selected video")

                input.use { source ->
                    storageConnection.outputStream.use { destination ->
                        source.copyTo(destination)
                    }
                }

                val responseCode = storageConnection.responseCode

                val responseStream =
                    if (responseCode in 200..299) {
                        storageConnection.inputStream
                    } else {
                        storageConnection.errorStream
                    }

                val response = responseStream
                    ?.bufferedReader()
                    ?.use { it.readText() } ?: ""

                if (responseCode !in 200..299) {
                    throw Exception(response)
                }

                val publicUrl =
                    "$supabaseUrl/storage/v1/object/public/videos/$objectPath"

                // SAVE VIDEO DETAILS IN SUPABASE DATABASE

                var metadataConnection: HttpURLConnection? = null

                try {
                    metadataConnection = URL(
                        "$supabaseUrl/rest/v1/videos"
                    ).openConnection() as HttpURLConnection

                    metadataConnection.requestMethod = "POST"
                    metadataConnection.setRequestProperty(
                        "apikey",
                        supabaseKey
                    )
                    metadataConnection.setRequestProperty(
                        "Authorization",
                        "Bearer $token"
                    )
                    metadataConnection.setRequestProperty(
                        "Content-Type",
                        "application/json"
                    )
                    metadataConnection.setRequestProperty(
                        "Prefer",
                        "return=minimal"
                    )
                    metadataConnection.doOutput = true

                    val videoData = JSONObject()
                        .put("user_id", uid)
                        .put("video_url", publicUrl)
                        .put("storage_path", objectPath)
                        .put("title", fileName)

                    metadataConnection.outputStream.use {
                        it.write(
                            videoData.toString().toByteArray(Charsets.UTF_8)
                        )
                    }

                    val metadataCode = metadataConnection.responseCode

                    if (metadataCode !in 200..299) {
                        val error = metadataConnection.errorStream
                            ?.bufferedReader()
                            ?.use { it.readText() } ?: ""

                        throw Exception("Database save failed: $error")
                    }

                } finally {
                    metadataConnection?.disconnect()
                }

                publishedVideoUrl = publicUrl

                runOnUiThread {
                    status.text = "Video published on UNIVO!"

                    android.app.AlertDialog.Builder(this)
                        .setTitle("Upload successful!")
                        .setMessage(
                            "Your video is uploaded and saved.\n\nPublic link:\n$publicUrl"
                        )
                        .setPositiveButton("Copy link") { _, _ ->
                            copyLink(publicUrl)
                        }
                        .setNegativeButton("Close", null)
                        .show()

                    // REFRESH FEED AND SHOW NEW VIDEO
                    loadFeedVideos(publicUrl)
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Video upload failed"

                    Toast.makeText(
                        this,
                        "Upload failed: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                storageConnection?.disconnect()
            }
        }
    }

    private fun uploadAvatar(uri: Uri) {
        val uid = supabaseUserId ?: return
        val token = supabaseAccessToken ?: return
        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                val mime = contentResolver.getType(uri) ?: "image/jpeg"
                val ext = if (mime.contains("png")) "png" else "jpg"
                val path = "$uid/avatar_${System.currentTimeMillis()}.$ext"
                connection = URL("$supabaseUrl/storage/v1/object/avatars/$path").openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("apikey", supabaseKey)
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", mime)
                connection.setRequestProperty("x-upsert", "true")
                connection.doOutput = true
                contentResolver.openInputStream(uri)?.use { input -> connection.outputStream.use { output -> input.copyTo(output) } } ?: throw Exception("Cannot read image")
                if (connection.responseCode !in 200..299) throw Exception(connection.errorStream?.bufferedReader()?.use { it.readText() } ?: "Storage upload failed")
                val publicUrl = "$supabaseUrl/storage/v1/object/public/avatars/$path"
                apiRequest("profiles?id=eq.$uid", "PATCH", JSONObject().put("avatar_url", publicUrl).toString(), "return=minimal")
                currentAvatarUrl = publicUrl
                runOnUiThread { Toast.makeText(this, "Profile photo uploaded. Reopen Profile to view it.", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) { runOnUiThread { Toast.makeText(this, "Photo upload failed: ${e.message}", Toast.LENGTH_LONG).show() } }
            finally { connection?.disconnect() }
        }
    }

    private fun getVideoName(uri: Uri): String {
        var name = "UNIVO_video.mp4"

        val cursor: Cursor? = contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )

        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                )

                if (index >= 0) {
                    name = it.getString(index) ?: name
                }
            }
        }

        return name
    }

    private fun copyLink(link: String) {
        val clipboard =
            getSystemService(CLIPBOARD_SERVICE) as ClipboardManager

        clipboard.setPrimaryClip(
            ClipData.newPlainText("UNIVO video link", link)
        )

        Toast.makeText(
            this,
            "Video link copied!",
            Toast.LENGTH_SHORT
        ).show()
    }

    // SHARE PAGE

    private fun openSharePage() {
        val dialog = android.app.Dialog(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(18, 14, 18, 18)
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val search = TextView(this).apply {
            text = "⌕"
            textSize = 30f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(8, 4, 8, 4)
            setOnClickListener { shareWithFriends() }
        }
        val title = TextView(this).apply {
            text = "Send to"
            textSize = 21f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
        }
        val close = TextView(this).apply {
            text = "×"
            textSize = 34f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(8, 0, 8, 0)
            setOnClickListener { dialog.dismiss() }
        }
        titleRow.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
        titleRow.addView(title, LinearLayout.LayoutParams(0, -2, 3f))
        titleRow.addView(close, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(titleRow)

        val friendHint = TextView(this).apply {
            text = "Your friends"
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(4, 14, 4, 8)
        }
        page.addView(friendHint)
        val friends = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // Keep the friend destination separate from app shortcuts below so apps are not duplicated.
        val friendNames = listOf("Share to Friends")
        friendNames.forEach { friend ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(5, 4, 5, 8)
            }
            val avatar = TextView(this).apply {
                text = when (friend) {
                    "Share to Friends" -> "👥"
                    "WhatsApp" -> "🟢"
                    "Instagram" -> "📷"
                    "Messenger" -> "💬"
                    else -> "✈️"
                }
                textSize = 27f
                gravity = Gravity.CENTER
                setBackgroundColor(Color.rgb(238, 238, 238))
                layoutParams = LinearLayout.LayoutParams(62, 62)
            }
            item.addView(avatar)
            item.addView(TextView(this).apply {
                text = friend
                textSize = 10f
                setTextColor(Color.BLACK)
                gravity = Gravity.CENTER
            })
            item.setOnClickListener {
                when (friend) {
                    "Share to Friends" -> shareWithFriends()
                    "WhatsApp" -> shareToApp("com.whatsapp")
                    "Instagram" -> shareToApp("com.instagram.android")
                    "Messenger" -> shareToApp("com.facebook.orca")
                    "Telegram" -> shareToApp("org.telegram.messenger")
                }
            }
            friends.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        page.addView(friends)

        val scroll = ScrollView(this)
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun shareActionRow(items: List<Pair<String, () -> Unit>>) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 12)
            }
            items.forEach { (label, action) ->
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(2, 4, 2, 4)
                    isClickable = true
                    setOnClickListener { action() }
                }
                val icon = TextView(this).apply {
                    text = when (label) {
                        "Repost" -> "🔁"
                        "Copy link" -> "🔗"
                        "WhatsApp" -> "☏"
                        "Status" -> "◉"
                        "Facebook" -> "f"
                        "Report" -> "⚠"
                        "Not interested" -> "♥"
                        "Add to Story" -> "⊕"
                        "Create group" -> "👥"
                        "Duet" -> "◐"
                        "Save video" -> "🔖"
                        "QR Code" -> "▦"
                        else -> "•"
                    }
                    textSize = 29f
                    gravity = Gravity.CENTER
                    setTextColor(Color.DKGRAY)
                    setBackgroundColor(Color.rgb(239, 239, 239))
                    layoutParams = LinearLayout.LayoutParams(58, 58)
                }
                item.addView(icon)
                item.addView(TextView(this).apply {
                    text = label
                    textSize = 11f
                    setTextColor(Color.BLACK)
                    gravity = Gravity.CENTER
                    setPadding(0, 6, 0, 0)
                })
                row.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
            }
            rows.addView(row)
        }
        shareActionRow(listOf(
            "Repost" to { Toast.makeText(this, "Repost will be available later.", Toast.LENGTH_SHORT).show() },
            "Copy link" to { publishedVideoUrl?.let { copyLink(it) } ?: showNotPublished() },
            "Save video" to { saveVideo() },
            "QR Code" to { Toast.makeText(this, "QR Code will be available with a public video link.", Toast.LENGTH_SHORT).show() },
            "Report" to { openVideoOptions() }
        ))
        shareActionRow(listOf(
            "Status" to { shareToApp("com.whatsapp") },
            "Facebook" to { shareToApp("com.facebook.katana") },
            "Not interested" to { Toast.makeText(this, "Feedback saved", Toast.LENGTH_SHORT).show() },
            "Add to Story" to { Toast.makeText(this, "Story feature will be available later.", Toast.LENGTH_SHORT).show() },
            "Create group" to { shareWithFriends() }
        ))
        // Keep app destinations in the top friend/share row only; do not repeat them here.
        shareActionRow(listOf(
            "Duet" to { Toast.makeText(this, "Duet feature will be available later.", Toast.LENGTH_SHORT).show() },
            "Messages" to { shareBySms() }
        ))
        scroll.addView(rows)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog.setContentView(page)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.setLayout(
            android.view.WindowManager.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.62f).toInt()
        )
        dialog.window?.setGravity(Gravity.BOTTOM)
    }

    private fun showNotPublished() {
        Toast.makeText(
            this,
            "Upload your video first to get a public link.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun shareToApp(packageName: String) {
        val link = publishedVideoUrl

        val message = if (link != null) {
            "Check out this video on UNIVO!\n$link"
        } else {
            "Check out UNIVO!"
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            setPackage(packageName)
        }

        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "This app is not installed.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun shareBySms() {
        val link = publishedVideoUrl

        val message = if (link != null) {
            "Check out this video on UNIVO!\n$link"
        } else {
            "Check out UNIVO!"
        }

        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:")
            putExtra("sms_body", message)
        }

        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "No messaging app found.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun shareWithFriends() {
        val link = publishedVideoUrl

        val message = if (link != null) {
            "Check out this video on UNIVO!\n$link"
        } else {
            "Check out UNIVO!"
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }

        startActivity(
            Intent.createChooser(intent, "Share video with friends")
        )
    }

    // SAVE VIDEO

    private fun saveVideo() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/mp4"
            putExtra(Intent.EXTRA_TITLE, "UNIVO_video.mp4")
        }

        try {
            startActivityForResult(intent, 101)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Unable to save video.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun copyVideoTo(destination: Uri) {
        try {
            val source = currentVideoUri
                ?: Uri.parse(
                    "android.resource://$packageName/${R.raw.sample_video}"
                )

            val input = if (source.scheme == "http" ||
                source.scheme == "https"
            ) {
                URL(source.toString()).openStream()
            } else {
                contentResolver.openInputStream(source)
            } ?: throw Exception("Cannot open video")

            val output = contentResolver.openOutputStream(destination)
                ?: throw Exception("Cannot create file")

            input.use { inputStream ->
                output.use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }

            Toast.makeText(
                this,
                "Video saved successfully!",
                Toast.LENGTH_LONG
            ).show()

        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Video save failed: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // COMMENTS

    private fun openComments() {
        if (auth.currentUser == null) {
            signInUser()

            Toast.makeText(
                this,
                "Please wait and try again",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 12, 20, 8)
        }

        val commentInput = EditText(this).apply {
            hint = "Write a comment..."
            textSize = 16f
            minLines = 2
        }

        val commentsTitle = TextView(this).apply {
            text = "Comments"
            textSize = 18f
            setPadding(0, 16, 0, 8)
        }

        val commentsList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(this).apply {
            addView(commentsList)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                220
            )
        }

        layout.addView(commentInput)
        layout.addView(commentsTitle)
        layout.addView(scroll)

        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("UNIVO Comments")
            .setView(layout)
            .setPositiveButton("Post", null)
            .setNegativeButton("Close", null)
            .create()

        fun loadComments() {
            db.collection("videos")
                .document(currentVideoId() ?: "sample_video")
                .collection("comments")
                .get()
                .addOnSuccessListener { result ->
                    commentsList.removeAllViews()

                    val documents = result.documents.sortedBy {
                        it.getTimestamp("createdAt")
                            ?.toDate()?.time ?: 0L
                    }

                    if (documents.isEmpty()) {
                        val empty = TextView(this).apply {
                            text = "No comments yet. Be the first!"
                            textSize = 15f
                        }
                        commentsList.addView(empty)
                    }

                    documents.forEach { document ->
                        val message =
                            document.getString("text") ?: ""

                        val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                        item.addView(TextView(this).apply {
                            text = "• $message"
                            textSize = 16f
                            setTextColor(Color.BLACK)
                            setPadding(4, 8, 4, 2)
                        })
                        item.addView(TextView(this).apply {
                            text = "↳ Reply"
                            textSize = 13f
                            setTextColor(Color.rgb(30, 90, 180))
                            setPadding(12, 0, 4, 8)
                            setOnClickListener {
                                val replyInput = EditText(this@MainActivity).apply { hint = "Write a reply..." }
                                android.app.AlertDialog.Builder(this@MainActivity)
                                    .setTitle("Reply to comment").setView(replyInput)
                                    .setPositiveButton("Send") { _, _ ->
                                        val reply = replyInput.text.toString().trim()
                                        if (reply.isNotEmpty()) {
                                            document.reference.collection("replies").add(
                                                hashMapOf("text" to reply, "uid" to auth.currentUser?.uid, "createdAt" to FieldValue.serverTimestamp())
                                            ).addOnSuccessListener { Toast.makeText(this@MainActivity, "Reply posted", Toast.LENGTH_SHORT).show(); loadComments() }
                                        }
                                    }.setNegativeButton("Cancel", null).show()
                            }
                        })
                        commentsList.addView(item)
                        document.reference.collection("replies").get().addOnSuccessListener { replies ->
                            replies.documents.forEach { replyDoc ->
                                commentsList.addView(TextView(this).apply {
                                    text = "      ↳ ${replyDoc.getString("text") ?: ""}"
                                    textSize = 14f
                                    setTextColor(Color.DKGRAY)
                                    setPadding(4, 2, 4, 4)
                                })
                            }
                        }
                    }
                }
                .addOnFailureListener {
                    Toast.makeText(
                        this,
                        "Could not load comments",
                        Toast.LENGTH_SHORT
                    ).show()
                }
        }

        dialog.setOnShowListener {
            dialog.getButton(
                android.app.AlertDialog.BUTTON_POSITIVE
            ).setOnClickListener {
                val message =
                    commentInput.text.toString().trim()

                if (message.isEmpty()) {
                    commentInput.error = "Write a comment first"
                    return@setOnClickListener
                }

                val comment = hashMapOf(
                    "text" to message,
                    "uid" to auth.currentUser?.uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )

                db.collection("videos")
                    .document(currentVideoId() ?: "sample_video")
                    .collection("comments")
                    .add(comment)
                    .addOnSuccessListener {
                        commentInput.text.clear()
                        loadComments()
                        currentCreatorId()?.let { owner -> sendNotification(owner, "comment", "Commented on your video", currentVideoId()) }

                        Toast.makeText(
                            this,
                            "Comment posted!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .addOnFailureListener {
                        Toast.makeText(
                            this,
                            "Comment failed. Check Firestore rules.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }

        loadComments()
        dialog.show()
    }

    // SAMPLE VIDEO PLAYER

    private fun playSampleVideo() {
        player?.release()

        currentVideoUri = Uri.parse(
            "android.resource://$packageName/${R.raw.sample_video}"
        )

        publishedVideoUrl = null

        player = ExoPlayer.Builder(this).build().also { exoPlayer ->
            videoView.player = exoPlayer

            exoPlayer.setMediaItem(
                MediaItem.fromUri(currentVideoUri!!)
            )

            exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    // VIDEO PICKER

    private fun chooseVideo() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "video/*"
        }

        startActivityForResult(intent, 100)
    }

    @Deprecated("Deprecated Android callback")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 100 &&
            resultCode == Activity.RESULT_OK
        ) {
            val uri = data?.data ?: return

            currentVideoUri = uri

            player?.setMediaItem(MediaItem.fromUri(uri))
            player?.repeatMode = Player.REPEAT_MODE_ONE
            player?.prepare()
            player?.play()

            status.text = "Your selected video is playing"

            android.app.AlertDialog.Builder(this)
                .setTitle("Publish video?")
                .setMessage(
                    "Upload this MP4 video publicly to UNIVO?"
                )
                .setPositiveButton("Upload") { _, _ ->
                    uploadVideo(uri)
                }
                .setNegativeButton("Not now", null)
                .show()
        }

        if (requestCode == 101 && resultCode == Activity.RESULT_OK) {
            val destination = data?.data ?: return
            copyVideoTo(destination)
        }
        if (requestCode == 102 && resultCode == Activity.RESULT_OK) {
            val imageUri = data?.data ?: return
            uploadAvatar(imageUri)
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }

    override fun onDestroy() {
        pendingSingleTap?.let { feedTapHandler.removeCallbacks(it) }
        feedTapHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
        executor.shutdown()
    }
}
