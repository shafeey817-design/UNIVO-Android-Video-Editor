
package com.univo.editor

import android.app.Activity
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

class MainActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private lateinit var videoView: PlayerView
    private lateinit var status: TextView
    private var liked = false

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
                Toast.makeText(
                    this@MainActivity,
                    "Comments coming soon",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val shareButton = Button(this).apply {
            text = "Share"
            setOnClickListener {
                Toast.makeText(
                    this@MainActivity,
                    "Sharing coming soon",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        actions.addView(likeButton)
        actions.addView(commentButton)
        actions.addView(shareButton)

        overlay.addView(status)
        overlay.addView(actions)

        val uploadButton = Button(this).apply {
            text = "+ Upload Video"
            setOnClickListener { chooseVideo() }
        }

        val bottom = TextView(this).apply {
            text = "HOME       DISCOVER       UPLOAD       INBOX       PROFILE"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(4, 16, 4, 16)
            setOnClickListener { chooseVideo() }
        }

        root.addView(header)
        root.addView(videoView)
        root.addView(overlay)
        root.addView(uploadButton)
        root.addView(bottom)

        setContentView(root)

        try {
            FirebaseApp.initializeApp(this)
            status.text = "UNIVO is ready!"
        } catch (e: Exception) {
            status.text = "Firebase setup issue"
        }

        playSampleVideo()
    }

    private fun playSampleVideo() {
        player?.release()

        player = ExoPlayer.Builder(this).build().also { exoPlayer ->
            videoView.player = exoPlayer

            val videoUri = Uri.parse(
                "android.resource://$packageName/${R.raw.sample_video}"
            )

            exoPlayer.setMediaItem(MediaItem.fromUri(videoUri))
            exoPlayer.repeatMode = Player.REPEAT_MODE_ONE
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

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

        if (requestCode == 100 && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return

            player?.setMediaItem(MediaItem.fromUri(uri))
            player?.repeatMode = Player.REPEAT_MODE_ONE
            player?.prepare()
            player?.play()

            status.text = "Your selected video is playing"
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
