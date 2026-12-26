package app.taskdav.domain

/** Text received from another app (share sheet or "process text"), split into a title and a body. */
data class SharedText(val title: String, val body: String) {
    companion object {
        private const val MAX_TITLE = 100

        fun from(subject: String?, text: String): SharedText {
            val clean = text.trim()
            val subj = subject.orEmpty().trim()
            if (subj.isNotEmpty()) return SharedText(subj.take(MAX_TITLE), clean)
            val lines = clean.lines()
            val first = lines.first().trim()
            return when {
                lines.size == 1 && clean.length <= MAX_TITLE -> SharedText(clean, "")
                first.length in 1..MAX_TITLE -> SharedText(first, lines.drop(1).joinToString("\n").trim())
                else -> SharedText(clean.take(MAX_TITLE).trim(), clean)
            }
        }
    }
}
