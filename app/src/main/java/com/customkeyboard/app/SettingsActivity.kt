package com.customkeyboard.app

import android.app.AlertDialog
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {

    private lateinit var speedLabel: TextView
    private lateinit var speedSeekBar: SeekBar
    private lateinit var autoTypeEditText: EditText
    private lateinit var txtBackgroundStatus: TextView
    private lateinit var txtThemeStatus: TextView

    private val backgroundPickerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: Exception) {
                }
                PrefsHelper.setBackgroundImageUri(this, uri.toString())
                updateBackgroundStatus()
                Toast.makeText(this, "پس‌زمینه ذخیره شد", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        if (RemoteStatusHelper.blockIfDisabled(this)) return

        findViewById<Button>(R.id.btnEnableKeyboard).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }

        findViewById<Button>(R.id.btnSwitchKeyboard).setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        findViewById<Button>(R.id.btnShowDeviceId).setOnClickListener {
            showDeviceIdDialog()
        }

        setupFeedbackSection()
        setupMetricsSection()

        findViewById<Button>(R.id.btnWordShuffle).setOnClickListener {
            startActivity(Intent(this, WordShuffleActivity::class.java))
        }

        findViewById<Button>(R.id.btnTextReplace).setOnClickListener {
            startActivity(Intent(this, TextReplaceActivity::class.java))
        }

        findViewById<Button>(R.id.btnAiWriter).setOnClickListener {
            startActivity(Intent(this, AiWriterActivity::class.java))
        }

        findViewById<Button>(R.id.btnKeyLayout).setOnClickListener {
            startActivity(Intent(this, KeyLayoutActivity::class.java))
        }

        findViewById<Button>(R.id.btnOverlapFinder).setOnClickListener {
            startActivity(Intent(this, OverlapFinderActivity::class.java))
        }

        findViewById<Button>(R.id.btnKeyboardEditor).setOnClickListener {
            startActivity(Intent(this, KeyboardEditorActivity::class.java))
        }

        buildLetterRows()

        txtBackgroundStatus = findViewById(R.id.txtBackgroundStatus)
        updateBackgroundStatus()

        findViewById<Button>(R.id.btnPickBackground).setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            backgroundPickerLauncher.launch(intent)
        }

        findViewById<Button>(R.id.btnResetBackground).setOnClickListener {
            PrefsHelper.setBackgroundImageUri(this, null)
            updateBackgroundStatus()
            Toast.makeText(this, "پس‌زمینه پیش‌فرض برگشت", Toast.LENGTH_SHORT).show()
        }

        txtThemeStatus = findViewById(R.id.txtThemeStatus)
        updateThemeStatus()
        findViewById<Button>(R.id.btnToggleTheme).setOnClickListener {
            val newDark = !PrefsHelper.isDarkMode(this)
            PrefsHelper.setDarkMode(this, newDark)
            updateThemeStatus()
            Toast.makeText(this, "دفعه‌ی بعد که کیبورد رو باز کنی اعمال می‌شه", Toast.LENGTH_SHORT).show()
        }

        buildFlashColorPalette()
        updateFlashColorPreview()
        findViewById<Button>(R.id.btnApplyFlashColorHex).setOnClickListener {
            val hex = findViewById<EditText>(R.id.flashColorHexEditText).text.toString().trim().removePrefix("#")
            try {
                val color = Color.parseColor("#$hex")
                PrefsHelper.setFlashColor(this, color)
                updateFlashColorPreview()
                Toast.makeText(this, "رنگ فلش کلید ذخیره شد", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "کدِ رنگ نامعتبره (مثلاً FF5733)", Toast.LENGTH_SHORT).show()
            }
        }

        autoTypeEditText = findViewById(R.id.autoTypeEditText)
        autoTypeEditText.setText(PrefsHelper.getAutoTypeText(this))
        applyAutoTypeProgressHighlight()

        speedLabel = findViewById(R.id.speedLabel)
        speedSeekBar = findViewById(R.id.speedSeekBar)
        val currentDelay = PrefsHelper.getAutoTypeDelayMs(this)
        speedSeekBar.progress = (currentDelay - PrefsHelper.MIN_DELAY_MS).toInt()
        updateSpeedLabel(currentDelay)
        speedSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateSpeedLabel(PrefsHelper.MIN_DELAY_MS + progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        findViewById<Button>(R.id.btnSaveAutoType).setOnClickListener {
            PrefsHelper.setAutoTypeText(this, autoTypeEditText.text.toString())
            PrefsHelper.setAutoTypeProgress(this, 0)
            applyAutoTypeProgressHighlight()
            val delay = PrefsHelper.MIN_DELAY_MS + speedSeekBar.progress
            PrefsHelper.setAutoTypeDelayMs(this, delay)
            Toast.makeText(this, "ذخیره شد", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- اندازه‌ی دقیق کیبورد ----------
    private fun setupMetricsSection() {
        val ids = listOf(R.id.edtMetricHeight, R.id.edtMetricToolbar, R.id.edtMetricGap, R.id.edtMetricText, R.id.edtMetricHint)
        val fields = ids.map { findViewById<EditText>(it) }
        fun fmt(v: Float?) = if (v == null) "" else if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
        fun load() {
            val cur = listOf(
                PrefsHelper.getMetricKeyboardHeightDp(this), PrefsHelper.getMetricToolbarHeightDp(this),
                PrefsHelper.getMetricKeyGapDp(this), PrefsHelper.getMetricTextSp(this), PrefsHelper.getMetricHintSp(this)
            )
            fields.forEachIndexed { i, e -> e.setText(fmt(cur[i])) }
        }
        load()
        findViewById<Button>(R.id.btnSaveMetrics).setOnClickListener {
            val v = fields.map { it.text.toString().trim().replace(',', '.').toFloatOrNull()?.takeIf { n -> n >= 0f } }
            PrefsHelper.setMetrics(this, v[0]?.coerceIn(120f, 600f), v[1]?.coerceIn(0f, 100f), v[2]?.coerceIn(0f, 30f), v[3]?.coerceIn(8f, 60f), v[4]?.coerceIn(4f, 30f))
            load()
            Toast.makeText(this, "ذخیره شد؛ دفعه‌ی بعد که کیبورد رو باز کنی اعمال می‌شه", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnResetMetrics).setOnClickListener {
            PrefsHelper.setMetrics(this, null, null, null, null, null)
            load()
            Toast.makeText(this, "اندازه‌ها به پیش‌فرض برگشت", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- گردیِ کلیدها، لرزش و صدا ----------
    private fun setupFeedbackSection() {
        val seekCorner = findViewById<SeekBar>(R.id.seekKeyCorner)
        val txtCorner = findViewById<TextView>(R.id.txtCornerValue)
        val preview = findViewById<TextView>(R.id.txtCornerPreview)
        val seekVibMs = findViewById<SeekBar>(R.id.seekVibMs)
        val txtVibMs = findViewById<TextView>(R.id.txtVibMsValue)
        val seekVibStrength = findViewById<SeekBar>(R.id.seekVibStrength)
        val txtVibStrength = findViewById<TextView>(R.id.txtVibStrengthValue)
        val seekVolume = findViewById<SeekBar>(R.id.seekSoundVolume)
        val txtVolume = findViewById<TextView>(R.id.txtSoundVolumeValue)
        val radio = findViewById<RadioGroup>(R.id.radioSoundStyle)
        val density = resources.displayMetrics.density

        val chkGboard = findViewById<CheckBox>(R.id.chkGboardStyle)
        chkGboard.isChecked = PrefsHelper.isGboardStyle(this)
        chkGboard.setOnCheckedChangeListener { _, on ->
            PrefsHelper.setGboardStyle(this, on)
            Toast.makeText(this, "دفعه‌ی بعد که کیبورد رو باز کنی اعمال می‌شه", Toast.LENGTH_SHORT).show()
        }

        fun updateCornerPreview(dp: Int) {
            txtCorner.text = "گردیِ گوشه‌ی کلیدها: $dp"
            preview.background = GradientDrawable().apply {
                setColor(Color.parseColor("#3A3A5A"))
                cornerRadius = (dp * density).coerceAtMost(22f * density)
            }
        }

        fun testFeedback() {
            KeyFeedback.refresh(this)
            KeyFeedback.onKeyDown()
        }

        // گردی
        seekCorner.progress = PrefsHelper.getKeyCornerDp(this)
        updateCornerPreview(seekCorner.progress)
        seekCorner.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                updateCornerPreview(progress)
                if (fromUser) PrefsHelper.setKeyCornerDp(this@SettingsActivity, progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        // مدتِ لرزش
        fun vibMsText(ms: Int) = if (ms == 0) "مدتِ لرزش: خاموش" else "مدتِ لرزش: $ms میلی‌ثانیه"
        seekVibMs.progress = PrefsHelper.getVibrationMs(this)
        txtVibMs.text = vibMsText(seekVibMs.progress)
        seekVibMs.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                txtVibMs.text = vibMsText(progress)
                if (fromUser) PrefsHelper.setVibrationMs(this@SettingsActivity, progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) { testFeedback() }
        })

        // شدتِ لرزش (۱ تا ۱۰۰؛ نوار از ۰ تا ۹۹ می‌ره)
        seekVibStrength.progress = PrefsHelper.getVibrationStrength(this) - 1
        txtVibStrength.text = "شدتِ لرزش: ${seekVibStrength.progress + 1}٪"
        seekVibStrength.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                txtVibStrength.text = "شدتِ لرزش: ${progress + 1}٪"
                if (fromUser) PrefsHelper.setVibrationStrength(this@SettingsActivity, progress + 1)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) { testFeedback() }
        })

        // بلندیِ صدا
        fun volumeText(v: Int) = if (v == 0) "صدای ضربه: خاموش" else "صدای ضربه: $v٪"
        seekVolume.progress = PrefsHelper.getSoundVolume(this)
        txtVolume.text = volumeText(seekVolume.progress)
        seekVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                txtVolume.text = volumeText(progress)
                if (fromUser) PrefsHelper.setSoundVolume(this@SettingsActivity, progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) { testFeedback() }
        })

        // نوعِ صدا
        when (PrefsHelper.getSoundStyle(this)) {
            1 -> findViewById<RadioButton>(R.id.radioSoundSharp).isChecked = true
            2 -> findViewById<RadioButton>(R.id.radioSoundThump).isChecked = true
            else -> findViewById<RadioButton>(R.id.radioSoundSoft).isChecked = true
        }
        radio.setOnCheckedChangeListener { _, checkedId ->
            val style = when (checkedId) {
                R.id.radioSoundSharp -> 1
                R.id.radioSoundThump -> 2
                else -> 0
            }
            PrefsHelper.setSoundStyle(this, style)
            testFeedback()
        }

        findViewById<Button>(R.id.btnTestFeedback).setOnClickListener { testFeedback() }
    }

    private fun buildFlashColorPalette() {
        val grid = findViewById<GridLayout>(R.id.flashColorGrid)
        val palette = listOf(
            "#E23B3B", "#FF6B6B", "#FF922B", "#F59F00", "#FCC419", "#94D82D",
            "#40C057", "#20C997", "#15AABF", "#228BE6", "#4C6EF5", "#7950F2",
            "#BE4BDB", "#E64980", "#F06595", "#868E96", "#495057", "#212529",
            "#FFFFFF", "#FFC9C9", "#B2F2BB", "#A5D8FF", "#D0BFFF", "#000000"
        ).map { Color.parseColor(it) }

        val density = resources.displayMetrics.density
        val sizePx = (36 * density).toInt()
        val marginPx = (6 * density).toInt()

        for (color in palette) {
            val swatch = View(this)
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke((1.5f * density).toInt(), Color.parseColor("#888888"))
            }
            val lp = GridLayout.LayoutParams().apply {
                width = sizePx
                height = sizePx
                setMargins(marginPx, marginPx, marginPx, marginPx)
            }
            swatch.layoutParams = lp
            swatch.setOnClickListener {
                PrefsHelper.setFlashColor(this, color)
                updateFlashColorPreview()
                Toast.makeText(this, "رنگ فلش کلید ذخیره شد", Toast.LENGTH_SHORT).show()
            }
            grid.addView(swatch)
        }
    }

    private fun updateFlashColorPreview() {
        val color = PrefsHelper.getFlashColor(this)
        findViewById<View>(R.id.viewFlashColorPreview).background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        findViewById<TextView>(R.id.txtFlashColorStatus).text = "رنگ فعلی: #%06X".format(0xFFFFFF and color)
    }

    override fun onResume() {
        super.onResume()
        // شاید کاربر از کیبورد برگشته و تایپِ خودکار پیشرفت کرده — نشونه‌گذاری رو تازه کن
        if (::autoTypeEditText.isInitialized) {
            applyAutoTypeProgressHighlight()
        }
    }

    // بخشی از متن که تا الان توسط تایپِ خودکار استفاده شده رو قرمز و زیرخط‌دار نشون می‌ده
    private fun applyAutoTypeProgressHighlight() {
        val editable = autoTypeEditText.text ?: return
        editable.getSpans(0, editable.length, UnderlineSpan::class.java).forEach { editable.removeSpan(it) }
        editable.getSpans(0, editable.length, ForegroundColorSpan::class.java).forEach { editable.removeSpan(it) }

        val progress = PrefsHelper.getAutoTypeProgress(this).coerceIn(0, editable.length)
        if (progress > 0) {
            val red = Color.parseColor("#E23B3B")
            editable.setSpan(ForegroundColorSpan(red), 0, progress, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            editable.setSpan(UnderlineSpan(), 0, progress, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun updateBackgroundStatus() {
        val uri = PrefsHelper.getBackgroundImageUri(this)
        txtBackgroundStatus.text = if (uri != null) {
            "یه عکس دلخواه انتخاب شده ✓"
        } else {
            "الان پیش‌فرضه (بدون عکس دلخواه)"
        }
    }

    private fun updateThemeStatus() {
        val dark = PrefsHelper.isDarkMode(this)
        txtThemeStatus.text = if (dark) "حالت فعلی: شب" else "حالت فعلی: روز"
        findViewById<Button>(R.id.btnToggleTheme).text = if (dark) "تغییر به حالت روز" else "تغییر به حالت شب"
    }

    private fun showDeviceIdDialog() {
        val deviceId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
        AlertDialog.Builder(this)
            .setTitle("شناسه این گوشی")
            .setMessage(deviceId)
            .setPositiveButton("کپی کن") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("device id", deviceId))
                Toast.makeText(this, "کپی شد", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun updateSpeedLabel(delayMs: Long) {
        val charsPerSec = 1000.0 / delayMs
        speedLabel.text = "سرعت تایپ: هر حرف %dms (%.1f حرف در ثانیه)".format(delayMs, charsPerSec)
    }

    private fun buildLetterRows() {
        val container = findViewById<LinearLayout>(R.id.lettersContainer)
        val inflater = LayoutInflater.from(this)
        for (letter in KeyboardLayouts.allLetters()) {
            val row = inflater.inflate(R.layout.item_letter_mapping, container, false)
            val label = row.findViewById<TextView>(R.id.letterLabel)
            val editText = row.findViewById<EditText>(R.id.replacementEditText)
            val btnShowSaved = row.findViewById<Button>(R.id.btnShowSavedTexts)
            label.text = letter
            editText.setText(PrefsHelper.getReplacement(this, letter))
            editText.setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) {
                    val text = editText.text.toString()
                    PrefsHelper.setReplacement(this, letter, text)
                    if (text.isNotBlank()) {
                        PrefsHelper.addSavedText(this, text)
                    }
                }
            }
            btnShowSaved.setOnClickListener {
                showSavedTextsDialog(editText, letter)
            }
            container.addView(row)
        }
    }

    private fun showSavedTextsDialog(editText: EditText, letter: String) {
        val savedTexts = PrefsHelper.getSavedTexts(this)
        if (savedTexts.isEmpty()) {
            Toast.makeText(this, "هنوز متنی ذخیره نشده", Toast.LENGTH_SHORT).show()
            return
        }
        val items = savedTexts.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("انتخاب متن ذخیره‌شده")
            .setItems(items) { _, which ->
                val chosen = items[which]
                editText.setText(chosen)
                PrefsHelper.setReplacement(this, letter, chosen)
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    override fun onPause() {
        super.onPause()
        val container = findViewById<LinearLayout>(R.id.lettersContainer)
        for (i in 0 until container.childCount) {
            val row = container.getChildAt(i)
            val label = row.findViewById<TextView>(R.id.letterLabel)?.text?.toString() ?: continue
            val editText = row.findViewById<EditText>(R.id.replacementEditText) ?: continue
            val text = editText.text.toString()
            PrefsHelper.setReplacement(this, label, text)
            if (text.isNotBlank()) {
                PrefsHelper.addSavedText(this, text)
            }
        }
        if (::autoTypeEditText.isInitialized) {
            PrefsHelper.setAutoTypeText(this, autoTypeEditText.text.toString())
        }
    }
}
