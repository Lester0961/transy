package app.transy.models

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.transy.core.DownloadException
import app.transy.core.Downloader
import app.transy.core.Leases
import app.transy.core.ModelFile
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONObject

data class LanguagePack(val id: String, val languages: List<String>, val file: ModelFile)

class ModelCatalog(json: String) {
    private val root = JSONObject(json)

    val common: List<ModelFile> = root.getJSONArray("common").let { a -> List(a.length()) { file(a.getJSONObject(it)) } }
    val packs: List<LanguagePack> = root.getJSONArray("packs").let { a ->
        List(a.length()) {
            val pack = a.getJSONObject(it)
            val languages = pack.getJSONArray("languages")
            LanguagePack(
                pack.getString("id"),
                List(languages.length()) { i -> languages.getString(i) },
                file(pack.getJSONObject("file")),
            )
        }
    }

    fun pack(id: String) = packs.first { it.id == id }

    private fun file(o: JSONObject) =
        ModelFile(o.getString("name"), o.getString("url"), o.getLong("size"), o.getString("sha256"))
}

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val fraction: Float) : ModelState
    data object Verifying : ModelState
    data object Ready : ModelState
    data class Failed(val reason: DownloadException.Reason) : ModelState
}

class ModelStore(context: Context) {
    val catalog = ModelCatalog(context.assets.open("catalog.json").use { it.readBytes().decodeToString() })
    val directory = File(context.filesDir, "models")
    val downloader = Downloader(directory)
    val leases = Leases()

    private val work by lazy { WorkManager.getInstance(context) }
    private val revision = MutableStateFlow(0)

    fun files(packId: String) = catalog.common + catalog.pack(packId).file

    fun file(name: String) = File(directory, name)

    fun size(packId: String) = files(packId).sumOf { it.size }

    fun isReady(packId: String) = files(packId).all(downloader::isInstalled)

    /** Several packs can know the same language; one that is already downloaded wins. */
    fun packFor(language: String): LanguagePack? =
        catalog.packs.filter { language in it.languages }.let { packs -> packs.firstOrNull { isReady(it.id) } ?: packs.firstOrNull() }

    /** Languages that can be recorded right now. */
    fun readyLanguages(): List<String> = catalog.packs.filter { isReady(it.id) }.flatMap { it.languages }.distinct()

    val languages: Flow<List<String>> by lazy {
        combine(catalog.packs.map { state(it.id) }) { readyLanguages() }.distinctUntilChanged()
    }

    fun state(packId: String): Flow<ModelState> =
        combine(work.getWorkInfosForUniqueWorkFlow(workName(packId)), revision) { infos, _ ->
            val info = infos.firstOrNull()
            when {
                isReady(packId) -> ModelState.Ready
                info == null -> ModelState.Missing
                info.state == WorkInfo.State.RUNNING -> {
                    val done = info.progress.getLong(DownloadWorker.DONE, 0)
                    val total = size(packId)
                    if (done >= total) ModelState.Verifying else ModelState.Downloading(done.toFloat() / total)
                }
                info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED -> ModelState.Downloading(0f)
                info.state == WorkInfo.State.FAILED -> ModelState.Failed(
                    DownloadException.Reason.valueOf(
                        info.outputData.getString(DownloadWorker.REASON) ?: DownloadException.Reason.NETWORK.name,
                    ),
                )
                else -> ModelState.Missing
            }
        }.distinctUntilChanged()

    fun install(packId: String) {
        val network = if (size(packId) > WIFI_ONLY_ABOVE) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.PACK to packId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .build()
        work.enqueueUniqueWork(workName(packId), ExistingWorkPolicy.REPLACE, request)
    }

    /** Returns false when the pack is being used and was therefore kept. */
    fun remove(packId: String): Boolean {
        work.cancelUniqueWork(workName(packId))
        return leases.removeIfUnused(packId) {
            downloader.delete(catalog.pack(packId).file)
            revision.value++
        }
    }

    private fun workName(packId: String) = "download-$packId"

    private companion object {
        const val WIFI_ONLY_ABOVE = 100L * 1024 * 1024
    }
}
