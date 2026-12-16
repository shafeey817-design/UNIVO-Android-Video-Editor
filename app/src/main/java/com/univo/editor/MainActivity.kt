
package com.univo.editor

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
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

class MainActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private lateinit var videoView: PlayerView
    private lateinit var status: TextView

    private var liked = false
    private var currentVideoUri: Uri? = null

    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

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

        playSampleVideo()
    }

    private fun signInUser() {
        if (auth.currentUser != null) return

        auth.signInAnonymously()
            .addOnSuccessListener {
                status.text = "UNIVO is ready!"
            }
            .addOnFailureListener {
                Toast.makeText(
                    this,
                    "Sign-in failed. Check internet.",
                    Toast.LENGTH_LONG
                ).show()
            }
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
                            Toast.makeText(
                                this@MainActivity,
                                "Video link will be available after public publishing.",
                                Toast.LENGTH_LONG
                            ).show()
                        }

                        "Share to Friends" -> shareWithFriends()

                        "Repost" -> {
                            Toast.makeText(
                                this@MainActivity,
                                "Repost will be available after public video publishing.",
                                Toast.LENGTH_LONG
                            ).show()
                        }

                        "Save Video" -> saveVideo()

                        "QR Code" -> {
                            android.app.AlertDialog.Builder(this@MainActivity)
                                .setTitle("UNIVO QR Code")
                                .setMessage(
                                    "QR Code will be available when this video has a public link."
                                )
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                }
            }

            layout.addView(
                button,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        scroll.addView(layout)

        android.app.AlertDialog.Builder(this)
            .setTitle("Share on UNIVO")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .show()
    }

    private fun shareToApp(packageName: String) {

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_TEXT,
                "Check out this video on UNIVO!"
            )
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

        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:")
            putExtra(
                "sms_body",
                "Check out this video on UNIVO!"
            )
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

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_TEXT,
                "Check out this video on UNIVO!"
            )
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
            putExtra(
                Intent.EXTRA_TITLE,
                "UNIVO_video.mp4"
            )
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
                ?: Uri.parse("android.resource://$packageName/${R.raw.sample_video}")

            val input = contentResolver.openInputStream(source)
                ?: throw Exception("Cannot open video")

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

    // VIDEO PLAYER

    private fun playSampleVideo() {

        player?.release()

        currentVideoUri = Uri.parse(
            "android.resource://$packageName/${R.raw.sample_video}"
        )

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

            player?.setMediaItem(
                MediaItem.fromUri(uri)
            )

            player?.repeatMode = Player.REPEAT_MODE_ONE
            player?.prepare()
            player?.play()

            status.text = "Your selected video is playing"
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
}
