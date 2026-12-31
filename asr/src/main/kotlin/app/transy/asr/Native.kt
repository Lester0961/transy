package app.transy.asr

/** JNI functions in `bridge.cpp`. Handles are native pointers; [AsrModel] guards their lifetime. */
internal object Native {
    init {
        System.loadLibrary("transyasr")
    }

    external fun load(asr: String, vad: String, paragraphs: String?, threads: Int): Long
    external fun free(model: Long)
    external fun languages(model: Long): Array<String>

    external fun sessionNew(model: Long, language: String, context: ByteArray?): Long
    external fun sessionPush(session: Long, pcm: FloatArray, count: Int): ByteArray
    external fun sessionFinish(session: Long): ByteArray
    external fun sessionFree(session: Long)

    external fun fileNew(model: Long, language: String, context: ByteArray?): Long
    external fun filePush(file: Long, pcm: FloatArray, count: Int)
    external fun fileFinish(file: Long)
    external fun fileNext(file: Long): ByteArray?
    external fun fileProgress(file: Long): Float
    external fun fileFree(file: Long)

    external fun pinFastCores(): Int
}
