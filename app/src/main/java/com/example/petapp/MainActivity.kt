package com.example.petapp

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.petapp.databinding.ActivityMainBinding
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var sheet: Bitmap? = null
    private var savedImagePath: String? = null
    private var previewing = false

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) loadImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnPick.setOnClickListener { pickImage.launch("image/*") }
        binding.btnPlay.setOnClickListener { togglePreview() }
        binding.btnStart.setOnClickListener { startPet() }
        binding.btnStop.setOnClickListener { stopPet() }

        updateSizeLabel(binding.seekSize.progress)
        binding.seekSize.setOnSeekBarChangeListener(object :
            android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(
                sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean
            ) {
                updateSizeLabel(progress)
            }

            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
    }

    private fun updateSizeLabel(progress: Int) {
        val dp = progress.coerceIn(60, 360)
        binding.textSize.text = getString(R.string.label_size) + "：" + dp + "dp"
    }

    private fun loadImage(uri: Uri) {
        try {
            contentResolver.openInputStream(uri).use { input ->
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                sheet = BitmapFactory.decodeStream(input, null, opts)
            }
            val bmp = sheet
            if (bmp == null) {
                toast(getString(R.string.err_decode))
                return
            }
            savedImagePath = saveSheetToInternal(bmp)
            toast(getString(R.string.msg_loaded))
        } catch (e: Exception) {
            toast(getString(R.string.err_decode) + ": " + e.message)
        }
    }

    private fun saveSheetToInternal(bmp: Bitmap): String {
        val file = File(filesDir, "pet_sheet.png")
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file.absolutePath
    }

    private fun readParams(): Triple<Int, Int, Int> {
        val rows = binding.editRows.text.toString().toIntOrNull() ?: 2
        val cols = binding.editCols.text.toString().toIntOrNull() ?: 6
        val fps = binding.editFps.text.toString().toIntOrNull() ?: 10
        return Triple(rows, cols, fps)
    }

    private fun removeBg(): Boolean = binding.checkRemoveBg.isChecked

    private fun tolerance(): Int = binding.seekTolerance.progress

    private fun petSizeDp(): Int = binding.seekSize.progress.coerceIn(60, 360)

    private fun togglePreview() {
        val src = sheet
        if (src == null) {
            toast(getString(R.string.err_no_image))
            return
        }
        if (previewing) {
            binding.petView.stop()
            previewing = false
            binding.btnPlay.text = getString(R.string.btn_play)
            return
        }
        val (rows, cols, fps) = readParams()
        if (rows <= 0 || cols <= 0) {
            toast(getString(R.string.err_bad_grid))
            return
        }
        try {
            val frames = if (removeBg())
                SpriteSlicer.gridSlice(src, rows, cols, tolerance())
            else
                SpriteSlicer.slice(src, rows, cols, false, tolerance())
            if (frames.isEmpty()) {
                toast(getString(R.string.err_no_frames))
                return
            }
            binding.petView.setFrames(frames)
            binding.petView.setFps(fps)
            binding.petView.start()
            previewing = true
            binding.btnPlay.text = getString(R.string.btn_stop)
        } catch (e: Exception) {
            toast(getString(R.string.err_slice) + ": " + e.message)
        }
    }

    private fun startPet() {
        val path = savedImagePath
        if (path == null) {
            toast(getString(R.string.err_no_image))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast(getString(R.string.msg_need_overlay))
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }
        val (rows, cols, fps) = readParams()
        val intent = Intent(this, PetOverlayService::class.java).apply {
            putExtra(PetOverlayService.EXTRA_IMAGE_PATH, path)
            putExtra(PetOverlayService.EXTRA_ROWS, rows)
            putExtra(PetOverlayService.EXTRA_COLS, cols)
            putExtra(PetOverlayService.EXTRA_FPS, fps)
            putExtra(PetOverlayService.EXTRA_SIZE_DP, petSizeDp())
            putExtra(PetOverlayService.EXTRA_REMOVE_BG, removeBg())
            putExtra(PetOverlayService.EXTRA_TOLERANCE, tolerance())
        }
        startForegroundService(intent)
        toast(getString(R.string.msg_pet_started))
        moveTaskToBack(true)
    }

    private fun stopPet() {
        stopService(Intent(this, PetOverlayService::class.java))
        toast(getString(R.string.msg_pet_stopped))
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}