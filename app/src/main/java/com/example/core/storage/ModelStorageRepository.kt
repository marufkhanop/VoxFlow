package com.example.core.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream

sealed class ImportResult {
    data class Success(val record: ModelRecordEntity) : ImportResult()
    data class Duplicate(val existing: ModelRecordEntity) : ImportResult()
    data class Failure(val message: String) : ImportResult()
}

class ModelStorageRepository(
    private val context: Context,
    private val modelDao: ModelDao,
) {
    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val depsDir = File(context.filesDir, "dependencies").apply { mkdirs() }

    val models: Flow<List<ModelRecordEntity>> = modelDao.observeAll()

    suspend fun getActiveSpeechModel(): ModelRecordEntity? =
        modelDao.getActiveByType(ModelFileType.SPEECH_MODEL.name)

    suspend fun getActiveVadModel(): ModelRecordEntity? =
        modelDao.getActiveByType(ModelFileType.VAD_MODEL.name)

    suspend fun importFromUri(uri: Uri, expectedCategory: ModelFileType? = null): ImportResult =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val originalName = queryDisplayName(uri) ?: "imported_file"
            val lower = originalName.lowercase(Locale.ROOT)
            val inferredType = ModelValidator.classifyByName(originalName)

            val lowerNoGz = lower.removeSuffix(".gz")
            if (expectedCategory == ModelFileType.SPEECH_MODEL && inferredType != ModelFileType.SPEECH_MODEL) {
                return@withContext ImportResult.Failure(
                    "\"$originalName\" is not a .tzf or .tzf.gz speech model. Import dependencies separately.",
                )
            }
            if (expectedCategory == ModelFileType.VAD_MODEL &&
                !lowerNoGz.endsWith(".onnx") &&
                !lowerNoGz.endsWith(".bin") &&
                !lowerNoGz.endsWith(".tpar")
            ) {
                return@withContext ImportResult.Failure(
                    "\"$originalName\" is not a compatible .onnx(.gz) VAD model or .bin(.gz)/.tpar dependency.",
                )
            }

            // Copy to temporary file first while checking free storage.
            val usableBytes = context.filesDir.usableSpace
            if (usableBytes < 2L * 1024L * 1024L) {
                return@withContext ImportResult.Failure("Insufficient device storage to import this file.")
            }

            val safeName = sanitizeFileName(originalName)
            val tempFile = File(context.cacheDir, "import_${System.currentTimeMillis()}_$safeName")

            try {
                val inputStream = resolver.openInputStream(uri)
                    ?: return@withContext ImportResult.Failure("Could not open the selected document.")

                inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }

                // Safely decompress any gzipped TinyASR file (.tzf.gz, .onnx.gz, .bin.gz, .tpar.gz) so native loader reads directly.
                val preparedFile: File
                val finalFileName: String
                if (lower.endsWith(".gz") && ModelValidator.isGzipFile(tempFile)) {
                    val decompressedName = sanitizeFileName(originalName.replace(Regex("\\.gz$", RegexOption.IGNORE_CASE), ""))
                    val decompressed = File(context.cacheDir, "decomp_${System.currentTimeMillis()}_$decompressedName")
                    decompressGzipSafely(tempFile, decompressed, maxOutputBytes = 512L * 1024L * 1024L)
                    tempFile.delete()
                    preparedFile = decompressed
                    finalFileName = decompressedName
                } else {
                    preparedFile = tempFile
                    finalFileName = safeName
                }

                val checksum = computeSha256(preparedFile)
                val existing = modelDao.findByChecksum(checksum)
                if (existing != null) {
                    preparedFile.delete()
                    return@withContext ImportResult.Duplicate(existing)
                }

                val validation = ModelValidator.validate(preparedFile, finalFileName)
                val targetDir = if (validation.modelType == ModelFileType.SPEECH_MODEL) modelsDir else depsDir
                val uniqueTarget = uniqueFile(targetDir, finalFileName)

                if (!preparedFile.renameTo(uniqueTarget)) {
                    preparedFile.copyTo(uniqueTarget, overwrite = true)
                    preparedFile.delete()
                }

                val record = ModelRecordEntity(
                    fileName = uniqueTarget.name,
                    displayName = validation.displayName,
                    modelType = validation.modelType.name,
                    language = validation.language,
                    formatVersion = validation.formatVersion,
                    sizeBytes = uniqueTarget.length(),
                    importDateMs = System.currentTimeMillis(),
                    sha256Checksum = checksum,
                    compatibilityStatus = validation.status.name,
                    validationDetails = validation.details,
                    localFilePath = uniqueTarget.absolutePath,
                    isActive = false,
                )

                val id = modelDao.insert(record)
                ImportResult.Success(record.copy(id = id))
            } catch (e: Exception) {
                tempFile.delete()
                ImportResult.Failure(e.message ?: "Failed to import file.")
            }
        }

    suspend fun activateModel(record: ModelRecordEntity): Result<ModelRecordEntity> =
        withContext(Dispatchers.IO) {
            val file = File(record.localFilePath)
            if (!file.exists()) {
                return@withContext Result.failure(IllegalStateException("File no longer exists on disk."))
            }
            if (record.parsedCompatibility == CompatibilityStatus.INCOMPATIBLE) {
                return@withContext Result.failure(
                    IllegalStateException("Cannot activate an incompatible file: ${record.validationDetails}"),
                )
            }
            modelDao.deactivateAllOfType(record.modelType)
            modelDao.activateById(record.id)
            Result.success(record.copy(isActive = true))
        }

    suspend fun deactivateModel(record: ModelRecordEntity) = withContext(Dispatchers.IO) {
        modelDao.deactivateById(record.id)
    }

    suspend fun deleteModel(record: ModelRecordEntity, isInferenceRunning: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (record.isActive && isInferenceRunning) {
                return@withContext Result.failure(
                    IllegalStateException("Cannot delete an active model while speech recognition is running."),
                )
            }
            val file = File(record.localFilePath)
            if (file.exists()) {
                file.delete()
            }
            modelDao.deleteById(record.id)
            Result.success(Unit)
        }

    suspend fun replaceModel(existing: ModelRecordEntity, newUri: Uri): ImportResult =
        withContext(Dispatchers.IO) {
            val wasActive = existing.isActive
            val result = importFromUri(newUri, existing.parsedType)
            if (result is ImportResult.Success) {
                val oldFile = File(existing.localFilePath)
                if (oldFile.exists()) oldFile.delete()
                modelDao.deleteById(existing.id)
                if (wasActive && result.record.parsedCompatibility != CompatibilityStatus.INCOMPATIBLE) {
                    modelDao.deactivateAllOfType(result.record.modelType)
                    modelDao.activateById(result.record.id)
                    return@withContext ImportResult.Success(result.record.copy(isActive = true))
                }
            }
            result
        }

    private fun decompressGzipSafely(source: File, target: File, maxOutputBytes: Long) {
        GZIPInputStream(FileInputStream(source)).use { gz ->
            FileOutputStream(target).use { out ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = gz.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxOutputBytes) {
                        target.delete()
                        throw IllegalStateException("Compressed model exceeds maximum safe size (512 MB).")
                    }
                    out.write(buffer, 0, read)
                }
                out.flush()
            }
        }
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('_')
        return cleaned.ifBlank { "model_${System.currentTimeMillis()}" }
    }

    private fun uniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val stem = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            val nextName = if (ext.isNotEmpty()) "${stem}_$index.$ext" else "${stem}_$index"
            candidate = File(dir, nextName)
            index++
        }
        return candidate
    }
}
