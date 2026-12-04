package com.customkeyboard.app

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * دیکشنریِ کاملاً خودآموز برای کلماتِ پیشنهادی: هیچ لیستِ از پیش آماده‌ای نداره.
 * هر کلمه‌ای که کاربر با فاصله یا اینتر تمومش کنه، شمارنده‌ش یکی زیاد می‌شه؛
 * وقتی بیشتر از LEARN_THRESHOLD بار تایپ بشه (یعنی از دفعه‌ی چهارم به بعد)،
 * تو پیشنهادها ظاهر می‌شه.
 *
 * برای سرعت (مخصوصاً تو تایپ خودکار): شمارنده‌ها تو حافظه نگه داشته می‌شن و فقط
 * هر چند ثانیه یه بار (نه با هر کلمه) تو SharedPreferences ذخیره می‌شن.
 */
object WordDictionary {

    private const val LEARN_THRESHOLD = 3 // بیشتر از این تعداد تکرار = پیشنهاد داده می‌شه
    private const val MAX_WORDS = 400      // سقفِ تعداد کلمات ذخیره‌شده، برای جلوگیری از بزرگ‌شدنِ بی‌حدِ حافظه
    private const val SAVE_DELAY_MS = 2000L

    private val handler = Handler(Looper.getMainLooper())
    private var counts: MutableMap<String, Int>? = null
    private var appContext: Context? = null
    private var dirty = false
    private val saveRunnable = Runnable { saveNow() }

    private fun load(context: Context): MutableMap<String, Int> {
        counts?.let { return it }
        appContext = context.applicationContext
        val loaded = HashMap(PrefsHelper.getUserWordCounts(context))
        counts = loaded
        return loaded
    }

    private fun saveNow() {
        val c = counts ?: return
        val ctx = appContext ?: return
        if (!dirty) return
        dirty = false
        PrefsHelper.setUserWordCounts(ctx, c)
    }

    /** ذخیره‌ی فوری (مثلاً وقتی کیبورد بسته می‌شه) */
    fun flush() {
        handler.removeCallbacks(saveRunnable)
        saveNow()
    }

    /** وقتی کاربر یه کلمه رو با فاصله/اینتر/زدنِ پیشنهاد تموم می‌کنه، صداش کن. */
    fun recordTyped(context: Context, word: String) {
        val trimmed = word.trim()
        if (trimmed.length < 2) return // تک‌حرفی‌ها یاد گرفته نشن

        val map = load(context)
        map[trimmed] = (map[trimmed] ?: 0) + 1

        if (map.size > MAX_WORDS) {
            // کم‌تکرارترین‌ها رو حذف کن تا اندازه‌ش کنترل‌شده بمونه
            val toDrop = map.entries.sortedBy { it.value }.take(map.size - MAX_WORDS).map { it.key }
            toDrop.forEach { map.remove(it) }
        }

        dirty = true
        handler.removeCallbacks(saveRunnable)
        handler.postDelayed(saveRunnable, SAVE_DELAY_MS)
    }

    /** لیستِ پیشنهادها برای پیشوندِ فعلی؛ فقط کلماتی که از آستانه رد شدن برمی‌گرده. */
    fun getSuggestions(context: Context, prefix: String, limit: Int = 3): List<String> {
        if (prefix.isBlank()) return emptyList()
        val map = load(context)
        return map.entries
            .filter { it.value > LEARN_THRESHOLD && it.key != prefix && it.key.startsWith(prefix) }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limit)
            .map { it.key }
    }
}
