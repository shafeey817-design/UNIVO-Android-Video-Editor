package com.univo.editor

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class MainActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(16, 20, 16, 16)
        }

        val header = TextView(this).apply {
            text = "UNIVO"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 20)
        }

        playerView = PlayerView(this).apply {
            useController = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        status = TextView(this).apply {
            text = "Welcome to UNIVO"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(8, 16, 8, 16)
        }

        val uploadButton = Button(this).apply {
            text = "Choose Video"
            setOnClickListener { chooseVideo() }
        }

        val bottom = TextView(this).apply {
            text = "HOME       DISCOVER       UPLOAD       INBOX       PROFILE"
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 12)
        }

        root.addView(header)
        root.addView(playerView)
        root.addView(status)
        root.addView(uploadButton)
        root.addView(bottom)

        setContentView(root)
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

            player?.release()
            player = ExoPlayer.Builder(this).build()

            playerView.player = player
            player?.setMediaItem(MediaItem.fromUri(uri))
            player?.prepare()
            player?.play()

            status.text = "Playing your video"
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
