package dev.personalai.agent.core.memory

import dev.personalai.agent.core.model.Clock
import dev.personalai.agent.core.security.SensitiveDataFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Software key for tests; Android uses the Keystore instead. */
class TestKeyProvider : ConversationKeyProvider {
    var key: SecretKey? = null
    var deletes = 0
    override fun getOrCreateKey(): SecretKey =
        key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
    override fun deleteKey() { key = null; deletes++ }
}

class EncryptedConversationStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val clock = Clock { 1_000L }

    private fun messages() = listOf(
        ConversationMessage(1, Author.USER, "Open WhatsApp and message Rahul", 10),
        ConversationMessage(2, Author.AGENT, "Which Rahul do you mean?", 20),
    )

    @Test fun roundTripRestoresMessages() {
        val keys = TestKeyProvider()
        val store = EncryptedConversationStore(tmp.root.resolve("c.bin"), keys)
        store.save(messages())
        val loaded = store.load() as ConversationStore.LoadResult.Loaded
        assertEquals(messages().map { it.author to it.text }, loaded.messages.map { it.author to it.text })
    }

    @Test fun fileDoesNotContainPlaintext() {
        val file = tmp.root.resolve("c.bin")
        EncryptedConversationStore(file, TestKeyProvider()).save(messages())
        val raw = file.readBytes().decodeToString()
        assertFalse(raw.contains("WhatsApp"))
        assertFalse(raw.contains("Rahul"))
    }

    @Test fun eachSaveUsesAFreshIv() {
        val file = tmp.root.resolve("c.bin")
        val store = EncryptedConversationStore(file, TestKeyProvider())
        store.save(messages()); val first = file.readBytes()
        store.save(messages()); val second = file.readBytes()
        assertFalse(first.contentEquals(second))
    }

    @Test fun tamperedFileIsUnreadable() {
        val file = tmp.root.resolve("c.bin")
        val store = EncryptedConversationStore(file, TestKeyProvider())
        store.save(messages())
        val bytes = file.readBytes()
        bytes[bytes.size - 5] = (bytes[bytes.size - 5].toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertTrue(store.load() is ConversationStore.LoadResult.Unreadable)
    }

    @Test fun lostKeyMakesFileUnreadable() {
        val file = tmp.root.resolve("c.bin")
        val keys = TestKeyProvider()
        EncryptedConversationStore(file, keys).save(messages())
        keys.key = null // e.g. Keystore key invalidated
        assertTrue(EncryptedConversationStore(file, keys).load() is ConversationStore.LoadResult.Unreadable)
    }

    @Test fun garbageFileIsUnreadable() {
        val file = tmp.root.resolve("c.bin")
        file.writeText("not a conversation")
        assertTrue(EncryptedConversationStore(file, TestKeyProvider()).load() is ConversationStore.LoadResult.Unreadable)
    }

    @Test fun deleteRemovesFileAndKey() {
        val file = tmp.root.resolve("c.bin")
        val keys = TestKeyProvider()
        val store = EncryptedConversationStore(file, keys)
        store.save(messages())
        store.delete()
        assertFalse(file.exists())
        assertEquals(1, keys.deletes)
        assertEquals(ConversationStore.LoadResult.Empty, store.load())
    }
}

class ConversationPersistenceTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Fixture(root: java.io.File, dispatcher: kotlinx.coroutines.CoroutineDispatcher) {
        val keys = TestKeyProvider()
        val file = root.resolve("conversation.bin")
        val store = EncryptedConversationStore(file, keys)
        val memory = ConversationMemory(Clock { 5L })
        val persistence = ConversationPersistence(memory, store, SensitiveDataFilter(), dispatcher)
    }

    @Test fun offByDefaultWritesNothing() = runTest {
        val f = Fixture(tmp.root, StandardTestDispatcher(testScheduler))
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        f.persistence.start(scope, MutableStateFlow(false))
        f.memory.add(Author.USER, "hello")
        advanceTimeBy(2_000); runCurrent()
        assertFalse(f.file.exists())
        assertEquals(PersistenceStatus.Off, f.persistence.status.value)
        scope.cancel()
    }

    @Test fun savesRedactedTextWhenEnabled() = runTest {
        val f = Fixture(tmp.root, StandardTestDispatcher(testScheduler))
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        f.persistence.start(scope, MutableStateFlow(true))
        runCurrent()
        f.memory.add(Author.USER, "my OTP is 482913, email me at a@b.com")
        advanceTimeBy(2_000); runCurrent()
        val saved = (f.store.load() as ConversationStore.LoadResult.Loaded).messages
        assertEquals(1, saved.size)
        assertFalse(saved[0].text.contains("482913"))
        assertFalse(saved[0].text.contains("a@b.com"))
        // In-memory copy is untouched; only the disk copy is redacted.
        assertTrue(f.memory.messages.value[0].text.contains("482913"))
        scope.cancel()
    }

    @Test fun restoresSavedConversationOnStart() = runTest {
        val f = Fixture(tmp.root, StandardTestDispatcher(testScheduler))
        f.store.save(listOf(ConversationMessage(9, Author.AGENT, "Earlier reply", 1)))
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        f.persistence.start(scope, MutableStateFlow(true))
        runCurrent()
        assertEquals(listOf("Earlier reply"), f.memory.messages.value.map { it.text })
        // New messages get ids after the restored ones.
        val next = f.memory.add(Author.USER, "next")
        assertEquals(2L, next.id)
        scope.cancel()
    }

    @Test fun turningOffDeletesFileAndKey() = runTest {
        val f = Fixture(tmp.root, StandardTestDispatcher(testScheduler))
        val enabled = MutableStateFlow(true)
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        f.persistence.start(scope, enabled)
        f.memory.add(Author.USER, "hello")
        advanceTimeBy(2_000); runCurrent()
        assertTrue(f.file.exists())
        enabled.value = false
        runCurrent()
        assertFalse(f.file.exists())
        assertTrue(f.keys.deletes >= 1)
        assertEquals(PersistenceStatus.Off, f.persistence.status.value)
        scope.cancel()
    }

    @Test fun unreadableFileIsDeletedAndUserIsTold() = runTest {
        val f = Fixture(tmp.root, StandardTestDispatcher(testScheduler))
        f.file.writeText("corrupt")
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        f.persistence.start(scope, MutableStateFlow(true))
        runCurrent()
        val first = f.memory.messages.value.first()
        assertEquals(Author.SYSTEM, first.author)
        assertTrue(first.text.contains("deleted"))
        scope.cancel()
    }
}
