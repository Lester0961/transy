package app.transy.core

/** A recognized word. [join] means it is written without a space before it. */
data class Word(val text: String, val startMs: Long, val endMs: Long, val join: Boolean = false)

/** A sentence-sized piece of a transcript. [words] is empty once the user has edited the text. */
data class Segment(
    val id: Long,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<Word> = emptyList(),
    val edited: Boolean = false,
)

fun List<Word>.joinText(): String = buildString {
    for (word in this@joinText) {
        if (word.text.isBlank()) continue
        if (isNotEmpty() && !word.join) append(' ')
        append(word.text)
    }
}

private const val SENTENCE_ENDS = ".?!。？！"
private const val PAUSE_MS = 1_200L
private const val MAX_CHARS = 200

/** Splits words into segments at sentence ends, paragraph breaks, long pauses, or when a segment grows long. */
fun segmentsOf(words: List<Word>): List<Segment> {
    val segments = mutableListOf<Segment>()
    val current = mutableListOf<Word>()
    var length = 0
    fun flush() {
        if (current.isEmpty()) return
        segments += Segment(0, current.first().startMs, current.last().endMs, current.joinText(), current.toList())
        current.clear()
        length = 0
    }
    for (word in words) {
        if (word.text.isBlank()) {
            if ('\n' in word.text) flush()
            continue
        }
        if (current.isNotEmpty() && word.startMs - current.last().endMs > PAUSE_MS) flush()
        current += word
        length += word.text.length + 1
        if (word.text.trimEnd('"', '\'', ')', '”', '’').lastOrNull()?.let { it in SENTENCE_ENDS } == true || length >= MAX_CHARS) {
            flush()
        }
    }
    flush()
    return segments
}
