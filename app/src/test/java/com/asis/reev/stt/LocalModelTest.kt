package com.asis.reev.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelTest {
    private val sha = Regex("[0-9a-f]{64}")

    @Test fun everyDownloadIsPinned() = LocalModel.entries.forEach { m ->
        assertTrue(m.id, Regex("[0-9a-f]{40}").matches(m.revision))
        m.files.forEach { f ->
            assertTrue(f.name, sha.matches(f.sha256) && sha.matches(f.downloadSha256) && f.size > 0 && f.downloadSize in 1..f.size)
            assertTrue("${f.name} must stay inside the model folder", '/' !in f.name)
        }
    }

    @Test fun idsAndLanguagesAreUnique() {
        assertEquals(LocalModel.entries.size, LocalModel.entries.map { it.id }.toSet().size)
        LocalModel.entries.forEach { m -> assertEquals(m.langs.size, m.langs.map { it.code }.toSet().size) }
    }

    /** LocalTiny loads files[0] as the model and files[1] as the speech detector. */
    @Test fun languagePacksListModelThenDetector() = LocalModel.entries.filter { it.langs.isNotEmpty() }.forEach {
        assertEquals(2, it.files.size)
        assertTrue(it.files[0].name.endsWith(".tzf") && it.files[1].name == "silero_vad.onnx")
    }

    @Test fun unknownModelFallsBackToTheDefault() { assertEquals(LocalModel.ULTRA, LocalModel.from("gone")) }
}
