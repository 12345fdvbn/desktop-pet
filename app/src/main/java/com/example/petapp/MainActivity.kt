package com.example.petapp

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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

    // 预览态：0=关闭 1=切割态(网格) 2=播放态(动画)
    private var previewMode = 0
    private var previewFrames: List<Bitmap> = emptyList()

    private val states = mutableListOf<PetState>()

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
        binding.btnPreview.setOnClickListener { doPreview() }
        binding.btnPlay.setOnClickListener { togglePlay() }
        binding.btnSaveState.setOnClickListener { saveCurrentAsState() }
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

        updateMinSizeLabel(binding.seekMinSize.progress)
        binding.seekMinSize.setOnSeekBarChangeListener(object :
            android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(
                sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean
            ) {
                updateMinSizeLabel(progress)
            }

            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })

        binding.btnAdvToggle.setOnClickListener {
            val show = binding.advPanel.visibility != View.VISIBLE
            binding.advPanel.visibility = if (show) View.VISIBLE else View.GONE
            binding.btnAdvToggle.text = getString(
                if (show) R.string.adv_toggle_open else R.string.adv_toggle_closed
            )
        }

        states.addAll(PetStateStore.load(this))
        renderStates()
    }

    private fun updateMinSizeLabel(progress: Int) {
        binding.textMinSize.text =
            getString(R.string.label_min_size) + "：" + progress.coerceAtLeast(1) + "px"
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
            savedImagePath = saveSheetToInternal(bmp, "pet_sheet.png")
            // 选图后行列归零（自动检测），并直接进入切割预览
            binding.editRows.setText("0")
            binding.editCols.setText("0")
            doPreview()
        } catch (e: Exception) {
            toast(getString(R.string.err_decode) + ": " + e.message)
        }
    }

    private fun saveSheetToInternal(bmp: Bitmap, fileName: String): String {
        val file = File(filesDir, fileName)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file.absolutePath
    }

    // 行列默认 0=自动检测
    private fun readParams(): Triple<Int, Int, Int> {
        val rows = binding.editRows.text.toString().toIntOrNull() ?: 0
        val cols = binding.editCols.text.toString().toIntOrNull() ?: 0
        val fps = binding.editFps.text.toString().toIntOrNull() ?: 10
        return Triple(rows, cols, fps)
    }

    private fun tolerance(): Int = binding.seekTolerance.progress

    private fun minSize(): Int = binding.seekMinSize.progress.coerceAtLeast(1)

    private fun petSizeDp(): Int = binding.seekSize.progress.coerceIn(60, 360)

    /** 切割预览：按最小实体尺寸自动计算行列，切帧后平铺网格显示。 */
    private fun doPreview() {
        val src = sheet
        if (src == null) {
            toast(getString(R.string.err_no_image))
            return
        }
        val (rows, cols, fps) = readParams()
        val result = try {
            SpriteSlicer.autoSlice(src, rows, cols, tolerance(), minSize())
        } catch (e: Exception) {
            toast(getString(R.string.err_slice) + ": " + e.message)
            return
        }
        if (result.frames.isEmpty()) {
            toast(getString(R.string.err_no_frames))
            return
        }
        previewFrames = result.frames
        // 回填自动计算出的行列
        binding.editRows.setText(result.rows.toString())
        binding.editCols.setText(result.cols.toString())
        binding.petView.setFrames(previewFrames)
        binding.petView.setFps(fps)
        binding.petView.showGrid()
        previewMode = 1
        binding.btnPlay.text = getString(R.string.btn_play)
        toast(result.message)
    }

    /** 播放/停止切换：播放态用绿色背景，方便检查白色是否被抠透明。 */
    private fun togglePlay() {
        if (previewFrames.isEmpty()) {
            toast(getString(R.string.err_no_frames))
            return
        }
        if (previewMode == 2) {
            // 停止 -> 回到切割态
            binding.petView.showGrid()
            previewMode = 1
            binding.btnPlay.text = getString(R.string.btn_play)
        } else {
            // 播放
            val (_, _, fps) = readParams()
            binding.petView.setFps(fps)
            binding.petView.showAnimation()
            previewMode = 2
            binding.btnPlay.text = getString(R.string.btn_stop_preview)
        }
    }

    /** 把当前图片与参数保存为一个新状态。 */
    private fun saveCurrentAsState() {
        val bmp = sheet
        if (bmp == null) {
            toast(getString(R.string.err_no_image))
            return
        }
        // 若还没预览过，先跑一次自动检测拿到行列
        var (rows, cols, fps) = readParams()
        if (rows <= 0 || cols <= 0) {
            val r = SpriteSlicer.autoSlice(bmp, rows, cols, tolerance(), minSize())
            if (r.frames.isEmpty()) {
                toast(getString(R.string.err_no_frames))
                return
            }
            rows = r.rows; cols = r.cols
        }
        var name = binding.editStateName.text.toString().trim()
        if (name.isEmpty()) name = "状态${states.size + 1}"

        // 每个状态的图片独立落盘，避免被下一次选图覆盖
        val fileName = "state_${System.currentTimeMillis()}.png"
        val path = saveSheetToInternal(bmp, fileName)

        states.add(
            PetState(name, path, rows, cols, fps, true, tolerance())
        )
        PetStateStore.save(this, states)
        binding.editStateName.setText("")
        renderStates()
        toast(getString(R.string.msg_state_saved) + "：" + name)
    }

    /** 渲染状态列表，每行显示名称+参数，带删除按钮。 */
    private fun renderStates() {
        val container = binding.statesContainer
        container.removeAllViews()
        states.forEachIndexed { index, st ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 8, 0, 8)
            }
            val label = TextView(this).apply {
                text = "${index + 1}. ${st.name}  (${st.rows}×${st.cols}, ${st.fps}fps)"
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
            }
            val del = Button(this).apply {
                text = getString(R.string.btn_delete)
                setOnClickListener {
                    File(st.imagePath).delete()
                    states.removeAt(index)
                    PetStateStore.save(this@MainActivity, states)
                    renderStates()
                }
            }
            row.addView(label)
            row.addView(del)
            container.addView(row)
        }
    }

    private fun startPet() {
        if (states.isEmpty()) {
            toast(getString(R.string.err_no_states))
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
        val intent = Intent(this, PetOverlayService::class.java).apply {
            putExtra(PetOverlayService.EXTRA_STATES_JSON, statesToJsonString())
            putExtra(PetOverlayService.EXTRA_SIZE_DP, petSizeDp())
        }
        startForegroundService(intent)
        toast(getString(R.string.msg_states_started))
        moveTaskToBack(true)
    }

    private fun statesToJsonString(): String {
        val arr = org.json.JSONArray()
        states.forEach { arr.put(it.toJson()) }
        return arr.toString()
    }

    private fun stopPet() {
        stopService(Intent(this, PetOverlayService::class.java))
        toast(getString(R.string.msg_pet_stopped))
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}