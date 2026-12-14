package com.customkeyboard.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * صفحه‌ی چت‌مانند یه پروژه‌ی الصاق‌گیر: پارت‌ها یکی‌یکی مثل پیام اضافه می‌شن،
 * و هر وقت خواستی دکمه‌ی «پیدا کن» عبارت‌های مشترک بین همه‌ی پارت‌های تا اون لحظه رو نشون می‌ده.
 */
class OverlapProjectActivity : AppCompatActivity() {

    private var projectId: Long = -1L
    private var projectName: String = ""
    private val parts = mutableListOf<String>()

    private lateinit var txtProjectName: TextView
    private lateinit var chatContainer: LinearLayout
    private lateinit var edtPartInput: EditText
    private lateinit var edtMinLength: EditText
    private lateinit var btnFindOverlap: Button
    private lateinit var chkExactCount: CheckBox
    private lateinit var chkVerbEnd: CheckBox
    private lateinit var progressBar: ProgressBar
    private lateinit var scrollRoot: ScrollView
    private lateinit var resultsHeading: TextView
    private lateinit var resultsDivider: View
    private lateinit var resultsContainer: LinearLayout

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_overlap_project)

        if (RemoteStatusHelper.blockIfDisabled(this)) return

        projectId = intent.getLongExtra("projectId", -1L)

        txtProjectName = findViewById(R.id.txtProjectName)
        chatContainer = findViewById(R.id.chatContainer)
        edtPartInput = findViewById(R.id.edtPartInput)
        edtMinLength = findViewById(R.id.edtMinLength)
        btnFindOverlap = findViewById(R.id.btnFindOverlap)
        chkExactCount = findViewById(R.id.chkExactCount)
        chkVerbEnd = findViewById(R.id.chkVerbEnd)
        progressBar = findViewById(R.id.progressBarOverlap)
        scrollRoot = findViewById(R.id.scrollRoot)
        resultsHeading = findViewById(R.id.resultsHeading)
        resultsDivider = findViewById(R.id.resultsDivider)
        resultsContainer = findViewById(R.id.resultsContainer)

        loadProject()
        rebuildChatUI()

        findViewById<Button>(R.id.btnNextPart).setOnClickListener {
            val text = edtPartInput.text.toString()
            if (text.isBlank()) {
                Toast.makeText(this, "یه متن بنویس", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            parts.add(text)
            persistProject()
            addChatBubble(parts.size, text)
            edtPartInput.setText("")
            scrollRoot.post { scrollRoot.fullScroll(View.FOCUS_DOWN) }
        }

        btnFindOverlap.setOnClickListener {
            runOverlapDetection()
        }
    }

    override fun onPause() {
        super.onPause()
        persistProject()
    }

    // ---------- ذخیره‌سازی پروژه ----------

    private fun loadAllProjects(): JSONArray = try {
        JSONArray(PrefsHelper.getOverlapProjectsJson(this))
    } catch (e: Exception) {
        JSONArray()
    }

    private fun saveAllProjects(arr: JSONArray) {
        PrefsHelper.saveOverlapProjectsJson(this, arr.toString())
    }

    private fun loadProject() {
        val arr = loadAllProjects()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.getLong("id") == projectId) {
                projectName = obj.getString("name")
                val partsArr = obj.getJSONArray("parts")
                for (j in 0 until partsArr.length()) parts.add(partsArr.getString(j))
                break
            }
        }
        txtProjectName.text = projectName
    }

    private fun persistProject() {
        val arr = loadAllProjects()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.getLong("id") == projectId) {
                val partsArr = JSONArray()
                parts.forEach { partsArr.put(it) }
                obj.put("parts", partsArr)
                break
            }
        }
        saveAllProjects(arr)
    }

    // ---------- رابط چت ----------

    private fun rebuildChatUI() {
        chatContainer.removeAllViews()
        for ((idx, text) in parts.withIndex()) {
            addChatBubble(idx + 1, text)
        }
        scrollRoot.post { scrollRoot.fullScroll(View.FOCUS_DOWN) }
    }

    private fun addChatBubble(index: Int, text: String) {
        val density = resources.displayMetrics.density
        val bubble = TextView(this).apply {
            this.text = "پارت $index\n$text"
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            setBackgroundColor(Color.parseColor("#252525"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.bottomMargin = (10 * density).toInt() }
            setTextIsSelectable(true)
        }
        chatContainer.addView(bubble)
    }

    // ---------- تشخیص الصاق (مثل قبل) ----------

    private fun runOverlapDetection() {
        val minLen = edtMinLength.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 3
        val nonBlankCount = parts.count { it.isNotBlank() }
        if (nonBlankCount < 1) {
            Toast.makeText(this, "حداقل یه پارت لازمه", Toast.LENGTH_SHORT).show()
            return
        }

        btnFindOverlap.isEnabled = false
        progressBar.visibility = View.VISIBLE

        val textsSnapshot = parts.toList()
        val exact = chkExactCount.isChecked
        val verbEnd = chkVerbEnd.isChecked
        executor.execute {
            var phrases = if (exact) computeExactOverlaps(textsSnapshot, minLen)
            else computeOverlaps(textsSnapshot, minLen)
            if (verbEnd) phrases = keepCompleteSentences(phrases, minLen, exact)
            mainHandler.post {
                progressBar.visibility = View.GONE
                btnFindOverlap.isEnabled = true
                showResults(phrases)
                scrollRoot.post { scrollRoot.fullScroll(View.FOCUS_DOWN) }
            }
        }
    }

    private fun tokenize(text: String): List<String> =
        Regex("[^\\s\u200c]+").findAll(text).map { it.value }.toList()

    // ---------- موتورِ سریعِ پیدا کردنِ عبارت‌های مشترک ----------
    // به‌جای مقایسه‌ی «هر کلمه با هر کلمه» (که با متن‌های بلند خیلی کند بود)، کلمه‌ها به عدد تبدیل می‌شن،
    // از هر پنجره‌ی N کلمه‌ای یه هش ساخته می‌شه و فقط پنجره‌های هم‌هش با هم مقایسه می‌شن.

    private class Prepared(val tokens: List<List<String>>, val ids: List<IntArray>)

    private fun prepare(texts: List<String>): Prepared {
        val tokens = texts.map { tokenize(it) }
        val intern = HashMap<String, Int>()
        val ids = tokens.map { list ->
            IntArray(list.size) { idx -> intern.getOrPut(list[idx]) { intern.size } }
        }
        return Prepared(tokens, ids)
    }

    // هشِ همه‌ی پنجره‌های k‌کلمه‌ای (با هش غلتان)
    private fun windowHashes(a: IntArray, k: Int): LongArray {
        val cnt = a.size - k + 1
        if (cnt <= 0 || k <= 0) return LongArray(0)
        val base = 1000003L
        var pow = 1L
        for (t in 1 until k) pow *= base
        val out = LongArray(cnt)
        var h = 0L
        for (i in 0 until k) h = h * base + (a[i] + 1)
        out[0] = h
        for (i in 1 until cnt) {
            h = (h - (a[i - 1] + 1) * pow) * base + (a[i + k - 1] + 1)
            out[i] = h
        }
        return out
    }

    // نمایه‌ی پنجره‌ها: هر هش → زنجیره‌ی جاهایی که اون هش رو دارن (به ترتیب صعودی)
    private class WindowIndex(hashes: LongArray) {
        val head = HashMap<Long, Int>(hashes.size * 2 + 1)
        val next = IntArray(hashes.size) { -1 }

        init {
            for (p in hashes.indices.reversed()) {
                val prev = head.put(hashes[p], p)
                next[p] = prev ?: -1
            }
        }
    }

    private fun computeOverlaps(texts: List<String>, minLen: Int): List<String> {
        val prep = prepare(texts)
        val hashes = prep.ids.map { windowHashes(it, minLen) }
        val indexes = hashes.map { WindowIndex(it) }
        val phrases = LinkedHashSet<String>()

        for (i in texts.indices) {
            if (prep.ids[i].size < minLen) continue
            // تکرار داخل خودِ همین پارت (حتی وقتی فقط یه پارت داریم)
            collectRuns(prep.ids[i], hashes[i], prep.tokens[i], prep.ids[i], indexes[i], minLen, true, phrases)
            for (j in i + 1 until texts.size) {
                if (prep.ids[j].size < minLen) continue
                collectRuns(prep.ids[i], hashes[i], prep.tokens[i], prep.ids[j], indexes[j], minLen, false, phrases)
            }
        }
        return phrases.toList()
    }

    // همه‌ی «ران»های مشترکِ بیشینه (حداقل k کلمه) بین a و b رو پیدا می‌کنه
    private fun collectRuns(
        a: IntArray,
        ha: LongArray,
        tokensA: List<String>,
        b: IntArray,
        indexB: WindowIndex,
        k: Int,
        excludeDiagonal: Boolean,
        out: MutableSet<String>
    ) {
        for (i in ha.indices) {
            var j = indexB.head[ha[i]] ?: continue
            while (j != -1) {
                // وقتی یه پارت رو با خودش مقایسه می‌کنیم، تطبیق با همون موقعیت بی‌معنیه
                if (!(excludeDiagonal && i == j)) {
                    var ok = true
                    for (t in 0 until k) {
                        if (a[i + t] != b[j + t]) { ok = false; break }
                    }
                    // فقط از اول هر ران شروع می‌کنیم تا هر عبارت یه بار ساخته بشه
                    if (ok && (i == 0 || j == 0 || a[i - 1] != b[j - 1])) {
                        var len = k
                        while (i + len < a.size && j + len < b.size && a[i + len] == b[j + len]) len++
                        out.add(tokensA.subList(i, i + len).joinToString(" "))
                    }
                }
                j = indexB.next[j]
            }
        }
    }

    // حالت «دقیقاً N کلمه»: فقط عبارت‌هایی که درست N کلمه‌ان و حداقل دو بار (تو دو پارت یا دو جای یه پارت) اومدن
    private fun computeExactOverlaps(texts: List<String>, n: Int): List<String> {
        val prep = prepare(texts)
        val hashes = prep.ids.map { windowHashes(it, n) }
        val counts = HashMap<Long, Int>()
        for (hs in hashes) for (h in hs) counts[h] = (counts[h] ?: 0) + 1

        val emitted = HashSet<Long>()
        val out = ArrayList<String>()
        for (p in hashes.indices) {
            val hs = hashes[p]
            for (pos in hs.indices) {
                val h = hs[pos]
                if ((counts[h] ?: 0) >= 2 && emitted.add(h)) {
                    out.add(prep.tokens[p].subList(pos, pos + n).joinToString(" "))
                }
            }
        }
        return out
    }

    // «جمله‌ی کامل»: آخرش فعل باشه و قبل از فعل، حداقل یه کلمه‌ی غیرفعل (فاعل/نهاد) داشته باشه.
    // تو حالت عادی، عبارت تا آخرین فعلش بریده می‌شه؛ تو حالت «دقیقاً N کلمه» فقط فیلتر می‌شه تا تعداد عوض نشه.
    private fun keepCompleteSentences(phrases: List<String>, minLen: Int, exact: Boolean): List<String> {
        val out = LinkedHashSet<String>()
        for (phrase in phrases) {
            val words = phrase.split(" ").filter { it.isNotEmpty() }
            val lastVerb = words.indexOfLast { PersianGrammar.verbPerson(it) > 0 }
            if (lastVerb < 1) continue // فعل نداره، یا فعل اولِ عبارته و چیزی قبلش نیست
            if (exact && lastVerb != words.size - 1) continue
            val sentence = words.subList(0, lastVerb + 1)
            if (sentence.size < minLen) continue
            // قبل از فعل‌ها حداقل یه کلمه‌ی غیرفعل (فاعل) هست؟
            val hasSubject = sentence.subList(0, sentence.size - 1).any { PersianGrammar.verbPerson(it) == 0 }
            if (!hasSubject) continue
            out.add(sentence.joinToString(" "))
        }
        return out.toList()
    }

    private fun underlinedRed(text: String): SpannableStringBuilder {
        val builder = SpannableStringBuilder(text)
        builder.setSpan(ForegroundColorSpan(Color.RED), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        builder.setSpan(UnderlineSpan(), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return builder
    }

    private fun showResults(phrases: List<String>) {
        resultsContainer.removeAllViews()
        resultsHeading.visibility = View.VISIBLE
        resultsDivider.visibility = View.VISIBLE
        val density = resources.displayMetrics.density

        if (phrases.isEmpty()) {
            val note = TextView(this).apply {
                text = "هیچ عبارت مشترکی پیدا نشد"
                setTextColor(Color.parseColor("#888888"))
            }
            resultsContainer.addView(note)
            return
        }

        // به‌جای دو ویو برای هر عبارت (با هزاران نتیجه خیلی کند بود)، هر ۱۵۰ عبارت تو یه متنِ انتخاب‌پذیر میان
        val chunkSize = 150
        var start = 0
        while (start < phrases.size) {
            val end = minOf(start + chunkSize, phrases.size)
            val builder = SpannableStringBuilder()
            for (idx in start until end) {
                val label = "${idx + 1}. "
                val labelStart = builder.length
                builder.append(label)
                builder.setSpan(ForegroundColorSpan(Color.parseColor("#888888")), labelStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                val phraseStart = builder.length
                builder.append(phrases[idx])
                builder.setSpan(ForegroundColorSpan(Color.RED), phraseStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                builder.setSpan(UnderlineSpan(), phraseStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (idx != end - 1) builder.append("\n\n")
            }
            val chunkView = TextView(this).apply {
                text = builder
                setTextIsSelectable(true)
                textSize = 15f
                setPadding(0, 0, 0, (10 * density).toInt())
            }
            resultsContainer.addView(chunkView)
            start = end
        }

        // دکمه‌ی کپیِ همه، همیشه ته‌ته‌ِ لیستِ نتایج
        val btnCopyAll = Button(this).apply {
            text = "کپیِ همه‌ی عبارت‌های پیداشده (${phrases.size})"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).also { it.topMargin = (12 * density).toInt() }
            setOnClickListener {
                val joined = phrases.joinToString("\n")
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("عبارت‌های مشترک", joined))
                Toast.makeText(this@OverlapProjectActivity, "همه‌ی ${phrases.size} عبارت کپی شد", Toast.LENGTH_SHORT).show()
            }
        }
        resultsContainer.addView(btnCopyAll)
    }
}
