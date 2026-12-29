package app.zoro.agent.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.zoro.agent.ui.theme.AccentStyle
import app.zoro.agent.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.zoroDataStore: DataStore<Preferences> by preferencesDataStore(name = "zoro_settings")

data class ProviderUiConfig(
    val id: String,
    val preset: String, // OpenAi, Anthropic, Gemini, OpenRouter, Custom
    val label: String,
    val baseUrl: String,
    val model: String,
    val visionEnabled: Boolean = true,
    val timeoutSecs: Int = 15,
    val priority: Int = 1
) {
    /** Compact display label for the tiny top-right endpoint chip (never overflows). */
    fun compactTitle(): String = label.ifBlank { model }.ifBlank { preset }
}

data class ZoroSettings(
    val onboardingCompleted: Boolean = false,
    val activeProviderId: String = "openai",
    val providers: List<ProviderUiConfig> = defaultProviderConfigs(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentStyle: AccentStyle = AccentStyle.SKY,
    val floatingIconEnabled: Boolean = false,
    val floatingIconSizeDp: Int = 54,
    val floatingIconIdleOpacity: Float = 0.65f,
    val floatingIconX: Int = 0,
    val floatingIconY: Int = 360,
    val spokenRepliesEnabled: Boolean = false,
    val cleanStartEnabled: Boolean = false,
    val allowForTaskDefault: Boolean = false,
    val annotationTtlSecs: Int = 24
)

fun defaultProviderConfigs(): List<ProviderUiConfig> = listOf(
    ProviderUiConfig(
        id = "openai",
        preset = "OpenAi",
        label = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        model = "gpt-4o-mini",
        visionEnabled = true,
        timeoutSecs = 15,
        priority = 1
    ),
    ProviderUiConfig(
        id = "anthropic",
        preset = "Anthropic",
        label = "Anthropic",
        baseUrl = "https://api.anthropic.com/v1",
        model = "claude-3-5-sonnet-latest",
        visionEnabled = true,
        timeoutSecs = 15,
        priority = 2
    ),
    ProviderUiConfig(
        id = "gemini",
        preset = "Gemini",
        label = "Gemini",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        model = "gemini-2.5-flash",
        visionEnabled = true,
        timeoutSecs = 15,
        priority = 3
    ),
    ProviderUiConfig(
        id = "openrouter",
        preset = "OpenRouter",
        label = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        model = "openai/gpt-4o-mini",
        visionEnabled = true,
        timeoutSecs = 15,
        priority = 4
    )
)

interface SecretKeyStore {
    fun saveApiKey(providerId: String, apiKey: String)
    fun getApiKey(providerId: String): String
    fun hasApiKey(providerId: String): Boolean
    fun clearAllKeys()
}

class KeystoreSecretStore(context: Context) : SecretKeyStore {
    private val prefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "zoro_keystore_secrets",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            context.getSharedPreferences("zoro_test_secrets_fallback", Context.MODE_PRIVATE)
        }
    }

    override fun saveApiKey(providerId: String, apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove("key_$providerId").apply()
        } else {
            prefs.edit().putString("key_$providerId", trimmed).apply()
        }
    }

    override fun getApiKey(providerId: String): String =
        prefs.getString("key_$providerId", "") ?: ""

    override fun hasApiKey(providerId: String): Boolean =
        getApiKey(providerId).isNotBlank()

    override fun clearAllKeys() {
        prefs.edit().clear().apply()
    }
}

class ZoroPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    val secretStore: SecretKeyStore
) {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.zoroDataStore,
        secretStore = KeystoreSecretStore(context.applicationContext)
    )

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val ACTIVE_PROVIDER_ID = stringPreferencesKey("active_provider_id")
        val PROVIDERS_JSON = stringPreferencesKey("providers_json")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_STYLE = stringPreferencesKey("accent_style")
        val FLOATING_ENABLED = booleanPreferencesKey("floating_enabled")
        val FLOATING_SIZE = intPreferencesKey("floating_size_dp")
        val FLOATING_OPACITY = floatPreferencesKey("floating_idle_opacity")
        val FLOATING_X = intPreferencesKey("floating_x")
        val FLOATING_Y = intPreferencesKey("floating_y")
        val SPOKEN_REPLIES = booleanPreferencesKey("spoken_replies")
        val CLEAN_START = booleanPreferencesKey("clean_start")
        val ALLOW_FOR_TASK_DEFAULT = booleanPreferencesKey("allow_for_task_default")
        val ANNOTATION_TTL = intPreferencesKey("annotation_ttl_secs")
    }

    val settingsFlow: Flow<ZoroSettings> = dataStore.data.map { prefs ->
        val list = deserializeProviders(prefs[Keys.PROVIDERS_JSON])
        val storedActive = prefs[Keys.ACTIVE_PROVIDER_ID] ?: list.first().id
        val validActive = if (list.any { it.id == storedActive }) storedActive else list.first().id
        ZoroSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            activeProviderId = validActive,
            providers = list,
            themeMode = runCatching { ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: "SYSTEM") }
                .getOrDefault(ThemeMode.SYSTEM),
            accentStyle = runCatching { AccentStyle.valueOf(prefs[Keys.ACCENT_STYLE] ?: "SKY") }
                .getOrDefault(AccentStyle.SKY),
            floatingIconEnabled = prefs[Keys.FLOATING_ENABLED] ?: false,
            floatingIconSizeDp = (prefs[Keys.FLOATING_SIZE] ?: 54).coerceIn(48, 72),
            floatingIconIdleOpacity = (prefs[Keys.FLOATING_OPACITY] ?: 0.65f).coerceIn(0.35f, 1.0f),
            floatingIconX = prefs[Keys.FLOATING_X] ?: 0,
            floatingIconY = prefs[Keys.FLOATING_Y] ?: 360,
            spokenRepliesEnabled = prefs[Keys.SPOKEN_REPLIES] ?: false,
            cleanStartEnabled = prefs[Keys.CLEAN_START] ?: false,
            allowForTaskDefault = prefs[Keys.ALLOW_FOR_TASK_DEFAULT] ?: false,
            annotationTtlSecs = (prefs[Keys.ANNOTATION_TTL] ?: 24).coerceIn(5, 60)
        )
    }

    suspend fun currentSettings(): ZoroSettings = settingsFlow.first()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setActiveProvider(providerId: String) {
        dataStore.edit { it[Keys.ACTIVE_PROVIDER_ID] = providerId }
    }

    suspend fun updateProviderConfig(updated: ProviderUiConfig) {
        val current = currentSettings().providers.toMutableList()
        val idx = current.indexOfFirst { it.id == updated.id }
        if (idx >= 0) current[idx] = updated else current.add(updated)
        dataStore.edit { it[Keys.PROVIDERS_JSON] = serializeProviders(current) }
    }

    /**
     * Atomically creates or updates ANY preset or custom model endpoint AND its API key in Keystore,
     * optionally activating it right away — eliminates the split "Save model" / "Save key" bug!
     */
    suspend fun saveProviderEndpoint(
        config: ProviderUiConfig,
        newApiKey: String?,
        makeActive: Boolean = true
    ): ProviderUiConfig {
        val id = config.id.ifBlank { "custom_${UUID.randomUUID().toString().take(8)}" }
        val clean = config.copy(
            id = id,
            label = config.label.trim().ifBlank { config.model.trim().ifBlank { "Custom Model" } },
            baseUrl = config.baseUrl.trim(),
            model = config.model.trim()
        )
        if (!newApiKey.isNullOrBlank()) {
            secretStore.saveApiKey(id, newApiKey.trim())
        }
        val current = currentSettings().providers.toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx >= 0) current[idx] = clean else current.add(clean.copy(priority = current.size + 1))
        dataStore.edit { prefs ->
            prefs[Keys.PROVIDERS_JSON] = serializeProviders(current)
            if (makeActive) prefs[Keys.ACTIVE_PROVIDER_ID] = id
        }
        return clean
    }

    suspend fun deleteProviderEndpoint(providerId: String) {
        val current = currentSettings().providers.toMutableList()
        if (current.size <= 1) return
        current.removeAll { it.id == providerId }
        secretStore.saveApiKey(providerId, "")
        dataStore.edit { prefs ->
            prefs[Keys.PROVIDERS_JSON] = serializeProviders(current)
            if (prefs[Keys.ACTIVE_PROVIDER_ID] == providerId) {
                prefs[Keys.ACTIVE_PROVIDER_ID] = current.first().id
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAccentStyle(accent: AccentStyle) {
        dataStore.edit { it[Keys.ACCENT_STYLE] = accent.name }
    }

    suspend fun setFloatingIconEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.FLOATING_ENABLED] = enabled }
    }

    suspend fun setFloatingIconAppearance(sizeDp: Int, idleOpacity: Float) {
        dataStore.edit {
            it[Keys.FLOATING_SIZE] = sizeDp.coerceIn(48, 72)
            it[Keys.FLOATING_OPACITY] = idleOpacity.coerceIn(0.35f, 1.0f)
        }
    }

    suspend fun saveFloatingIconPosition(x: Int, y: Int) {
        dataStore.edit {
            it[Keys.FLOATING_X] = x
            it[Keys.FLOATING_Y] = y
        }
    }

    suspend fun resetFloatingIconPosition() {
        saveFloatingIconPosition(0, 360)
    }

    suspend fun setSpokenReplies(enabled: Boolean) {
        dataStore.edit { it[Keys.SPOKEN_REPLIES] = enabled }
    }

    suspend fun setCleanStart(enabled: Boolean) {
        dataStore.edit { it[Keys.CLEAN_START] = enabled }
    }

    suspend fun setAllowForTaskDefault(enabled: Boolean) {
        dataStore.edit { it[Keys.ALLOW_FOR_TASK_DEFAULT] = enabled }
    }

    suspend fun setAnnotationTtl(seconds: Int) {
        dataStore.edit { it[Keys.ANNOTATION_TTL] = seconds.coerceIn(5, 60) }
    }

    fun saveApiKey(providerId: String, apiKey: String) {
        secretStore.saveApiKey(providerId, apiKey)
    }

    fun getApiKey(providerId: String): String = secretStore.getApiKey(providerId)

    suspend fun clearAllSettingsAndKeys() {
        dataStore.edit { it.clear() }
        secretStore.clearAllKeys()
    }

    private fun serializeProviders(list: List<ProviderUiConfig>): String {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("preset", p.preset)
                    put("label", p.label)
                    put("baseUrl", p.baseUrl)
                    put("model", p.model)
                    put("visionEnabled", p.visionEnabled)
                    put("timeoutSecs", p.timeoutSecs)
                    put("priority", p.priority)
                }
            )
        }
        return arr.toString()
    }

    private fun deserializeProviders(raw: String?): List<ProviderUiConfig> {
        if (raw.isNullOrBlank()) return defaultProviderConfigs()
        return runCatching {
            val arr = JSONArray(raw)
            val parsed = (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                ProviderUiConfig(
                    id = obj.getString("id"),
                    preset = obj.getString("preset"),
                    label = obj.getString("label"),
                    baseUrl = obj.getString("baseUrl"),
                    model = obj.getString("model"),
                    visionEnabled = obj.optBoolean("visionEnabled", true),
                    timeoutSecs = obj.optInt("timeoutSecs", 15),
                    priority = obj.optInt("priority", i + 1)
                )
            }
            parsed.ifEmpty { defaultProviderConfigs() }
        }.getOrElse { defaultProviderConfigs() }
    }
}
