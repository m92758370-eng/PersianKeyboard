package com.customkeyboard.app

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * ذخیره‌سازیِ سنگینِ «ترکیب کلمات» (پارت‌ها و جفت‌کلمه‌های مصرف‌شده).
 *
 * قبلاً همه‌ی این‌ها تو SharedPreferences (یه رشته‌ی غول‌پیکر) ذخیره می‌شد و با هر بار تولید پارت
 * کل رشته دوباره خونده/ساخته می‌شد؛ با لیست‌های بزرگ (چند هزار کلمه) حافظه پر می‌شد و برنامه می‌پرید بیرون.
 * حالا:
 *  - پارت‌ها تو یه فایل ساده‌ان و تو حافظه نگه داشته می‌شن؛ نوشتنشون تو ترد پس‌زمینه انجام می‌شه
 *  - جفت‌کلمه‌ها فقط به‌صورت عددِ ۶۴بیتی (هش) تو یه مجموعه‌ی سبک و یه فایل باینری ذخیره می‌شن
 *  - اطلاعات قدیمیِ SharedPreferences یه بار به‌صورت خودکار منتقل می‌شه
 */
object WordShuffleStore {

    private const val PARAGRAPHS_FILE = "ws_paragraphs.txt"
    private const val PAIRS_FILE = "ws_pairs.bin"
    private const val MIGRATED_FILE = "ws_migrated_v1"
    private const val SEP = "\u0001"

    private val io = Executors.newSingleThreadExecutor()
    private val lock = Any()

    private var paragraphs: MutableList<String>? = null
    private var pairs: LongSet? = null

    // برای نمایشِ سریعِ تعداد پارت‌ها، بدون اینکه چیزی خونده بشه
    @Volatile
    var cachedParagraphCount: Int = 0
        private set

    /** یه مجموعه‌ی ساده و سریع از عددهای Long (بدون boxing) */
    class LongSet {
        private var table = LongArray(1 shl 12)
        private var mask = table.size - 1
        var size = 0
            private set

        private fun fix(k: Long): Long = if (k == 0L) 1L else k

        fun contains(key: Long): Boolean {
            val k = fix(key)
            var i = (k xor (k ushr 32)).toInt() and mask
            while (true) {
                val v = table[i]
                if (v == 0L) return false
                if (v == k) return true
                i = (i + 1) and mask
            }
        }

        /** true یعنی تازه اضافه شد */
        fun add(key: Long): Boolean {
            val k = fix(key)
            if ((size + 1) * 2 > table.size) grow()
            var i = (k xor (k ushr 32)).toInt() and mask
            while (true) {
                val v = table[i]
                if (v == 0L) {
                    table[i] = k
                    size++
                    return true
                }
                if (v == k) return false
                i = (i + 1) and mask
            }
        }

        private fun grow() {
            val old = table
            table = LongArray(old.size * 2)
            mask = table.size - 1
            for (v in old) {
                if (v != 0L) {
                    var i = (v xor (v ushr 32)).toInt() and mask
                    while (table[i] != 0L) i = (i + 1) and mask
                    table[i] = v
                }
            }
        }
    }

    // ---------- هش ----------

    fun wordHash(word: String): Long {
        var h = -3750763034362895579L
        for (c in word) {
            h = (h xor c.code.toLong()) * 1099511628211L
        }
        return h
    }

    fun pairKey(h1: Long, h2: Long): Long {
        var x = h1 * -7046029254386353131L + h2
        x = x xor (x ushr 33)
        x *= -49064778989728563L
        x = x xor (x ushr 33)
        return x
    }

    // ---------- بارگذاری و انتقال از سیستم قدیمی ----------

    private fun ensureLoaded(context: Context) {
        synchronized(lock) {
            if (paragraphs != null && pairs != null) return
            val dir = context.applicationContext.filesDir
            migrateOldDataIfNeeded(context, dir)

            val list = ArrayList<String>()
            val pf = File(dir, PARAGRAPHS_FILE)
            if (pf.exists()) {
                try {
                    val text = pf.readText(Charsets.UTF_8)
                    for (p in text.split(SEP)) if (p.isNotEmpty()) list.add(p)
                } catch (t: Throwable) {
                }
            }
            paragraphs = list
            cachedParagraphCount = list.size

            val set = LongSet()
            val qf = File(dir, PAIRS_FILE)
            if (qf.exists()) {
                try {
                    DataInputStream(BufferedInputStream(FileInputStream(qf), 1 shl 16)).use { input ->
                        while (true) set.add(input.readLong())
                    }
                } catch (e: EOFException) {
                } catch (t: Throwable) {
                }
            }
            pairs = set
        }
    }

    private fun migrateOldDataIfNeeded(context: Context, dir: File) {
        val marker = File(dir, MIGRATED_FILE)
        if (marker.exists()) return
        try {
            // پارت‌های قدیمی
            try {
                val old = PrefsHelper.getParagraphs(context)
                if (old.isNotEmpty()) {
                    val sb = StringBuilder()
                    for (p in old) sb.append(p).append(SEP)
                    File(dir, PARAGRAPHS_FILE).writeText(sb.toString(), Charsets.UTF_8)
                }
                val lastWord = PrefsHelper.getLastWord(context)
                PrefsHelper.clearParagraphs(context) // این آخرین کلمه رو هم پاک می‌کنه
                if (lastWord != null) PrefsHelper.setLastWord(context, lastWord)
            } catch (t: Throwable) {
            }
            // جفت‌کلمه‌های قدیمی
            try {
                val oldPairs = PrefsHelper.getUsedPairs(context)
                if (oldPairs.isNotEmpty()) {
                    DataOutputStream(BufferedOutputStream(FileOutputStream(File(dir, PAIRS_FILE), true))).use { out ->
                        for ((a, b) in oldPairs) out.writeLong(pairKey(wordHash(a), wordHash(b)))
                    }
                }
            } catch (t: Throwable) {
                // اگه اطلاعات قدیمی اونقدر بزرگ بود که حافظه نکشید، همین باعثِ پریدن برنامه بود؛ ازش می‌گذریم
            }
            try {
                PrefsHelper.clearUsedPairs(context)
            } catch (t: Throwable) {
            }
        } finally {
            try {
                marker.writeText("1")
            } catch (t: Throwable) {
            }
        }
    }

    /** باید تو ترد پس‌زمینه صدا زده بشه (اولین بار ممکنه کمی طول بکشه) */
    fun preload(context: Context) {
        ensureLoaded(context)
    }

    // ---------- پارت‌ها ----------

    fun loadParagraphs(context: Context): List<String> {
        ensureLoaded(context)
        synchronized(lock) { return ArrayList(paragraphs!!) }
    }

    fun addParagraph(context: Context, text: String): Int {
        ensureLoaded(context)
        val file = File(context.applicationContext.filesDir, PARAGRAPHS_FILE)
        val count: Int
        synchronized(lock) {
            paragraphs!!.add(text)
            count = paragraphs!!.size
            cachedParagraphCount = count
        }
        io.execute {
            try {
                BufferedOutputStream(FileOutputStream(file, true)).use { out ->
                    out.write((text + SEP).toByteArray(Charsets.UTF_8))
                }
            } catch (t: Throwable) {
            }
        }
        return count
    }

    fun updateParagraph(context: Context, index: Int, newText: String) {
        ensureLoaded(context)
        var changed = false
        synchronized(lock) {
            val list = paragraphs!!
            if (index in list.indices) {
                list[index] = if (newText.isEmpty()) " " else newText
                changed = true
            }
        }
        if (changed) rewriteParagraphsAsync(context)
    }

    fun deleteParagraphAt(context: Context, index: Int) {
        ensureLoaded(context)
        var changed = false
        synchronized(lock) {
            val list = paragraphs!!
            if (index in list.indices) {
                list.removeAt(index)
                cachedParagraphCount = list.size
                changed = true
            }
        }
        if (changed) rewriteParagraphsAsync(context)
    }

    fun clearParagraphs(context: Context) {
        ensureLoaded(context)
        synchronized(lock) {
            paragraphs!!.clear()
            cachedParagraphCount = 0
        }
        PrefsHelper.setLastWord(context, null)
        rewriteParagraphsAsync(context)
    }

    private fun rewriteParagraphsAsync(context: Context) {
        val file = File(context.applicationContext.filesDir, PARAGRAPHS_FILE)
        val snapshot: List<String>
        synchronized(lock) { snapshot = ArrayList(paragraphs!!) }
        io.execute {
            try {
                val tmp = File(file.parentFile, "$PARAGRAPHS_FILE.tmp")
                BufferedOutputStream(FileOutputStream(tmp)).use { out ->
                    for (p in snapshot) out.write((p + SEP).toByteArray(Charsets.UTF_8))
                }
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            } catch (t: Throwable) {
            }
        }
    }

    // ---------- جفت‌کلمه‌های مصرف‌شده ----------

    /** مجموعه‌ی زنده‌ی جفت‌ها؛ فقط از یه ترد (همونی که پارت می‌سازه) استفاده بشه */
    fun usedPairs(context: Context): LongSet {
        ensureLoaded(context)
        return pairs!!
    }

    /** جفت‌های تازه رو تو فایل ذخیره می‌کنه (تو ترد پس‌زمینه‌ی خودش) */
    fun persistNewPairs(context: Context, newKeys: LongArray, count: Int) {
        if (count <= 0) return
        val file = File(context.applicationContext.filesDir, PAIRS_FILE)
        val copy = newKeys.copyOf(count)
        io.execute {
            try {
                DataOutputStream(BufferedOutputStream(FileOutputStream(file, true), 1 shl 16)).use { out ->
                    for (k in copy) out.writeLong(k)
                }
            } catch (t: Throwable) {
            }
        }
    }
}
