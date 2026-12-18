package pl.fiszki.app.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import pl.fiszki.core.model.AiSettings

/** AES-GCM with a software key: Robolectric and the plain JVM have no AndroidKeyStore provider. */
class SoftwareSecretCipher(private val key: SecretKey = newKey()) : SecretCipher {
    override fun encrypt(plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return iv + cipher.doFinal(plain)
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
        return cipher.doFinal(blob, 12, blob.size - 12)
    }

    companion object {
        fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }
}

class AiSettingsStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    private val file: File by lazy { File(folder.root, "ai_settings.preferences_pb") }
    private val dataStore by lazy { PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }) }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun defaultsBeforeAnythingIsStored() = runTest {
        val store = AiSettingsStore(dataStore, SoftwareSecretCipher())

        assertEquals(AiSettings(), store.getAiSettings())
        assertNull(store.getApiKey())
    }

    @Test
    fun baseUrlAndModelAreTrimmedAndBlankMeansDefault() = runTest {
        val store = AiSettingsStore(dataStore, SoftwareSecretCipher())

        store.updateAiSettings(" https://llm.example.com/v1 ", " claude-sonnet ")
        assertEquals(AiSettings("https://llm.example.com/v1", "claude-sonnet", hasApiKey = false), store.getAiSettings())

        store.updateAiSettings("", "  ")
        assertEquals(AiSettings(), store.getAiSettings())
    }

    @Test
    fun apiKeyRoundTripsEncrypted() = runTest {
        val store = AiSettingsStore(dataStore, SoftwareSecretCipher())
        val secret = "sk-or-v1-very-secret-value"

        store.setApiKey("  $secret ")

        assertEquals(secret, store.getApiKey())
        assertTrue(store.getAiSettings().hasApiKey)
        val onDisk = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("the key never lands on disk in clear", onDisk.contains("very-secret"))
    }

    @Test
    fun blankKeyRemovesIt() = runTest {
        val store = AiSettingsStore(dataStore, SoftwareSecretCipher())
        store.setApiKey("sk-1")

        store.setApiKey("   ")

        assertNull(store.getApiKey())
        assertFalse(store.getAiSettings().hasApiKey)
    }

    @Test
    fun keyFromAnotherCipherKeyReadsAsNull() = runTest {
        AiSettingsStore(dataStore, SoftwareSecretCipher()).setApiKey("sk-1")

        val afterKeystoreReset = AiSettingsStore(dataStore, SoftwareSecretCipher())

        assertNull(afterKeystoreReset.getApiKey())
    }

    @Test
    fun flowEmitsWhenTheKeyIsSet() = runTest {
        val store = AiSettingsStore(dataStore, SoftwareSecretCipher())

        store.aiSettings.test {
            assertFalse(awaitItem().hasApiKey)
            store.setApiKey("sk-2")
            assertTrue(awaitItem().hasApiKey)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
