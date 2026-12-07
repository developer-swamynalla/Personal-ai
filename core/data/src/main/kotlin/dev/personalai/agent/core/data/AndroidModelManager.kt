package dev.personalai.agent.core.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.personalai.agent.core.ai.ModelDescriptor
import dev.personalai.agent.core.ai.ModelFileInspector
import dev.personalai.agent.core.ai.ModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Progress of a model import, for the Settings screen. */
sealed interface ImportState {
    data object Idle : ImportState
    data class Copying(val fileName: String, val copiedBytes: Long, val totalBytes: Long?) : ImportState
    data class Failed(val reason: String) : ImportState
    data class Imported(val model: ModelDescriptor) : ImportState
}

/**
 * Stores model files in app-private storage (filesDir/models). Import goes through the Storage
 * Access Framework: the user picks a file they already have; the app never downloads anything.
 */
@Singleton
class AndroidModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val inspector: ModelFileInspector,
) : ModelManager {

    private val modelsDir: File get() = File(context.filesDir, "models").apply { mkdirs() }
    private val activeFile: File get() = File(modelsDir, ".active")

    private val _installed = MutableStateFlow<List<ModelDescriptor>>(emptyList())
    override val installedModels: StateFlow<List<ModelDescriptor>> = _installed.asStateFlow()

    private val _activeId = MutableStateFlow<String?>(null)
    override val activeModelId: StateFlow<String?> = _activeId.asStateFlow()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    override suspend fun refresh() = withContext(Dispatchers.IO) {
        val models = modelsDir.listFiles().orEmpty()
            .filter { it.isFile && !it.name.startsWith(".") }
            .mapNotNull { describe(it) }
            .sortedBy { it.displayName.lowercase() }
        _installed.value = models
        val active = activeFile.takeIf { it.exists() }?.readText()?.trim()
        _activeId.value = active?.takeIf { id -> models.any { it.id == id } }
            ?: models.singleOrNull()?.id
    }

    override suspend fun setActive(modelId: String?) = withContext(Dispatchers.IO) {
        if (modelId == null) activeFile.delete() else activeFile.writeText(modelId)
        _activeId.value = modelId
    }

    override suspend fun delete(modelId: String) = withContext(Dispatchers.IO) {
        _installed.value.firstOrNull { it.id == modelId }?.let { File(it.absolutePath).delete() }
        if (_activeId.value == modelId) setActive(null)
        refresh()
    }

    /** Deletes every model file. Used by "Delete all local data". */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        modelsDir.deleteRecursively()
        _activeId.value = null
        refresh()
    }

    override fun storageUsedBytes(): Long = modelsDir.listFiles().orEmpty().sumOf { it.length() }

    override fun storageFreeBytes(): Long = StatFs(context.filesDir.absolutePath).availableBytes

    /** Copies a user-selected model file into private storage after validating its header. */
    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name = "model"
        var size: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")

        val verdict = resolver.openInputStream(uri)?.use { inspector.inspect(safeName, it) }
        when (verdict) {
            null -> { _importState.value = ImportState.Failed("The file could not be opened."); return@withContext }
            is ModelFileInspector.Result.Rejected -> { _importState.value = ImportState.Failed(verdict.reason); return@withContext }
            is ModelFileInspector.Result.Accepted -> Unit
        }
        if (size != null && size!! > storageFreeBytes() - FREE_SPACE_MARGIN) {
            _importState.value = ImportState.Failed("Not enough free storage for this model.")
            return@withContext
        }

        val target = File(modelsDir, safeName)
        val temp = File(modelsDir, ".$safeName.part")
        try {
            resolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 20)
                    var copied = 0L
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        copied += n
                        _importState.value = ImportState.Copying(safeName, copied, size)
                    }
                }
            } ?: error("The file could not be opened.")
            if (!temp.renameTo(target)) error("Could not save the model file.")
            refresh()
            val model = _installed.value.first { it.fileName == safeName }
            if (_activeId.value == null) setActive(model.id)
            _importState.value = ImportState.Imported(model)
        } catch (e: Exception) {
            temp.delete()
            _importState.value = ImportState.Failed(e.message ?: "Import failed.")
            if (e is kotlinx.coroutines.CancellationException) throw e
        }
    }

    fun clearImportState() {
        _importState.value = ImportState.Idle
    }

    private fun describe(file: File): ModelDescriptor? {
        val result = FileInputStream(file).use { inspector.inspect(file.name, it) }
        val accepted = result as? ModelFileInspector.Result.Accepted ?: return null
        return ModelDescriptor(
            id = file.name,
            displayName = file.nameWithoutExtension,
            fileName = file.name,
            absolutePath = file.absolutePath,
            format = accepted.format,
            sizeBytes = file.length(),
            headerVerified = accepted.headerVerified,
        )
    }

    private companion object {
        const val FREE_SPACE_MARGIN = 200L * 1024 * 1024
    }
}
