package dev.personalai.agent.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelFileInspectorTest {
    private val inspector = ModelFileInspector()
    private fun bytes(vararg b: Int) = b.map { it.toByte() }.toByteArray().inputStream()

    @Test fun `accepts gguf with magic`() {
        val r = inspector.inspect("qwen2.5-3b-instruct-q4_k_m.gguf", bytes(0x47, 0x47, 0x55, 0x46, 3, 0, 0, 0))
        assertEquals(ModelFileInspector.Result.Accepted(ModelFormat.GGUF, true), r)
    }

    @Test fun `rejects gguf without magic`() {
        assertTrue(inspector.inspect("fake.gguf", bytes(1, 2, 3, 4, 5)) is ModelFileInspector.Result.Rejected)
    }

    @Test fun `accepts task bundles that are zips`() {
        assertEquals(
            ModelFileInspector.Result.Accepted(ModelFormat.MEDIAPIPE_TASK, true),
            inspector.inspect("gemma.task", bytes(0x50, 0x4B, 3, 4, 0, 0)),
        )
    }

    @Test fun `litertlm is accepted but marked unverified`() {
        assertEquals(
            ModelFileInspector.Result.Accepted(ModelFormat.LITERT_LM, false),
            inspector.inspect("m.litertlm", bytes(1, 2, 3, 4, 5)),
        )
    }

    @Test fun `rejects other extensions and tiny files`() {
        assertTrue(inspector.inspect("model.bin", bytes(0x47, 0x47, 0x55, 0x46)) is ModelFileInspector.Result.Rejected)
        assertTrue(inspector.inspect("m.gguf", bytes(0x47)) is ModelFileInspector.Result.Rejected)
    }
}
