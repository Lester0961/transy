package app.transy.asr

/** A recognized word. [join] means it is written without a space before it. */
data class Word(val text: String, val startMs: Long, val endMs: Long, val join: Boolean = false)

sealed interface AsrEvent {
    data class Commit(val words: List<Word>) : AsrEvent
    data class Replace(val words: List<Word>) : AsrEvent
    data class Partial(val words: List<Word>) : AsrEvent
    data class EndOfTurn(val atMs: Long, val probability: Float) : AsrEvent
}
