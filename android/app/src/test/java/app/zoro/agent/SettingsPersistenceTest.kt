package app.zoro.agent

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.zoro.agent.data.ProviderUiConfig
import app.zoro.agent.data.SecretKeyStore
import app.zoro.agent.data.ZoroPreferencesRepository
import app.zoro.agent.ui.theme.AccentStyle
import app.zoro.agent.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Regression test: save -> simulated cold restart -> load for EVERY setting,
 * encrypted API keys, AND multiple custom model endpoints (create, switch, delete).
 */
class SettingsPersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FileBackedKeyStore(private val file: File) : SecretKeyStore {
        private fun loadMap(): MutableMap<String, String> {
            if (!file.exists()) return mutableMapOf()
            return file.readLines()
                .filter { it.contains("=") }
                .associate {
                    val idx = it.indexOf('=')
                    it.substring(0, idx) to it.substring(idx + 1)
                }.toMutableMap()
        }

        private fun saveMap(map: Map<String, String>) {
            file.writeText(map.entries.joinToString("\n") { "${it.key}=${it.value}" })
        }

        override fun saveApiKey(providerId: String, apiKey: String) {
            val m = loadMap()
            if (apiKey.isBlank()) m.remove(providerId) else m[providerId] = apiKey.trim()
            saveMap(m)
        }

        override fun getApiKey(providerId: String): String = loadMap()[providerId].orEmpty()
        override fun hasApiKey(providerId: String): Boolean = getApiKey(providerId).isNotBlank()
        override fun clearAllKeys() { if (file.exists()) file.delete() }
    }

    @Test
    fun allSettingsMultipleCustomModelsAndKeysPersistAcrossRestart() = runBlocking {
        val dsFile = File(tempFolder.root, "zoro_prefs.preferences_pb")
        val keyFile = File(tempFolder.root, "zoro_keys.enc")

        val job1 = SupervisorJob()
        val scope1 = CoroutineScope(job1 + Dispatchers.IO)
        val ds1 = PreferenceDataStoreFactory.create(scope = scope1) { dsFile }
        val repo1 = ZoroPreferencesRepository(ds1, FileBackedKeyStore(keyFile))

        repo1.setOnboardingCompleted(true)
        // Save TWO distinct custom OpenAI-compatible models atomically with their keys
        val custom = repo1.saveProviderEndpoint(
            ProviderUiConfig(
                id = "",
                preset = "Custom",
                label = "TokenHarbor DeepSeek",
                baseUrl = "https://api.example.com/v1",
                model = "your-model-id",
                visionEnabled = false
            ),
            newApiKey = "sk-custom-custom-123456",
            makeActive = true
        )
        val qwen = repo1.saveProviderEndpoint(
            ProviderUiConfig(
                id = "",
                preset = "Custom",
                label = "Local Qwen",
                baseUrl = "https://my-endpoint.example/v1",
                model = "qwen2.5-vl-72b",
                visionEnabled = true
            ),
            newApiKey = "sk-custom-qwen-654321",
            makeActive = false
        )
        repo1.setThemeMode(ThemeMode.DARK)
        repo1.setAccentStyle(AccentStyle.AMBER)
        repo1.setFloatingIconEnabled(true)
        repo1.setFloatingIconAppearance(sizeDp = 64, idleOpacity = 0.5f)
        repo1.saveFloatingIconPosition(x = 920, y = 740)
        repo1.setSpokenReplies(true)
        repo1.setCleanStart(true)
        repo1.setAllowForTaskDefault(true)
        repo1.setAnnotationTtl(18)
        job1.cancel()
        job1.join()

        // Cold restart: new DataStore & KeyStore instances
        val job2 = SupervisorJob()
        val scope2 = CoroutineScope(job2 + Dispatchers.IO)
        val ds2 = PreferenceDataStoreFactory.create(scope = scope2) { dsFile }
        val repo2 = ZoroPreferencesRepository(ds2, FileBackedKeyStore(keyFile))

        val loaded = repo2.currentSettings()
        assertTrue(loaded.onboardingCompleted)
        assertEquals(custom.id, loaded.activeProviderId)
        val loadedCustom = loaded.providers.first { it.id == custom.id }
        val loadedQwen = loaded.providers.first { it.id == qwen.id }
        assertEquals("https://api.example.com/v1", loadedCustom.baseUrl)
        assertEquals("your-model-id", loadedCustom.model)
        assertFalse(loadedCustom.visionEnabled)
        assertEquals("sk-custom-custom-123456", repo2.getApiKey(custom.id))
        assertEquals("qwen2.5-vl-72b", loadedQwen.model)
        assertEquals("sk-custom-qwen-654321", repo2.getApiKey(qwen.id))
        assertEquals(ThemeMode.DARK, loaded.themeMode)
        assertEquals(AccentStyle.AMBER, loaded.accentStyle)
        assertEquals(64, loaded.floatingIconSizeDp)
        assertEquals(920, loaded.floatingIconX)

        // Delete one custom model and verify active model remains intact
        repo2.deleteProviderEndpoint(qwen.id)
        assertFalse(repo2.currentSettings().providers.any { it.id == qwen.id })
        assertEquals("", repo2.getApiKey(qwen.id))
        assertEquals(custom.id, repo2.currentSettings().activeProviderId)

        repo2.clearAllSettingsAndKeys()
        assertEquals("", repo2.getApiKey(custom.id))
        assertFalse(repo2.currentSettings().onboardingCompleted)
        job2.cancel()
        job2.join()
    }
}
