
package com.univo.editor

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.database.Cursor
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.MotionEvent
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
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
    private var likeButtonView: Button? = null
    private var likeCountView: TextView? = null
    private var followButtonView: Button? = null
    private var followingCurrentCreator = false
    private var currentVideoUri: Uri? = null
    private var publishedVideoUrl: String? = null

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

        val logo = TextView(this).apply {
            text = "UNIVO"
            textSize = 27f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        val tabs = TextView(this).apply {
            text = "       Following     |     For You"
            textSize = 15f
            setTextColor(Color.WHITE)
            setOnClickListener { openFollowingFeed() }
        }

        header.addView(logo)
        header.addView(tabs)

        videoView = PlayerView(this).apply {
            useController = false
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        // SWIPE UP / DOWN TO CHANGE VIDEO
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

                    if (abs(differenceY) > 80 &&
                        abs(differenceY) > abs(differenceX)
                    ) {
                        if (differenceY < 0) playNextVideo() else playPreviousVideo()
                    } else if (abs(differenceY) < 25 && abs(differenceX) < 25) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 350L) {
                            if (!liked) toggleLike()
                            Toast.makeText(this, "♥", Toast.LENGTH_SHORT).show()
                            lastTapTime = 0L
                        } else {
                            lastTapTime = now
                        }
                    }
                    true
                }

                else -> true
            }
        }

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(16, 8, 16, 12)
            setBackgroundColor(Color.BLACK)
        }

        status = TextView(this).apply {
            text = "Welcome to UNIVO!"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 12)
        }

        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
        }

        val likeButton = Button(this).apply {
            text = "♡ Like"
            likeButtonView = this
            setOnClickListener { toggleLike() }
        }
        likeCountView = TextView(this).apply {
            text = "0 likes"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(6, 0, 6, 0)
        }
        followButtonView = Button(this).apply {
            text = "Follow"
            setOnClickListener { toggleFollow() }
        }

        val commentButton = Button(this).apply {
            text = "Comment"
            setOnClickListener {
                openComments()
            }
        }

        val shareButton = Button(this).apply {
            text = "Share"
            setOnClickListener {
                openSharePage()
            }
        }

        actions.addView(likeButton)
        actions.addView(likeCountView)
        actions.addView(followButtonView)
        actions.addView(commentButton)
        actions.addView(shareButton)

        overlay.addView(status)
        overlay.addView(actions)

        val uploadButton = Button(this).apply {
            text = "+ Upload Video"
            setOnClickListener {
                chooseVideo()
            }
        }

        val bottom = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(2, 8, 2, 8)
        }
        fun nav(label: String, action: () -> Unit) {
            bottom.addView(TextView(this).apply {
                text = label
                textSize = 11f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(7, 10, 7, 10)
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        nav("HOME") { loadFeedVideos() }
        nav("DISCOVER") { openDiscover() }
        nav("UPLOAD") { chooseVideo() }
        nav("INBOX") { openInbox() }
        nav("PROFILE") { openProfile() }

        root.addView(header)
        root.addView(videoView)
        root.addView(overlay)
        root.addView(uploadButton)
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
                connection = URL(
                    "$supabaseUrl/auth/v1/signup"
                ).openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.setRequestProperty("apikey", supabaseKey)
                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )
                connection.doOutput = true

                connection.outputStream.use {
                    it.write(
                        """{"data":{}}""".toByteArray(Charsets.UTF_8)
                    )
                }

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

                val json = JSONObject(response)
                val user = json.getJSONObject("user")

                supabaseAccessToken = json.getString("access_token")
                supabaseUserId = user.getString("id")

                runOnUiThread {
                    status.text = "UNIVO connected!"
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Supabase login failed"
                    Toast.makeText(
                        this,
                        "Supabase login failed: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                connection?.disconnect()
            }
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

    // PLAY SELECTED FEED VIDEO
    // One ExoPlayer instance + playlist avoids rebuilding the player on every swipe.
    private fun playFeedVideo(index: Int) {
        if (feedVideoUrls.isEmpty()) return
        if (index !in feedVideoUrls.indices) return

        feedIndex = index
        val videoUrl = feedVideoUrls[index]
        currentVideoUri = Uri.parse(videoUrl)
        publishedVideoUrl = videoUrl

        val exoPlayer = player ?: ExoPlayer.Builder(this).build().also {
            player = it
            videoView.player = it
        }

        val playlist = feedVideoUrls.map { url ->
            MediaItem.fromUri(url)
        }

        exoPlayer.setMediaItems(playlist, index, 0L)
        // ExoPlayer playlist keeps the next item ready for quicker swipes.
        exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        liked = false
        likeCount = 0
        likeButtonView?.text = "♡ Like"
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
            exoPlayer.seekToNextMediaItem()
            exoPlayer.playWhenReady = true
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
            exoPlayer.seekToPreviousMediaItem()
            exoPlayer.playWhenReady = true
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
                    likeButtonView?.text = if (liked) "♥ Liked" else "♡ Like"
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
        likeButtonView?.text = if (newLiked) "♥ Liked" else "♡ Like"
        likeCountView?.text = "$likeCount likes"
        executor.execute {
            try {
                if (newLiked) {
                    apiRequest("video_likes", "POST",
                        JSONObject().put("video_id", videoId).put("user_id", uid).toString(), "return=minimal")
                } else {
                    apiRequest("video_likes?video_id=eq.$videoId&user_id=eq.$uid", "DELETE")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    liked = !newLiked
                    likeCount = (likeCount + if (newLiked) -1 else 1).coerceAtLeast(0)
                    likeButtonView?.text = if (liked) "♥ Liked" else "♡ Like"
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
                if (next) apiRequest("follows", "POST",
                    JSONObject().put("follower_id", uid).put("following_id", creator).toString(), "return=minimal")
                else apiRequest("follows?follower_id=eq.$uid&following_id=eq.$creator", "DELETE")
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
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 10, 18, 10) }
        val scroll = ScrollView(this).apply { addView(list) }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Discover • Trending videos")
            .setView(scroll).setNegativeButton("Close", null).create()
        executor.execute {
            try {
                val likes = JSONArray(apiRequest("video_likes?select=video_id"))
                val counts = mutableMapOf<String, Int>()
                for (i in 0 until likes.length()) {
                    val id = likes.getJSONObject(i).optString("video_id")
                    counts[id] = (counts[id] ?: 0) + 1
                }
                val ids = feedVideoIds.indices.sortedByDescending { counts[feedVideoIds[it]] ?: 0 }
                runOnUiThread {
                    if (ids.isEmpty()) list.addView(TextView(this).apply { text = "No public videos yet" })
                    ids.forEach { index ->
                        list.addView(Button(this).apply {
                            text = "${feedTitles.getOrNull(index) ?: "UNIVO video"}  •  ${counts[feedVideoIds[index]] ?: 0} likes"
                            setOnClickListener { dialog.dismiss(); playFeedVideo(index) }
                        })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { list.addView(TextView(this).apply { text = "Trending unavailable: ${e.message}" }) }
            }
        }
        dialog.show()
    }

    private fun openProfile() {
        val uid = supabaseUserId
        if (uid == null) { Toast.makeText(this, "Account is connecting", Toast.LENGTH_SHORT).show(); return }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 12, 18, 12) }
        val scroll = ScrollView(this).apply { addView(list) }
        val grid = GridLayout(this).apply { columnCount = 3; useDefaultMargins = true }
        list.addView(TextView(this).apply { text = "My UNIVO Profile\nUser: ${uid.take(8)}\nMy published videos"; textSize = 18f })
        list.addView(grid)
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Profile & Video Grid").setView(scroll).setNegativeButton("Close", null).create()
        executor.execute {
            try {
                val profile = JSONObject().put("id", uid).put("username", "univo_${uid.take(8)}").put("display_name", "UNIVO User")
                apiRequest("profiles?on_conflict=id", "POST", profile.toString(), "resolution=merge-duplicates,return=minimal")
                val videos = JSONArray(apiRequest("videos?select=id,title,video_url&user_id=eq.$uid&order=created_at.desc"))
                runOnUiThread {
                    if (videos.length() == 0) list.addView(TextView(this).apply { text = "No videos uploaded yet." })
                    for (i in 0 until videos.length()) {
                        val item = videos.getJSONObject(i)
                        grid.addView(Button(this).apply {
                            text = "▶\n${i + 1}"
                            setOnClickListener {
                                val url = item.optString("video_url")
                                val idx = feedVideoUrls.indexOf(url)
                                dialog.dismiss()
                                if (idx >= 0) playFeedVideo(idx) else Toast.makeText(this@MainActivity, "Refresh HOME to load this video", Toast.LENGTH_SHORT).show()
                            }
                        })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { list.addView(TextView(this).apply { text = "Profile load failed: ${e.message}" }) }
            }
        }
        dialog.show()
    }

    private fun openInbox() {
        android.app.AlertDialog.Builder(this).setTitle("UNIVO Inbox")
            .setMessage("Message requests and direct messaging will be connected in a later update. Your current feed, follows and profile are available now.")
            .setPositiveButton("OK", null).show()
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
        val options = listOf(
            "WhatsApp",
            "Instagram",
            "Facebook",
            "Messenger",
            "Telegram",
            "SMS / Messages",
            "Copy Link",
            "Share to Friends",
            "Repost",
            "Save Video",
            "QR Code"
        )

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
        }

        val scroll = ScrollView(this)

        options.forEach { option ->
            val button = Button(this).apply {
                text = option
                textSize = 16f

                setOnClickListener {
                    when (option) {
                        "WhatsApp" -> shareToApp("com.whatsapp")
                        "Instagram" -> shareToApp("com.instagram.android")
                        "Facebook" -> shareToApp("com.facebook.katana")
                        "Messenger" -> shareToApp("com.facebook.orca")
                        "Telegram" -> shareToApp("org.telegram.messenger")

                        "SMS / Messages" -> shareBySms()

                        "Copy Link" -> {
                            val link = publishedVideoUrl
                            if (link != null) {
                                copyLink(link)
                            } else {
                                showNotPublished()
                            }
                        }

                        "Share to Friends" -> shareWithFriends()

                        "Repost" -> {
                            Toast.makeText(
                                this@MainActivity,
                                "Repost will be available later.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }

                        "Save Video" -> saveVideo()

                        "QR Code" -> {
                            android.app.AlertDialog.Builder(this@MainActivity)
                                .setTitle("UNIVO QR Code")
                                .setMessage(
                                    "QR Code feature will be added next."
                                )
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                }
            }

            layout.addView(button)
        }

        scroll.addView(layout)

        android.app.AlertDialog.Builder(this)
            .setTitle("Share on UNIVO")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .show()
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

        if (requestCode == 101 &&
            resultCode == Activity.RESULT_OK
        ) {
            val destination = data?.data ?: return
            copyVideoTo(destination)
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }
}
