package com.asis.reev.clip

/** What a copied text looks like, and the useful pieces inside it (a phone number in a message). Pure and local. */
object ClipText {
    enum class Kind(val label: String) { TEXT("Text"), NUMBER("Number"), PHONE("Phone number"), LINK("Link"), EMAIL("Email") }

    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+")
    private val LINK = Regex("(?:https?://|www\\.)[^\\s<>\"]+", RegexOption.IGNORE_CASE)
    private val PHONE = Regex("(?<![\\w.+])\\+?\\(?\\d[\\d ()-]{5,}\\d(?![\\w])")
    private val NUMBER = Regex("(?<![\\w.,/-])\\d{4,}(?![\\w]|[.,/-]\\d)")
    private val DATE = Regex("\\d{1,4}[- ]\\d{1,2}[- ]\\d{1,4}")

    private fun isPhone(s: String) = s.count { it.isDigit() } in 8..15 && !DATE.matches(s)

    fun kindOf(text: String): Kind {
        val t = text.trim()
        return when {
            EMAIL.matches(t) -> Kind.EMAIL
            LINK.matches(t) -> Kind.LINK
            PHONE.matches(t) && isPhone(t) -> Kind.PHONE
            t.isNotEmpty() && t.all { it.isDigit() } -> Kind.NUMBER
            else -> Kind.TEXT
        }
    }

    /** Emails, links, phone numbers and codes inside a longer text, in the order they appear. */
    fun parts(text: String, max: Int = 2): List<String> {
        if (kindOf(text) != Kind.TEXT) return emptyList()
        val found = ArrayList<Pair<IntRange, String>>()
        fun take(re: Regex, trim: Boolean = false, ok: (String) -> Boolean = { true }) {
            for (m in re.findAll(text)) {
                if (found.any { it.first.first <= m.range.last && m.range.first <= it.first.last }) continue
                val v = if (trim) m.value.trimEnd('.', ',', ')', '!', '?', ';', ':') else m.value
                if (ok(v)) found += m.range to v
            }
        }
        take(LINK, trim = true); take(EMAIL); take(PHONE, ok = ::isPhone); take(NUMBER)
        return found.sortedBy { it.first.first }.map { it.second }.distinct().take(max)
    }
}
