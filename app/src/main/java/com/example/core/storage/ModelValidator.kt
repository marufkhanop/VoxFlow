package com.example.core.storage

import java.io.File
import java.io.FileInputStream
import java.util.Locale

data class ValidationResult(
    val modelType: ModelFileType,
    val displayName: String,
    val language: String,
    val formatVersion: String,
    val status: CompatibilityStatus,
    val details: String,
)

object ModelValidator {
    private const val MIN_REASONABLE_TZF_BYTES = 1024L * 512L // 512 KB
    private const val MIN_REASONABLE_ONNX_BYTES = 1024L * 16L // 16 KB

    private val KNOWN_LANGUAGES = linkedMapOf(
        "en" to "English",
        "es" to "Spanish",
        "fr" to "French",
        "de" to "German",
        "it" to "Italian",
        "pt" to "Portuguese",
        "ru" to "Russian",
        "uk" to "Ukrainian",
        "pl" to "Polish",
        "nl" to "Dutch",
        "tr" to "Turkish",
        "ar" to "Arabic",
        "hi" to "Hindi",
        "bn" to "Bengali",
        "bangla" to "Bengali",
        "bengali" to "Bengali",
        "gu" to "Gujarati",
        "pa" to "Punjabi",
        "si" to "Sinhala",
        "or" to "Odia",
        "as" to "Assamese",
        "mr" to "Marathi",
        "ur" to "Urdu",
        "ta" to "Tamil",
        "te" to "Telugu",
        "kn" to "Kannada",
        "ml" to "Malayalam",
        "zh" to "Chinese",
        "yue" to "Cantonese",
        "ja" to "Japanese",
        "ko" to "Korean",
        "vi" to "Vietnamese",
        "th" to "Thai",
        "lo" to "Lao",
        "my" to "Burmese",
        "km" to "Khmer",
        "id" to "Indonesian",
        "ms" to "Malay",
        "fa" to "Persian",
        "he" to "Hebrew",
        "am" to "Amharic",
        "ku" to "Kurdish",
        "sv" to "Swedish",
        "da" to "Danish",
        "fi" to "Finnish",
        "no" to "Norwegian",
        "is" to "Icelandic",
        "af" to "Afrikaans",
        "cs" to "Czech",
        "sk" to "Slovak",
        "ro" to "Romanian",
        "sq" to "Albanian",
        "hu" to "Hungarian",
        "et" to "Estonian",
        "el" to "Greek",
        "bg" to "Bulgarian",
        "sr" to "Serbian",
        "hr" to "Croatian",
        "bs" to "Bosnian",
        "sl" to "Slovenian",
        "mk" to "Macedonian",
        "be" to "Belarusian",
        "lt" to "Lithuanian",
        "lv" to "Latvian",
        "az" to "Azerbaijani",
        "uz" to "Uzbek",
        "kk" to "Kazakh",
        "ky" to "Kyrgyz",
        "tg" to "Tajik",
        "tk" to "Turkmen",
        "mn" to "Mongolian",
        "tt" to "Tatar",
        "ba" to "Bashkir",
        "ka" to "Georgian",
        "hy" to "Armenian",
        "multi" to "Multilingual",
        "universal" to "Multilingual",
    )

    fun isGzipFile(file: File): Boolean {
        if (!file.exists() || file.length() < 2) return false
        return FileInputStream(file).use { input ->
            val b0 = input.read()
            val b1 = input.read()
            b0 == 0x1F && b1 == 0x8B
        }
    }

    fun classifyByName(fileName: String): ModelFileType {
        val lower = fileName.lowercase(Locale.ROOT).removeSuffix(".gz")
        return when {
            lower.endsWith(".tzf") -> ModelFileType.SPEECH_MODEL
            lower.contains("silero") && lower.endsWith(".onnx") -> ModelFileType.VAD_MODEL
            lower.contains("vad") && lower.endsWith(".onnx") -> ModelFileType.VAD_MODEL
            lower.endsWith(".onnx") || lower.endsWith(".bin") || lower.endsWith(".tpar") -> ModelFileType.RUNTIME_DEPENDENCY
            else -> ModelFileType.RUNTIME_DEPENDENCY
        }
    }

    fun validate(file: File, originalFileName: String): ValidationResult {
        val lower = originalFileName.lowercase(Locale.ROOT)
        val size = file.length()
        val type = classifyByName(originalFileName)

        if (!file.exists() || size == 0L) {
            return ValidationResult(
                modelType = type,
                displayName = cleanDisplayName(originalFileName),
                language = "Unknown",
                formatVersion = "Empty",
                status = CompatibilityStatus.INCOMPATIBLE,
                details = "The selected file is empty (0 bytes).",
            )
        }

        val header = ByteArray(minOf(64L, size).toInt())
        FileInputStream(file).use { input ->
            input.read(header)
        }

        val baseLower = lower.removeSuffix(".gz")
        return when {
            baseLower.endsWith(".tzf") -> validateTzf(header, size, originalFileName)
            baseLower.endsWith(".onnx") -> validateOnnx(header, size, originalFileName, type)
            baseLower.endsWith(".bin") || baseLower.endsWith(".tpar") -> validateBinaryDependency(header, size, originalFileName)
            else -> ValidationResult(
                modelType = ModelFileType.RUNTIME_DEPENDENCY,
                displayName = cleanDisplayName(originalFileName),
                language = "Not applicable",
                formatVersion = "Unrecognized",
                status = CompatibilityStatus.INCOMPATIBLE,
                details = "Unsupported extension. Expected a TinyASR .tzf/.tzf.gz model, silero_vad.onnx(.gz), or tinylid.bin(.gz).",
            )
        }
    }

    private fun validateTzf(header: ByteArray, size: Long, fileName: String): ValidationResult {
        val display = cleanDisplayName(fileName)
        val language = detectLanguageFromName(fileName)

        // Reject common accidental non-model files (HTML, JSON, ZIP, PDF, ELF)
        if (looksLikeWebOrArchiveError(header)) {
            return ValidationResult(
                modelType = ModelFileType.SPEECH_MODEL,
                displayName = display,
                language = language,
                formatVersion = "Invalid",
                status = CompatibilityStatus.INCOMPATIBLE,
                details = "Header does not match a TinyASR Zipformer (.tzf) binary (looks like text, HTML, ZIP, PDF, or executable).",
            )
        }

        val hasTzfMagic = header.size >= 4 &&
            header[0] == 'T'.code.toByte() &&
            header[1] == 'Z'.code.toByte() &&
            header[2] == 'F'.code.toByte()

        if (hasTzfMagic) {
            val magicTag = buildString {
                for (i in 0 until minOf(8, header.size)) {
                    val c = header[i].toInt() and 0xFF
                    if (c in 0x20..0x7E) append(c.toChar()) else break
                }
            }.ifBlank { "TZF" }

            return if (size >= MIN_REASONABLE_TZF_BYTES) {
                ValidationResult(
                    modelType = ModelFileType.SPEECH_MODEL,
                    displayName = display,
                    language = language,
                    formatVersion = magicTag,
                    status = CompatibilityStatus.COMPATIBLE,
                    details = "Valid TinyASR $magicTag pack (Zipformer & Zapformer supported by TinyASR v10).",
                )
            } else {
                ValidationResult(
                    modelType = ModelFileType.SPEECH_MODEL,
                    displayName = display,
                    language = language,
                    formatVersion = magicTag,
                    status = CompatibilityStatus.WARNING,
                    details = "Valid header ($magicTag), but file is unusually small ($size bytes). Verify the download completed.",
                )
            }
        }

        // Some upstream revisions may use alternate container magic or still be compressed.
        return if (header.size >= 2 && header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte()) {
            ValidationResult(
                modelType = ModelFileType.SPEECH_MODEL,
                displayName = display,
                language = language,
                formatVersion = "GZIP (.tzf.gz)",
                status = CompatibilityStatus.WARNING,
                details = "Compressed .tzf.gz archive detected. Decompress to .tzf before native loading.",
            )
        } else {
            ValidationResult(
                modelType = ModelFileType.SPEECH_MODEL,
                displayName = display,
                language = language,
                formatVersion = "Unknown header",
                status = CompatibilityStatus.INCOMPATIBLE,
                details = "Missing expected TZF magic header (expected 'TZF*' bytes at offset 0). File may be corrupted or an incompatible format.",
            )
        }
    }

    private fun validateOnnx(
        header: ByteArray,
        size: Long,
        fileName: String,
        type: ModelFileType,
    ): ValidationResult {
        val display = cleanDisplayName(fileName)
        if (looksLikeWebOrArchiveError(header)) {
            return ValidationResult(
                modelType = type,
                displayName = display,
                language = "N/A",
                formatVersion = "Invalid",
                status = CompatibilityStatus.INCOMPATIBLE,
                details = "File does not look like a binary ONNX protobuf (found text, HTML, ZIP, PDF, or executable header).",
            )
        }

        // Basic protobuf wire-type check on the first byte of an ONNX ModelProto (field 1 ir_version varint = 0x08).
        val firstByte = header.firstOrNull()?.toInt()?.and(0xFF) ?: -1
        val wireType = firstByte and 0x07
        val fieldNumber = firstByte ushr 3
        val looksLikeOnnxProto = firstByte == 0x08 || (wireType in setOf(0, 2) && fieldNumber in 1..16)

        if (!looksLikeOnnxProto) {
            return ValidationResult(
                modelType = type,
                displayName = display,
                language = "N/A",
                formatVersion = "Invalid ONNX",
                status = CompatibilityStatus.INCOMPATIBLE,
                details = "Header does not start with a valid ONNX protobuf ModelProto field.",
            )
        }

        val isSilero = fileName.lowercase(Locale.ROOT).contains("silero")
        return when {
            size < MIN_REASONABLE_ONNX_BYTES -> ValidationResult(
                modelType = type,
                displayName = display,
                language = "N/A",
                formatVersion = "ONNX",
                status = CompatibilityStatus.WARNING,
                details = "Valid protobuf header, but file size is unexpectedly small for silero_vad.onnx.",
            )
            isSilero -> ValidationResult(
                modelType = ModelFileType.VAD_MODEL,
                displayName = display,
                language = "Language-agnostic",
                formatVersion = "ONNX Proto",
                status = CompatibilityStatus.COMPATIBLE,
                details = "Silero VAD ONNX validated (v5 and v6 supported by TinyASR v10).",
            )
            else -> ValidationResult(
                modelType = type,
                displayName = display,
                language = "N/A",
                formatVersion = "ONNX Proto",
                status = CompatibilityStatus.WARNING,
                details = "ONNX protobuf header looks valid, though filename does not match silero_vad.onnx.",
            )
        }
    }

    private fun validateBinaryDependency(header: ByteArray, size: Long, fileName: String): ValidationResult {
        val display = cleanDisplayName(fileName)
        val lower = fileName.lowercase(Locale.ROOT)
        if (looksLikeWebOrArchiveError(header) || size < 1024L) {
            return ValidationResult(
                modelType = ModelFileType.RUNTIME_DEPENDENCY,
                displayName = display,
                language = "N/A",
                formatVersion = "Invalid",
                status = CompatibilityStatus.INCOMPATIBLE,
                details = "File appears invalid or too small to be a TinyASR runtime dependency.",
            )
        }
        return if (lower.contains("tinylid")) {
            ValidationResult(
                modelType = ModelFileType.RUNTIME_DEPENDENCY,
                displayName = display,
                language = "Multilingual LID",
                formatVersion = "TinyLID BIN",
                status = CompatibilityStatus.COMPATIBLE,
                details = "TinyLID language-identification package registered for native TinyASR.",
            )
        } else {
            ValidationResult(
                modelType = ModelFileType.RUNTIME_DEPENDENCY,
                displayName = display,
                language = "N/A",
                formatVersion = "Binary",
                status = CompatibilityStatus.WARNING,
                details = "Binary file stored as runtime dependency. Compatibility can only be fully verified by the native engine.",
            )
        }
    }

    private fun looksLikeWebOrArchiveError(header: ByteArray): Boolean {
        if (header.isEmpty()) return true
        val ascii = String(header, 0, minOf(16, header.size), Charsets.ISO_8859_1).lowercase(Locale.ROOT)
        if (ascii.startsWith("<!doctype") || ascii.startsWith("<html") || ascii.startsWith("<?xml") || ascii.startsWith("{")) {
            return true
        }
        if (header.size >= 4) {
            // ZIP: PK\x03\x04
            if (header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() && header[2] == 0x03.toByte()) return true
            // PDF: %PDF
            if (ascii.startsWith("%pdf")) return true
            // ELF executable: \x7FELF
            if (header[0] == 0x7F.toByte() && header[1] == 'E'.code.toByte() && header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte()) return true
        }
        return false
    }

    fun detectLanguageFromName(fileName: String): String {
        val base = fileName.lowercase(Locale.ROOT)
            .removeSuffix(".gz")
            .removeSuffix(".tzf")
            .removePrefix("tinyasr")
            .removePrefix("zipformer")
        val tokens = base.split('_', '-', '.', ' ').filter { it.isNotBlank() }
        val matched = tokens.mapNotNull { KNOWN_LANGUAGES[it] }.distinct()
        return if (matched.isEmpty()) {
            "Unspecified (inspect metadata)"
        } else {
            matched.joinToString(", ")
        }
    }

    fun cleanDisplayName(fileName: String): String {
        return fileName
            .removeSuffix(".gz")
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            .ifBlank { fileName }
    }
}
