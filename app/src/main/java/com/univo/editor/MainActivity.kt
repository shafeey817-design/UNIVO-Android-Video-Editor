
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
                        if (differenceY < 0) {
                            playNextVideo()
                        } else {
                            playPreviousVideo()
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
            setOnClickListener {
                liked = !liked
                text = if (liked) "♥ Liked" else "♡ Like"
            }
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

        val bottom = TextView(this).apply {
            text = "HOME       DISCOVER       UPLOAD       INBOX       PROFILE"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(4, 16, 4, 16)
            setOnClickListener {
                chooseVideo()
            }
        }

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
                        "?select=video_url,title,created_at" +
                        "&order=created_at.desc"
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

                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.getJSONObject(i)
                    val videoUrl = item.optString("video_url")

                    if (videoUrl.startsWith("https://")) {
                        urls.add(videoUrl)
                    }
                }

                runOnUiThread {
                    feedVideoUrls.clear()
                    feedVideoUrls.addAll(urls)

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
        exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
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
        }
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
                .document("sample_video")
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

                        val item = TextView(this).apply {
                            text = "• $message"
                            textSize = 16f
                            setTextColor(Color.BLACK)
                            setPadding(4, 8, 4, 8)
                        }

                        commentsList.addView(item)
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
                    .document("sample_video")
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
