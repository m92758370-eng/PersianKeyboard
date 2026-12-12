package com.customkeyboard.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.UnderlineSpan
import android.text.style.ForegroundColorSpan
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors
import kotlin.random.Random

class WordShuffleActivity : AppCompatActivity() {

    // کلمه‌های فعلی = کلمه‌هایی که دستی/از فایل اضافه شدن + کلمه‌های همه‌ی لیست‌هایی که تیکشون روشنه.
    // با تیک زدن یه لیست کلماتش اضافه می‌شه و با برداشتنِ تیک، همون کلمه‌ها برداشته می‌شن.
    private val currentWords = mutableListOf<String>()
    private val manualWords = mutableListOf<String>()
    private val checkedLists = LinkedHashSet<String>()
    private var wordCountView: TextView? = null

    private fun rebuildCurrentWords() {
        currentWords.clear()
        currentWords.addAll(manualWords)
        for (name in PrefsHelper.getWordListNames(this)) {
            if (name in checkedLists) currentWords.addAll(PrefsHelper.getWordList(this, name))
        }
        wordCountView?.text = "تعداد کلمات فعلی: ${currentWords.size}"
    }

    // کارهای سنگین (خوندن/ساختن پارت) تو این ترد انجام می‌شن تا صفحه هیچ‌وقت قفل نکنه
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var isGenerating = false

    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: WordShuffleAdapter

    companion object {
        // این کاراکتر نامرئی دور کلمه‌های تکراری (خط قرمز) رو تو متن ذخیره‌شده مشخص می‌کنه
        // تا بعد از بستن و باز کردن دوباره‌ی صفحه هم علامت قرمزها از بین نره
        private const val MARK = "\u0004"
    }

    private val filePickerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = result.data?.data
            if (uri != null) {
                loadWordsFromUri(uri)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_word_shuffle)

        if (RemoteStatusHelper.blockIfDisabled(this)) return

        recyclerView = findViewById(R.id.recyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = WordShuffleAdapter(this)
        recyclerView.adapter = adapter
        // این باعث می‌شه چند تا ویو پارت از قبل آماده نگه داشته بشن تا اسکرول روون‌تر باشه
        recyclerView.setItemViewCacheSize(6)

        loadSavedParagraphsIntoAdapter()
    }

    private fun loadSavedParagraphsIntoAdapter() {
        worker.execute {
            val paragraphs = try {
                WordShuffleStore.loadParagraphs(this)
            } catch (t: Throwable) {
                emptyList()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                adapter.partsData.clear()
                // جدیدترین پارت (آخرین ایندکس) اول لیست قرار می‌گیره تا بالای صفحه دیده بشه
                for (i in paragraphs.indices.reversed()) {
                    adapter.partsData.add((i + 1) to paragraphs[i])
                }
                adapter.notifyDataSetChanged()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    // این تابع از داخل WordShuffleAdapter صدا زده می‌شه تا ردیف هدر (همه‌ی دکمه‌ها) پر بشه
    fun bindHeader(holder: WordShuffleAdapter.HeaderViewHolder) {
        wordCountView = holder.txtWordCount
        holder.txtWordCount.text = "تعداد کلمات فعلی: ${currentWords.size}"
        holder.txtParagraphCount.text = "پارت تولید شده: ${WordShuffleStore.cachedParagraphCount}"

        holder.btnAddWord.setOnClickListener {
            val word = holder.edtManualWord.text.toString().trim()
            if (word.isNotEmpty()) {
                manualWords.add(word)
                holder.edtManualWord.setText("")
                rebuildCurrentWords()
            }
        }

        holder.btnPickFile.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
            }
            filePickerLauncher.launch(intent)
        }

        holder.btnClearWords.setOnClickListener {
            manualWords.clear()
            checkedLists.clear() // تیکِ همه‌ی لیست‌ها هم برداشته می‌شه
            rebuildCurrentWords()
            refreshSavedListsUI(holder.savedListsContainer)
            Toast.makeText(this, "لیست فعلی پاک شد", Toast.LENGTH_SHORT).show()
        }

        holder.btnSaveWordList.setOnClickListener {
            val name = holder.edtWordListName.text.toString().trim()
            if (name.isEmpty()) {
                Toast.makeText(this, "اول یه اسم برای لیست بنویس", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (currentWords.isEmpty()) {
                Toast.makeText(this, "لیست فعلی خالیه", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            PrefsHelper.saveWordList(this, name, currentWords.toList())
            holder.edtWordListName.setText("")
            Toast.makeText(this, "ذخیره شد", Toast.LENGTH_SHORT).show()
            refreshSavedListsUI(holder.savedListsContainer)
        }

        holder.edtDuplicatePercent.setText(PrefsHelper.getLetterDuplicatePercent(this).toString())
        holder.edtRemovePercent.setText(PrefsHelper.getLetterRemovePercent(this).toString())
        holder.btnSaveTypoPercents.setOnClickListener {
            val dup = holder.edtDuplicatePercent.text.toString().toIntOrNull()?.coerceIn(0, 100)
            val rem = holder.edtRemovePercent.text.toString().toIntOrNull()?.coerceIn(0, 100)
            if (dup == null || rem == null) {
                Toast.makeText(this, "یه عددِ درستِ بینِ ۰ تا ۱۰۰ بنویس", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            PrefsHelper.setLetterDuplicatePercent(this, dup)
            PrefsHelper.setLetterRemovePercent(this, rem)
            holder.edtDuplicatePercent.setText(dup.toString())
            holder.edtRemovePercent.setText(rem.toString())
            Toast.makeText(this, "ذخیره شد", Toast.LENGTH_SHORT).show()
        }

        holder.edtWordsPerPart.setText(PrefsHelper.getWordsPerPart(this).toString())
        holder.btnSaveWordsPerPart.setOnClickListener {
            val count = holder.edtWordsPerPart.text.toString().toIntOrNull()
            if (count == null || count < 1 || count > 50000) {
                Toast.makeText(this, "یه عددِ درست بین ۱ تا ۵۰۰۰۰ بنویس", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            PrefsHelper.setWordsPerPart(this, count)
            Toast.makeText(this, "از پارت بعدی، هر پارت $count خط می‌شه", Toast.LENGTH_SHORT).show()
        }

        holder.edtFullTypoMinWords.setText(getFullTypoMinWords().toString())
        holder.btnSaveFullTypoMinWords.setOnClickListener {
            val n = holder.edtFullTypoMinWords.text.toString().toIntOrNull()
            if (n == null || n < 2 || n > 1000) {
                Toast.makeText(this, "یه عدد از ۲ به بالا بنویس", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            getSharedPreferences("word_shuffle_ui", Context.MODE_PRIVATE)
                .edit().putInt("full_typo_min_words", n).apply()
            Toast.makeText(this, "از $n کلمه به بالا صددرصد اعمال می‌شه", Toast.LENGTH_SHORT).show()
        }

        holder.chkFullTypoLong.setOnCheckedChangeListener(null)
        holder.chkFullTypoLong.isChecked = isFullTypoOnLongEnabled()
        holder.chkFullTypoLong.setOnCheckedChangeListener { _, checked ->
            getSharedPreferences("word_shuffle_ui", Context.MODE_PRIVATE)
                .edit().putBoolean("full_typo_long", checked).apply()
            Toast.makeText(
                this,
                if (checked) "روی عبارت‌های چندکلمه‌ای صددرصد اعمال می‌شه" else "اعمال صددرصدی خاموش شد",
                Toast.LENGTH_SHORT
            ).show()
        }

        holder.chkSmartParagraph.setOnCheckedChangeListener(null)
        holder.chkSmartParagraph.isChecked = isSmartParagraphEnabled()
        holder.chkSmartParagraph.setOnCheckedChangeListener { _, checked ->
            getSharedPreferences("word_shuffle_ui", Context.MODE_PRIVATE)
                .edit().putBoolean("smart_paragraph", checked).apply()
            Toast.makeText(
                this,
                if (checked) "چینش هوشمند روشن شد" else "چینش هوشمند خاموش شد",
                Toast.LENGTH_SHORT
            ).show()
        }

        holder.btnGenerate.setOnClickListener {
            generateNextParagraph(holder)
        }

        holder.btnResetProgress.setOnClickListener {
            WordShuffleStore.clearParagraphs(this)
            adapter.partsData.clear()
            adapter.notifyDataSetChanged()
            holder.txtParagraphCount.text = "پارت تولید شده: 0"
            Toast.makeText(this, "پیشرفت پاک شد", Toast.LENGTH_SHORT).show()
        }

        refreshSavedListsUI(holder.savedListsContainer)
    }

    // این تابع از داخل WordShuffleAdapter صدا زده می‌شه تا یه کارت پارت پر بشه
    fun bindPart(holder: WordShuffleAdapter.PartViewHolder, partNumber: Int, marked: String) {
        holder.txtPartLabel.text = "پارت $partNumber"
        holder.edtPartText.setText(buildSpannable(marked), TextView.BufferType.SPANNABLE)

        // وقتی از روی این پارت فوکوس برداشته می‌شه (یعنی کاربر احتمالاً چیزی اصلاح کرده)، ذخیره می‌کنیم
        holder.edtPartText.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val newPlain = holder.edtPartText.text.toString()
                WordShuffleStore.updateParagraph(this, partNumber - 1, newPlain)
                val idx = adapter.partsData.indexOfFirst { it.first == partNumber }
                if (idx != -1) {
                    adapter.partsData[idx] = partNumber to newPlain
                }
            }
        }

        holder.btnCopyPart.setOnClickListener {
            val plainText = holder.edtPartText.text.toString()
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("پارت $partNumber", plainText))
            Toast.makeText(this, "پارت $partNumber کپی شد", Toast.LENGTH_SHORT).show()
        }

        holder.btnDeletePart.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("حذف پارت $partNumber")
                .setMessage("این پارت پاک می‌شه و دیگه قابل بازگشت نیست. مطمئنی؟")
                .setPositiveButton("حذف کن") { _, _ ->
                    WordShuffleStore.deleteParagraphAt(this, partNumber - 1)
                    loadSavedParagraphsIntoAdapter()
                    Toast.makeText(this, "پارت حذف شد", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("انصراف", null)
                .show()
        }
    }

    // متن هر پارت رو با نشونه‌های MARK دور کلمات تکراری تبدیل به یه Spannable قرمز/زیرخط‌دار می‌کنه
    private fun buildSpannable(marked: String): SpannableStringBuilder {
        val builder = SpannableStringBuilder()
        val segments = marked.split(MARK)
        for ((i, segment) in segments.withIndex()) {
            val start = builder.length
            builder.append(segment)
            val end = builder.length
            val isViolation = i % 2 == 1
            if (isViolation) {
                builder.setSpan(ForegroundColorSpan(android.graphics.Color.RED), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(UnderlineSpan(), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return builder
    }

    private fun loadWordsFromUri(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                val text = reader.readText()
                val words = text.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
                manualWords.addAll(words)
                rebuildCurrentWords()
                Toast.makeText(this, "${words.size} کلمه بارگذاری شد", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "خطا در خواندن فایل", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAddWordToListDialog(name: String, container: LinearLayout) {
        val edt = EditText(this).apply {
            hint = "کلمه‌ی جدید..."
        }
        AlertDialog.Builder(this)
            .setTitle("افزودن کلمه به \"$name\"")
            .setView(edt)
            .setPositiveButton("اضافه کن") { _, _ ->
                val word = edt.text.toString().trim()
                if (word.isNotEmpty()) {
                    PrefsHelper.addWordToList(this, name, word)
                    if (name in checkedLists) rebuildCurrentWords()
                    refreshSavedListsUI(container)
                    Toast.makeText(this, "اضافه شد", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun showEditWordListDialog(name: String, container: LinearLayout) {
        val words = PrefsHelper.getWordList(this, name)
        val edt = EditText(this).apply {
            setText(words.joinToString("\n"))
            minLines = 8
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            hint = "هر کلمه تو یه خط..."
            maxLines = 14
            isVerticalScrollBarEnabled = true
        }

        // نوار جستجو: خط‌هایی که شامل متن جستجو هستن می‌پرن بالای لیست
        val density = resources.displayMetrics.density
        val edtSearch = EditText(this).apply {
            hint = "جستجوی حرف یا کلمه..."
            maxLines = 1
            setSingleLine(true)
            layoutParams = LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnSearch = Button(this).apply {
            text = "جستجو"
        }
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(edtSearch)
            addView(btnSearch)
        }
        val dialogContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * density).toInt(), (8 * density).toInt(), (16 * density).toInt(), 0)
            addView(searchRow)
            addView(edt)
        }

        val runSearch = {
            val query = edtSearch.text.toString().trim()
            if (query.isEmpty()) {
                Toast.makeText(this, "یه حرف یا کلمه بنویس", Toast.LENGTH_SHORT).show()
            } else {
                val lines = edt.text.toString().split("\n").filter { it.isNotBlank() }
                val matched = lines.filter { it.contains(query, ignoreCase = true) }
                if (matched.isEmpty()) {
                    Toast.makeText(this, "چیزی پیدا نشد", Toast.LENGTH_SHORT).show()
                } else {
                    val rest = lines.filterNot { it.contains(query, ignoreCase = true) }
                    edt.setText((matched + rest).joinToString("\n"))
                    edt.setSelection(0)
                    edt.scrollTo(0, 0)
                    Toast.makeText(this, "${matched.size} مورد پیدا شد و رفت بالای لیست", Toast.LENGTH_SHORT).show()
                }
            }
        }
        btnSearch.setOnClickListener { runSearch() }
        edtSearch.setOnEditorActionListener { _, _, _ -> runSearch(); true }

        AlertDialog.Builder(this)
            .setTitle("ویرایش لیست \"$name\"")
            .setView(dialogContent)
            .setPositiveButton("ذخیره") { _, _ ->
                val newWords = edt.text.toString()
                    .split("\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                PrefsHelper.saveWordList(this, name, newWords)
                if (name in checkedLists) rebuildCurrentWords()
                refreshSavedListsUI(container)
                Toast.makeText(this, "ذخیره شد", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun refreshSavedListsUI(container: LinearLayout) {
        container.removeAllViews()
        val names = PrefsHelper.getWordListNames(this)
        for (name in names) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                tag = name
            }
            val checkBox = CheckBox(this).apply {
                id = R.id.checkboxWordList
                isChecked = name in checkedLists
                // تیک زدن = اضافه شدنِ کلمه‌های این لیست؛ برداشتنِ تیک = برداشته شدنشون
                setOnCheckedChangeListener { _, checked ->
                    if (checked) checkedLists.add(name) else checkedLists.remove(name)
                    rebuildCurrentWords()
                }
            }
            val label = TextView(this).apply {
                text = "$name (${PrefsHelper.getWordList(this@WordShuffleActivity, name).size} کلمه)"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val addWordBtn = Button(this).apply {
                text = "+ کلمه"
                textSize = 12f
                setOnClickListener {
                    showAddWordToListDialog(name, container)
                }
            }
            val editBtn = Button(this).apply {
                text = "ویرایش"
                textSize = 12f
                setOnClickListener {
                    showEditWordListDialog(name, container)
                }
            }
            val deleteBtn = Button(this).apply {
                text = "حذف"
                textSize = 12f
                setOnClickListener {
                    PrefsHelper.deleteWordList(this@WordShuffleActivity, name)
                    if (checkedLists.remove(name)) rebuildCurrentWords()
                    refreshSavedListsUI(container)
                }
            }
            row.addView(checkBox)
            row.addView(label)
            row.addView(addWordBtn)
            row.addView(editBtn)
            row.addView(deleteBtn)
            container.addView(row)
        }

        val trashed = PrefsHelper.getTrashedLists(this)
        if (trashed.isNotEmpty()) {
            val trashHeader = TextView(this).apply {
                text = "🗑 سطل زباله (تا ۴۸ ساعت قابل بازگردانیه)"
                setPadding(0, 16, 0, 4)
                textSize = 13f
            }
            container.addView(trashHeader)

            for ((name, deletedAt, wordCount) in trashed) {
                val elapsedMs = System.currentTimeMillis() - deletedAt
                val hoursLeft = ((PrefsHelper.getTrashRetentionMs() - elapsedMs) / (60 * 60 * 1000)).coerceAtLeast(0)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                val label = TextView(this).apply {
                    text = "$name ($wordCount کلمه) - $hoursLeft ساعت مونده"
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                val restoreBtn = Button(this).apply {
                    text = "بازگردانی"
                    textSize = 12f
                    setOnClickListener {
                        PrefsHelper.restoreWordList(this@WordShuffleActivity, name)
                        refreshSavedListsUI(container)
                        Toast.makeText(this@WordShuffleActivity, "بازگردانده شد", Toast.LENGTH_SHORT).show()
                    }
                }
                row.addView(label)
                row.addView(restoreBtn)
                container.addView(row)
            }
        }
    }

    private fun generateNextParagraph(holder: WordShuffleAdapter.HeaderViewHolder) {
        if (currentWords.size < 2) {
            Toast.makeText(this, "حداقل ۲ کلمه لازمه", Toast.LENGTH_SHORT).show()
            return
        }
        if (isGenerating) {
            Toast.makeText(this, "صبر کن، پارت قبلی داره ساخته می‌شه...", Toast.LENGTH_SHORT).show()
            return
        }
        isGenerating = true
        holder.btnGenerate.isEnabled = false

        // همه‌ی ورودی‌ها رو همین‌جا (تو ترد اصلی) کپی می‌کنیم و ساختنِ پارت تو ترد پس‌زمینه انجام می‌شه
        val wordsSnapshot = currentWords.toList()
        val wordsPerPart = PrefsHelper.getWordsPerPart(this)
        val duplicatePercent = PrefsHelper.getLetterDuplicatePercent(this)
        val removePercent = PrefsHelper.getLetterRemovePercent(this)
        val lastWord = PrefsHelper.getLastWord(this)
        val smart = isSmartParagraphEnabled()
        val fullTypoLong = isFullTypoOnLongEnabled()
        val fullTypoMinWords = getFullTypoMinWords()

        worker.execute {
            var markedText: String? = null
            var partNumber = 0
            try {
                val (text, lastChosen) = buildPartText(wordsSnapshot, wordsPerPart, duplicatePercent, removePercent, lastWord, smart, fullTypoLong, fullTypoMinWords)
                PrefsHelper.setLastWord(this, lastChosen)
                partNumber = WordShuffleStore.addParagraph(this, text)
                markedText = text
            } catch (t: Throwable) {
                markedText = null
            }
            runOnUiThread {
                isGenerating = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                holder.btnGenerate.isEnabled = true
                val text = markedText
                if (text == null) {
                    Toast.makeText(this, "خطا تو ساختنِ پارت؛ دوباره امتحان کن", Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                // پارت جدید همیشه اول لیست (بالای صفحه) اضافه می‌شه، پارت‌های قبلی پایین می‌رن
                adapter.partsData.add(0, partNumber to text)
                adapter.notifyItemInserted(1) // آیتم 0 هدره، پس پارت جدید می‌شه آیتم 1
                recyclerView.scrollToPosition(0)
                holder.txtParagraphCount.text = "پارت تولید شده: ${WordShuffleStore.cachedParagraphCount}"
            }
        }
    }

    /**
     * متنِ نشونه‌دارِ یه پارت رو می‌سازه. (تو ترد پس‌زمینه اجرا می‌شه)
     * با لیست‌های چندهزارکلمه‌ای هم سریعه: کلمه‌ها به عدد تبدیل می‌شن و جفت‌های مصرف‌شده
     * فقط به‌صورت هشِ ۶۴بیتی نگه داشته می‌شن.
     * خروجی: متن + آخرین کلمه‌ی انتخاب‌شده
     */
    private fun buildPartText(
        words: List<String>,
        wordsPerPart: Int,
        duplicatePercent: Int,
        removePercent: Int,
        lastWord: String?,
        smart: Boolean,
        fullTypoLong: Boolean,
        fullTypoMinWords: Int
    ): Pair<String, String?> {
        val rnd = Random(System.nanoTime())
        val used = WordShuffleStore.usedPairs(this)

        // کلمه‌های یکتا + هشِ هرکدوم
        val distinct = words.distinct()
        val indexOf = HashMap<String, Int>(distinct.size * 2)
        for ((i, w) in distinct.withIndex()) indexOf[w] = i
        val hashes = LongArray(distinct.size) { WordShuffleStore.wordHash(distinct[it]) }
        val ids = IntArray(words.size) { indexOf[words[it]]!! }

        // برای این پارت، هر کلمه فقط یه‌بار تصمیم می‌گیره که «تمیز» بمونه، یه حرفش تکرار بشه،
        // یا یه حرفش حذف بشه — این دو قابلیت کاملاً مستقل از همن: یه کلمه حداکثر یکیشون رو می‌گیره
        val isLong = BooleanArray(distinct.size) { fullTypoLong && Regex("\\S+").findAll(distinct[it]).count() >= fullTypoMinWords }
        val display = Array(distinct.size) { i ->
            val word = distinct[i]
            val roll = rnd.nextInt(100)
            // عبارت‌های چندکلمه‌ای (وقتی گزینه‌ش روشنه): هم تکرار حرف هم حذف حرف، صددرصد
            if (isLong[i]) {
                word // نسخه‌ی تغییردار برای هر بار ظاهر شدن جدا ساخته می‌شه (پایین‌تر)
            } else when {
                roll < duplicatePercent -> duplicateRandomLetter(word, rnd)
                roll < duplicatePercent + removePercent -> removeRandomLetter(word, rnd)
                else -> word
            }
        }

        var havePrev = lastWord != null
        var prevHash = if (lastWord != null) WordShuffleStore.wordHash(lastWord) else 0L
        var lastChosen: String? = lastWord

        var newKeys = LongArray(minOf(wordsPerPart, 1 shl 16).coerceAtLeast(16))
        var newCount = 0
        fun recordNew(key: Long) {
            if (newCount == newKeys.size) newKeys = newKeys.copyOf(newKeys.size * 2)
            newKeys[newCount++] = key
        }

        val outIds = IntArray(wordsPerPart)
        val outViolation = BooleanArray(wordsPerPart)
        // تو حالت هوشمند، جفت‌ها بعد از چینش نهایی ثبت می‌شن؛ این مجموعه فقط برای انتخابِ تو همین پارته
        val thisRun = HashSet<Long>()
        var count = 0

        val pool = IntArray(ids.size)
        while (count < wordsPerPart) {
            // یه دور تازه: همه‌ی کلمه‌ها به ترتیب تصادفی
            val order = ids.indices.shuffled(rnd)
            for (i in order.indices) pool[i] = ids[order[i]]
            var poolSize = pool.size

            while (poolSize > 0 && count < wordsPerPart) {
                var chosen = -1
                if (!havePrev) {
                    chosen = 0
                } else {
                    for (i in 0 until poolSize) {
                        val key = WordShuffleStore.pairKey(prevHash, hashes[pool[i]])
                        if (!used.contains(key) && !thisRun.contains(key)) {
                            chosen = i
                            break
                        }
                    }
                }
                var violation = false
                if (chosen == -1) {
                    chosen = 0
                    violation = true
                }
                val wordId = pool[chosen]
                System.arraycopy(pool, chosen + 1, pool, chosen, poolSize - chosen - 1)
                poolSize--

                val h = hashes[wordId]
                if (havePrev) {
                    val key = WordShuffleStore.pairKey(prevHash, h)
                    if (smart) {
                        thisRun.add(key)
                    } else if (used.add(key)) {
                        recordNew(key)
                    }
                }
                outIds[count] = wordId
                outViolation[count] = violation && !smart
                prevHash = h
                havePrev = true
                lastChosen = distinct[wordId]
                count++
            }
        }

        // عبارت‌های چندکلمه‌ای هر بار که تو پارت میان، یه شکل تازه و متفاوت می‌گیرن
        fun shown(id: Int): String = if (isLong[id]) applyBothTypos(distinct[id], rnd) else display[id]

        val sb = StringBuilder(wordsPerPart * 8)
        if (!smart) {
            for (i in 0 until count) {
                if (i > 0) sb.append(' ')
                if (outViolation[i]) sb.append(MARK)
                sb.append(shown(outIds[i]))
                if (outViolation[i]) sb.append(MARK)
            }
        } else {
            // چینش هوشمند: فاعل اول، فعل آخر
            val tokens = ArrayList<PersianGrammar.Token>(count)
            for (i in 0 until count) tokens.add(PersianGrammar.Token(outIds[i], distinct[outIds[i]]))
            val slots = PersianGrammar.arrange(tokens, rnd)

            // جفت‌های تکراری روی چینشِ نهایی بررسی و ثبت می‌شن
            var prevH = if (lastWord != null) WordShuffleStore.wordHash(lastWord) else 0L
            var hasPrev = lastWord != null
            for (slot in slots) {
                val id = slot.token.id
                val h = hashes[id]
                var violation = false
                if (hasPrev) {
                    val key = WordShuffleStore.pairKey(prevH, h)
                    if (used.contains(key)) violation = true
                    if (used.add(key)) recordNew(key)
                }
                prevH = h
                hasPrev = true
                if (violation) sb.append(MARK)
                sb.append(shown(id))
                if (violation) sb.append(MARK)
                sb.append(slot.suffix)
            }
            if (slots.isNotEmpty()) lastChosen = distinct[slots.last().token.id]
        }

        WordShuffleStore.persistNewPairs(this, newKeys, newCount)
        return sb.toString() to lastChosen
    }

    // حداقل تعداد کلمه‌ی یه عبارت تا تغییرِ صددرصدی روش اعمال بشه (پیش‌فرض ۲، حداقل ۲)
    private fun getFullTypoMinWords(): Int =
        getSharedPreferences("word_shuffle_ui", Context.MODE_PRIVATE).getInt("full_typo_min_words", 2).coerceAtLeast(2)

    private fun isFullTypoOnLongEnabled(): Boolean =
        getSharedPreferences("word_shuffle_ui", Context.MODE_PRIVATE).getBoolean("full_typo_long", false)

    // روی یه عبارتِ چندکلمه‌ای: چند کلمه‌ی مختلفش (۲ تا ۴ تا) انتخاب می‌شن و روی هرکدوم یه حرفِ تصادفی
    // یا تکرار می‌شه یا حذف؛ حداقل یه تکرار و یه حذف هست. کلمه‌ها، حرف‌ها و نوع تغییر هر بار فرق می‌کنه.
    // فقط حرف‌ها دست می‌خورن، نه فاصله و نیم‌فاصله
    private fun applyBothTypos(phrase: String, rnd: Random): String {
        val matches = Regex("\\S+").findAll(phrase).toList()
        if (matches.size < 2) return phrase

        val maxK = minOf(matches.size, 4)
        val k = if (maxK == 2) 2 else 2 + rnd.nextInt(maxK - 1)
        val chosen = matches.indices.shuffled(rnd).take(k)

        // نوع تغییر: ۰ = تکرار، ۱ = حذف؛ اولی تکرار و دومی حذف تضمین می‌شه، بقیه تصادفی
        val types = List(k) { if (it == 0) 0 else if (it == 1) 1 else rnd.nextInt(2) }.shuffled(rnd)

        val changed = HashMap<Int, String>()
        for ((n, wordIndex) in chosen.withIndex()) {
            val w = matches[wordIndex].value
            val letters = w.indices.filter { w[it].isLetter() }
            if (letters.isEmpty()) continue
            val at = letters[rnd.nextInt(letters.size)]
            val canRemove = letters.size >= 2
            changed[wordIndex] = if (types[n] == 1 && canRemove) {
                w.substring(0, at) + w.substring(at + 1)
            } else {
                w.substring(0, at + 1) + w[at] + w.substring(at + 1)
            }
        }

        val sb = StringBuilder()
        var cursor = 0
        for ((i, m) in matches.withIndex()) {
            sb.append(phrase, cursor, m.range.first)
            sb.append(changed[i] ?: m.value)
            cursor = m.range.last + 1
        }
        sb.append(phrase, cursor, phrase.length)
        return sb.toString()
    }

    private fun isSmartParagraphEnabled(): Boolean =
        getSharedPreferences("word_shuffle_ui", Context.MODE_PRIVATE).getBoolean("smart_paragraph", false)

    // یه حرفِ تصادفیِ کلمه رو دوبار می‌کنه (مثلاً سلام ← سلاام)، بدون به‌هم‌ریختنِ بقیه‌ی حروف یا ترتیبشون
    private fun duplicateRandomLetter(word: String, rnd: Random): String {
        if (word.length < 2) return word
        val index = rnd.nextInt(word.length)
        return word.substring(0, index + 1) + word[index] + word.substring(index + 1)
    }

    // یه حرفِ تصادفیِ کلمه رو حذف می‌کنه (مثلاً سلام ← سلم)
    private fun removeRandomLetter(word: String, rnd: Random): String {
        if (word.length < 2) return word
        val index = rnd.nextInt(word.length)
        return word.substring(0, index) + word.substring(index + 1)
    }
}
