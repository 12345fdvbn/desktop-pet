package com.example.petapp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.petapp.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var sheet: Bitmap? = null
    private var isPlaying = false

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            loadImage(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnPick.setOnClickListener {
            pickImage.launch("image/*")
        }

        binding.btnPlay.setOnClickListener {
            togglePlay()
        }
    }

    private fun loadImage(uri: Uri) {
        try {
            contentResolver.openInputStream(uri).use { input ->
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                sheet = BitmapFactory.decodeStream(input, null, opts)
            }
            if (sheet == null) {
                toast(getString(R.string.err_decode))
                return
            }
            toast(getString(R.string.msg_loaded))
        } catch (e: Exception) {
            toast(getString(R.string.err_decode) + ": " + e.message)
        }
    }

    private fun togglePlay() {
        val src = sheet
        if (src == null) {
            toast(getString(R.string.err_no_image))
            return
        }
        if (isPlaying) {
            binding.petView.stop()
            isPlaying = false
            binding.btnPlay.text = getString(R.string.btn_play)
            return
        }

        val rows = binding.editRows.text.toString().toIntOrNull() ?: 2
        val cols = binding.editCols.text.toString().toIntOrNull() ?: 6
        val fps = binding.editFps.text.toString().toIntOrNull() ?: 10

        if (rows <= 0 || cols <= 0) {
            toast(getString(R.string.err_bad_grid))
            return
        }

        try {
            val frames = SpriteSlicer.slice(src, rows, cols)
            if (frames.isEmpty()) {
                toast(getString(R.string.err_no_frames))
                return
            }
            binding.petView.setFrames(frames)
            binding.petView.setFps(fps)
            binding.petView.start()
            isPlaying = true
            binding.btnPlay.text = getString(R.string.btn_stop)
        } catch (e: Exception) {
            toast(getString(R.string.err_slice) + ": " + e.message)
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
