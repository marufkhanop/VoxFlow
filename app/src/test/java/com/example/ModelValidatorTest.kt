package com.example

import com.example.core.common.Formatters
import com.example.core.storage.CompatibilityStatus
import com.example.core.storage.ModelFileType
import com.example.core.storage.ModelValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileOutputStream

class ModelValidatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun classifiesFilesProperly() {
        assertEquals(ModelFileType.SPEECH_MODEL, ModelValidator.classifyByName("tinyasr_en_v7.tzf"))
        assertEquals(ModelFileType.SPEECH_MODEL, ModelValidator.classifyByName("es.tzf.gz"))
        assertEquals(ModelFileType.SPEECH_MODEL, ModelValidator.classifyByName("bn.tzf.gz"))
        assertEquals(ModelFileType.SPEECH_MODEL, ModelValidator.classifyByName("gu-bn-pa-si-or-as.tzf.gz"))
        assertEquals(ModelFileType.VAD_MODEL, ModelValidator.classifyByName("silero_vad.onnx"))
        assertEquals(ModelFileType.VAD_MODEL, ModelValidator.classifyByName("silero_vad.onnx.gz"))
        assertEquals(ModelFileType.RUNTIME_DEPENDENCY, ModelValidator.classifyByName("tinylid.bin"))
        assertEquals(ModelFileType.RUNTIME_DEPENDENCY, ModelValidator.classifyByName("punct.tpar"))
    }

    @Test
    fun detectsLanguageFromFileName() {
        assertEquals("English", ModelValidator.detectLanguageFromName("tinyasr_en_int4.tzf"))
        assertEquals("Spanish", ModelValidator.detectLanguageFromName("zipformer-es.tzf.gz"))
        assertEquals("Japanese", ModelValidator.detectLanguageFromName("ja.tzf"))
        assertEquals("Bengali", ModelValidator.detectLanguageFromName("bn.tzf"))
        assertEquals("Bengali", ModelValidator.detectLanguageFromName("bn.tzf.gz"))
        assertEquals("Arabic", ModelValidator.detectLanguageFromName("ar.tzf.gz"))
        assertTrue(ModelValidator.detectLanguageFromName("gu-bn-pa-si-or-as.tzf.gz").contains("Bengali"))
    }

    @Test
    fun rejectsEmptyFile() {
        val file = tempFolder.newFile("empty.tzf")
        val result = ModelValidator.validate(file, "empty.tzf")
        assertEquals(CompatibilityStatus.INCOMPATIBLE, result.status)
    }

    @Test
    fun rejectsHtmlMasqueradingAsTzf() {
        val file = tempFolder.newFile("fake.tzf")
        file.writeText("<!DOCTYPE html><html><body>404 Not Found</body></html>")
        val result = ModelValidator.validate(file, "fake.tzf")
        assertEquals(CompatibilityStatus.INCOMPATIBLE, result.status)
    }

    @Test
    fun acceptsValidTzfMagicAndSize() {
        val file = tempFolder.newFile("tinyasr_en.tzf")
        FileOutputStream(file).use { out ->
            out.write("TZF7\u0000\u0001\u0002\u0003".toByteArray(Charsets.ISO_8859_1))
            out.write(ByteArray(600 * 1024))
        }
        val result = ModelValidator.validate(file, "tinyasr_en.tzf")
        assertEquals(CompatibilityStatus.COMPATIBLE, result.status)
        assertEquals("TZF7", result.formatVersion)
        assertEquals("English", result.language)
    }

    @Test
    fun acceptsValidSileroOnnxHeader() {
        val file = tempFolder.newFile("silero_vad.onnx")
        FileOutputStream(file).use { out ->
            out.write(byteArrayOf(0x08, 0x07, 0x12, 0x07))
            out.write(ByteArray(24 * 1024))
        }
        val result = ModelValidator.validate(file, "silero_vad.onnx")
        assertEquals(ModelFileType.VAD_MODEL, result.modelType)
        assertEquals(CompatibilityStatus.COMPATIBLE, result.status)
    }

    @Test
    fun formatsBytesAndChecksumCleanly() {
        assertEquals("512 B", Formatters.formatBytes(512L))
        assertTrue(Formatters.formatBytes(34L * 1024L * 1024L).contains("MB"))
        assertEquals("01234567…89abcdef", Formatters.shortChecksum("01234567aaaabbbbcccc89abcdef"))
    }
}
