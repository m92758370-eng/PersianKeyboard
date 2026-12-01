package com.customkeyboard.app

import kotlin.random.Random

/**
 * چینشِ «پاراگراف‌نویسی هوشمند» برای ترکیب کلمات.
 *
 * هیچ مدل زبانی‌ای تو کار نیست؛ این یه تشخیصِ قاعده‌محور و آفلاینه:
 *  - فعل: با پیشوند می‌/نمی‌، شناسه‌های فعل (م، ی، یم، ید، ند)، ریشه‌های رایج، «است/هست/نیست» و ماضیِ نقلی (رفته‌ام)
 *  - فاعل: ضمیرهای من، تو، او، ما، شما، آن‌ها (و مشابه)
 * هر جمله با فاعل شروع و با فعل تموم می‌شه (ساختار فارسی: فاعل ... فعل).
 * نقطه و پاراگراف‌بندی نداره؛ فقط ترتیبِ کلمه‌ها (بدون ویرگول). تشخیص صددرصد نیست؛ کلمه‌های نامعلوم «اسم/بقیه» حساب می‌شن.
 */
object PersianGrammar {

    private const val ZWNJ = '‌'

    class Token(val id: Int, val raw: String)

    /** suffix = علامتِ بعد از کلمه (، یا .) + جداکننده‌ی بعدی (فاصله یا خط‌خالی) */
    class Slot(val token: Token, val suffix: String)

    // ضمیر → شخص (۱ من، ۲ تو، ۳ او، ۴ ما، ۵ شما، ۶ آن‌ها)
    private val pronounPerson = mapOf(
        "من" to 1, "تو" to 2, "او" to 3, "ایشان" to 3, "ایشون" to 3, "اون" to 3,
        "ما" to 4, "شما" to 5,
        "آنها" to 6, "انها" to 6, "اونها" to 6, "اینها" to 6, "ایشانها" to 6
    )

    private val pastStems = setOf(
        "رفت", "آمد", "امد", "گفت", "دید", "کرد", "شد", "بود", "خورد", "داد", "گرفت", "نوشت",
        "خواند", "دانست", "خواست", "ماند", "افتاد", "ایستاد", "نشست", "برد", "آورد", "زد", "شنید",
        "فهمید", "پرسید", "گذشت", "ساخت", "یافت", "توانست", "کشید", "رسید", "ریخت", "گشت",
        "پرداخت", "شناخت", "فرستاد", "پذیرفت", "گذاشت", "داشت", "پخت", "دوید", "خندید", "گریست",
        "نمود", "نیافت", "ترسید", "خوابید", "پوشید", "چید", "بست", "شکست", "نشاند", "کاشت"
    )

    private val presentStems = setOf(
        "کن", "شو", "دار", "خواه", "باش", "گو", "رو", "خور", "ده", "بر", "آور", "زن", "بین",
        "گیر", "نویس", "خوان", "دان", "توان", "مان", "افت", "آی", "آ", "نشین", "ساز", "یاب",
        "پرس", "فهم", "شنو", "کش", "رس", "ریز", "گذر", "پرداز", "شناس", "فرست", "پذیر", "گذار"
    )

    private val pastEndings = listOf("یم" to 4, "ید" to 5, "ند" to 6, "م" to 1, "ی" to 2, "" to 3)
    private val presentEndings = listOf("یم" to 4, "ید" to 5, "ند" to 6, "م" to 1, "ی" to 2, "د" to 3)

    private val fixedForms = mapOf(
        "است" to 3, "هست" to 3, "نیست" to 3,
        "هستم" to 1, "هستی" to 2, "هستیم" to 4, "هستید" to 5, "هستند" to 6,
        "نیستم" to 1, "نیستی" to 2, "نیستیم" to 4, "نیستید" to 5, "نیستند" to 6,
        "بودند" to 6, "باشد" to 3, "باشند" to 6, "خواهد" to 3, "خواهند" to 6, "خواهم" to 1,
        "خواهی" to 2, "خواهیم" to 4, "خواهید" to 5, "باید" to 3
    )

    private val perfectEndings = listOf("اند" to 6, "ایم" to 4, "اید" to 5, "ام" to 1, "ای" to 2, "است" to 3)

    private fun clean(raw: String): String = raw.trim { !it.isLetter() && it != ZWNJ }

    private fun norm(raw: String): String =
        clean(raw).replace(ZWNJ.toString(), "").replace('ي', 'ی').replace('ك', 'ک')

    private fun matchForm(w: String): Int {
        if (w.isEmpty()) return 0
        fixedForms[w]?.let { return it }
        for ((e, p) in pastEndings) {
            if (w.endsWith(e) && w.length > e.length && w.dropLast(e.length) in pastStems) return p
        }
        for ((e, p) in presentEndings) {
            if (w.endsWith(e) && w.length > e.length && w.dropLast(e.length) in presentStems) return p
        }
        return 0
    }

    private fun suffixPerson(w: String): Int = when {
        w.endsWith("یم") -> 4
        w.endsWith("ند") -> 6
        w.endsWith("ید") -> 5
        w.endsWith("م") -> 1
        w.endsWith("ی") -> 2
        else -> 3
    }

    /** ۰ یعنی فعل نیست؛ در غیر این صورت شخصِ فعل (۱ تا ۶) */
    fun verbPerson(raw: String): Int {
        val c = clean(raw)
        val n = norm(raw)
        if (n.length < 2) return 0

        matchForm(n).let { if (it > 0) return it }

        if (n.startsWith("ن")) matchForm(n.drop(1)).let { if (it > 0) return it }

        if (n.startsWith("ب") && n.length > 2) {
            val rest = n.drop(1)
            matchForm(rest).let { if (it > 0) return it }
            if (rest in presentStems) return 2 // امر: برو، بگو...
            if (rest.startsWith("ن")) matchForm(rest.drop(1)).let { if (it > 0) return it }
        }

        for (prefix in listOf("نمی", "می")) {
            if (n.startsWith(prefix) && n.length > prefix.length + 1) {
                val rest = n.drop(prefix.length)
                matchForm(rest).let { if (it > 0) return it }
                // «می‌» با نیم‌فاصله حتماً فعله (می‌رود)، ولی «میز/میوه» نه
                if (c.startsWith(prefix.dropLast(2) + "می" + ZWNJ) || c.startsWith(prefix + ZWNJ)) {
                    return suffixPerson(rest)
                }
            }
        }

        // ماضی نقلی: رفته‌ام، گفته‌اند، کرده‌است
        if (c.contains(ZWNJ)) {
            for ((e, p) in perfectEndings) {
                if (c.endsWith(ZWNJ + e)) {
                    val before = c.dropLast(e.length + 1)
                    if (before.length >= 3 && before.endsWith("ه") && before[before.length - 2] in "تد") return p
                }
            }
        }
        return 0
    }

    /** ۰ یعنی ضمیر نیست؛ در غیر این صورت شخص (۱ تا ۶) */
    fun pronounPerson(raw: String): Int = pronounPerson[norm(raw)] ?: 0

    /**
     * کلمه‌ها رو به جمله می‌چینه: فاعل اول، فعل آخر (بدون نقطه و پاراگراف).
     * تعداد و خودِ کلمه‌ها دست‌نخورده‌ست؛ فقط ترتیبشون و علامت‌ها عوض می‌شه.
     */
    fun arrange(tokens: List<Token>, rnd: Random): List<Slot> {
        if (tokens.isEmpty()) return emptyList()

        val verbs = ArrayList<Pair<Token, Int>>()
        val pronouns = ArrayList<Pair<Token, Int>>()
        val others = ArrayList<Token>()
        for (t in tokens) {
            val pp = pronounPerson(t.raw)
            if (pp > 0) { pronouns.add(t to pp); continue }
            val vp = verbPerson(t.raw)
            if (vp > 0) verbs.add(t to vp) else others.add(t)
        }

        val verbsTotal = verbs.size
        var nonVerbLeft = pronouns.size + others.size
        val sentCount = maxOf(verbsTotal, (nonVerbLeft + 8) / 9, 1)

        val slots = ArrayList<Slot>(tokens.size)

        for (i in 0 until sentCount) {
            val remainingSentences = sentCount - i
            var n = if (remainingSentences == 1) nonVerbLeft
            else {
                val base = (nonVerbLeft + remainingSentences - 1) / remainingSentences
                (base + rnd.nextInt(-1, 2)).coerceIn(if (nonVerbLeft > 0) 1 else 0, nonVerbLeft)
            }

            val words = ArrayList<Token>()
            var subjectPerson = 0

            if (n > 0 && pronouns.isNotEmpty()) {
                val (t, p) = pronouns.removeAt(0)
                words.add(t)
                subjectPerson = p
                n--
                nonVerbLeft--
            }
            while (n > 0 && (others.isNotEmpty() || pronouns.isNotEmpty())) {
                if (others.isNotEmpty()) words.add(others.removeAt(0))
                else words.add(pronouns.removeAt(0).first)
                n--
                nonVerbLeft--
            }

            // فعل: پخش یکنواخت بین جمله‌ها (یا اجباری اگه دیگه جایی نمونده)
            val verbsLeft = verbs.size
            val wantVerb = verbsLeft > 0 && (
                verbsLeft >= remainingSentences ||
                    ((i + 1) * verbsTotal / sentCount > i * verbsTotal / sentCount)
                )
            if (wantVerb) {
                var idx = 0
                if (subjectPerson > 0) {
                    val match = verbs.indexOfFirst { it.second == subjectPerson }
                    if (match >= 0) idx = match
                }
                words.add(verbs.removeAt(idx).first)
            }

            if (words.isEmpty()) continue

            for (t in words) slots.add(Slot(t, " "))
        }

        // اگه فعلی جا موند (نباید پیش بیاد)، ته آخرین جمله میره
        for ((t, _) in verbs) slots.add(Slot(t, " "))

        // آخرِ متن: بدون فاصله‌ی اضافه
        if (slots.isNotEmpty()) {
            val lastSlot = slots.removeAt(slots.size - 1)
            slots.add(Slot(lastSlot.token, ""))
        }
        return slots
    }
}
