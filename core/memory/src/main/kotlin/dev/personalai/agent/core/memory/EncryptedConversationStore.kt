package dev.personalai.agent.core.memory

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Supplies the AES key that protects saved conversations. On Android the key lives in the
 * Android Keystore (hardware-backed where the phone supports it) and never leaves it.
 */
interface ConversationKeyProvider {
    fun getOrCreateKey(): SecretKey

    /** Deletes the key. Anything encrypted with it becomes unreadable. */
    fun deleteKey()
}

/** Storage for the saved conversation. */
interface ConversationStore {
    /** Returns the saved messages, or an empty list when there are none. */
    fun load(): LoadResult

    fun save(messages: List<ConversationMessage>)

    /** Removes the saved file and its key. */
    fun delete()

    sealed interface LoadResult {
        data class Loaded(val messages: List<ConversationMessage>) : LoadResult
        data object Empty : LoadResult

        /** The file exists but could not be decrypted (key lost, file damaged or tampered). */
        data class Unreadable(val reason: String) : LoadResult
    }
}

@Serializable
private data class StoredMessage(val author: String, val text: String, val time: Long)

@Serializable
private data class StoredConversation(val version: Int, val messages: List<StoredMessage>)

/**
 * Saves the conversation as one AES-256-GCM encrypted file.
 *
 * File layout: magic "PAC1" | 1 byte IV length | IV | ciphertext with 128-bit tag.
 * The magic is also bound as associated data, so a file from another format is rejected.
 * Writes go to a temporary file first and are then renamed, so a crash never leaves half a file.
 */
class EncryptedConversationStore(
    private val file: File,
    private val keys: ConversationKeyProvider,
) : ConversationStore {

    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized
    override fun load(): ConversationStore.LoadResult {
        if (!file.exists()) return ConversationStore.LoadResult.Empty
        return try {
            val bytes = file.readBytes()
            val plain = decrypt(bytes)
            val stored = json.decodeFromString(StoredConversation.serializer(), plain.decodeToString())
            val messages = stored.messages.mapIndexedNotNull { i, m ->
                val author = runCatching { Author.valueOf(m.author) }.getOrNull() ?: return@mapIndexedNotNull null
                ConversationMessage(id = i + 1L, author = author, text = m.text, timestampMillis = m.time)
            }
            ConversationStore.LoadResult.Loaded(messages)
        } catch (e: GeneralSecurityException) {
            ConversationStore.LoadResult.Unreadable("The saved conversation could not be decrypted.")
        } catch (e: IOException) {
            ConversationStore.LoadResult.Unreadable("The saved conversation could not be read.")
        } catch (e: IllegalArgumentException) {
            // Bad header or JSON that does not match the schema.
            ConversationStore.LoadResult.Unreadable("The saved conversation file is damaged.")
        }
    }

    @Synchronized
    override fun save(messages: List<ConversationMessage>) {
        val stored = StoredConversation(
            version = FORMAT_VERSION,
            messages = messages.map { StoredMessage(it.author.name, it.text, it.timestampMillis) },
        )
        val sealed = encrypt(json.encodeToString(StoredConversation.serializer(), stored).encodeToByteArray())
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(sealed)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("Could not replace ${file.name}")
        }
    }

    @Synchronized
    override fun delete() {
        File(file.parentFile, file.name + ".tmp").delete()
        file.delete()
        keys.deleteKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // No IV is passed: the provider generates a fresh random IV. Android Keystore keys
        // with randomized encryption refuse caller-chosen IVs, so this is also required there.
        cipher.init(Cipher.ENCRYPT_MODE, keys.getOrCreateKey())
        cipher.updateAAD(MAGIC)
        val iv = cipher.iv
        val body = cipher.doFinal(plain)
        return MAGIC + byteArrayOf(iv.size.toByte()) + iv + body
    }

    private fun decrypt(bytes: ByteArray): ByteArray {
        require(bytes.size > MAGIC.size + 1 && bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "bad header" }
        val ivLen = bytes[MAGIC.size].toInt()
        require(ivLen in 12..16 && bytes.size > MAGIC.size + 1 + ivLen) { "bad iv" }
        val ivStart = MAGIC.size + 1
        val iv = bytes.copyOfRange(ivStart, ivStart + ivLen)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keys.getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(MAGIC)
        return cipher.doFinal(bytes, ivStart + ivLen, bytes.size - ivStart - ivLen)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val FORMAT_VERSION = 1
        private val MAGIC = "PAC1".encodeToByteArray()
    }
}
