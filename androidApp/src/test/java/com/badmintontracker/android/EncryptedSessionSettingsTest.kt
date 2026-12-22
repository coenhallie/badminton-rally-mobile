package com.badmintontracker.android

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.test.Test

class EncryptedSessionSettingsTest {

    private class FakeStringStorage : EncryptedSessionSettings.StringStorage {
        val raw = mutableMapOf<String, String>()
        var putCommitCalls = 0
        var removeCommitCalls = 0
        var clearCommitCalls = 0
        var commitResult = true

        override val keys: Set<String> get() = raw.keys
        override val size: Int get() = raw.size
        override fun contains(key: String): Boolean = key in raw
        override fun getString(key: String): String? = raw[key]

        override fun putStringCommit(key: String, value: String): Boolean {
            putCommitCalls++
            if (commitResult) raw[key] = value
            return commitResult
        }

        override fun removeCommit(key: String): Boolean {
            removeCommitCalls++
            if (commitResult) raw.remove(key)
            return commitResult
        }

        override fun clearCommit(): Boolean {
            clearCommitCalls++
            if (commitResult) raw.clear()
            return commitResult
        }
    }

    private fun testAesKey(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    /** Produces a pre-upgrade v1 ciphertext (no `v2:` prefix, no AAD). */
    private fun encryptLegacyV1(plaintext: String, key: SecretKey): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        iv.copyInto(combined, destinationOffset = 0)
        ciphertext.copyInto(combined, destinationOffset = iv.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    @Test
    fun v2_roundtrip_prefixes_with_v2_and_commits_synchronously() {
        val storage = FakeStringStorage()
        val key = testAesKey()
        val settings = EncryptedSessionSettings(storage) { key }

        settings.putString("session", """{"refresh_token":"rt-123"}""")

        storage.putCommitCalls shouldBe 1
        storage.raw["session"]!! shouldStartWith "v2:"
        settings.getStringOrNull("session") shouldBe """{"refresh_token":"rt-123"}"""

        settings.remove("session")
        storage.removeCommitCalls shouldBe 1
        settings.getStringOrNull("session") shouldBe null

        settings.putString("k1", "v1")
        settings.clear()
        storage.clearCommitCalls shouldBe 1
        settings.size shouldBe 0
    }

    @Test
    fun v2_rejects_ciphertext_swapped_to_another_key() {
        val storage = FakeStringStorage()
        val key = testAesKey()
        val settings = EncryptedSessionSettings(storage) { key }

        settings.putString("session", "secret-session-payload")
        val storedCiphertext = storage.raw["session"]!!

        // Copy the exact encrypted blob under a different key; GCM AAD bound to
        // the original key must reject decryption under the swapped key.
        storage.raw["other_key"] = storedCiphertext

        settings.getStringOrNull("session") shouldBe "secret-session-payload"
        settings.getStringOrNull("other_key") shouldBe null
    }

    @Test
    fun stripping_v2_prefix_cannot_bypass_aad_authentication() {
        val storage = FakeStringStorage()
        val key = testAesKey()
        val settings = EncryptedSessionSettings(storage) { key }

        settings.putString("session", "secret-session-payload")
        val v2Blob = storage.raw["session"]!!

        // Downgrading the prefix to look like v1 must still fail tag verification
        // because the tag was authenticated with the key as AAD.
        storage.raw["session"] = v2Blob.removePrefix("v2:")

        settings.getStringOrNull("session") shouldBe null
    }

    @Test
    fun legacy_unprefixed_v1_ciphertext_still_decrypts_and_upgrades_on_write() {
        val storage = FakeStringStorage()
        val key = testAesKey()
        storage.raw["session"] = encryptLegacyV1("legacy-refresh-token", key)

        val settings = EncryptedSessionSettings(storage) { key }

        settings.getStringOrNull("session") shouldBe "legacy-refresh-token"

        settings.putString("session", "rotated-refresh-token")
        storage.raw["session"]!! shouldStartWith "v2:"
        settings.getStringOrNull("session") shouldBe "rotated-refresh-token"
    }

    @Test
    fun failed_commit_throws_for_putString_remove_and_clear() {
        val storage = FakeStringStorage()
        val key = testAesKey()
        val settings = EncryptedSessionSettings(storage) { key }

        settings.putString("session", "initial-token")

        storage.commitResult = false
        shouldThrow<IllegalStateException> {
            settings.putString("session", "rotated-token")
        }
        shouldThrow<IllegalStateException> {
            settings.remove("session")
        }
        shouldThrow<IllegalStateException> {
            settings.clear()
        }
    }
}
