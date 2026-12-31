package app.transy.asr

import app.transy.core.Word

sealed interface AsrEvent {
    data class Commit(val words: List<Word>) : AsrEvent
    data class Replace(val words: List<Word>) : AsrEvent
    data class Partial(val words: List<Word>) : AsrEvent
    data class EndOfTurn(val atMs: Long, val probability: Float) : AsrEvent
}
