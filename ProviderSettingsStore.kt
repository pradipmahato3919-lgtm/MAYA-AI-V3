package com.maya.ai.assistant

import android.content.Context
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.ProviderException

class ProviderSettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun selectedProvider(): ProviderId {
        val stored = preferences.getString(SELECTED_PROVIDER_KEY, ProviderId.OFFLINE.name)
        return ProviderId.entries.firstOrNull { it.name == stored } ?: ProviderId.OFFLINE
    }

    fun selectProvider(provider: ProviderId): Boolean =
        try {
            preferences.edit().putString(SELECTED_PROVIDER_KEY, provider.name).commit()
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }

    fun configuration(provider: ProviderId): ProviderConfiguration =
        ProviderConfiguration(
            provider = provider,
            model = preferences.getString(modelKey(provider), provider.defaultModel).orEmpty(),
            customEndpoint = preferences.getString(endpointKey(provider), "").orEmpty(),
            hasApiKey = preferences.contains(apiKeyKey(provider)),
        )

    fun save(
        provider: ProviderId,
        model: String,
        customEndpoint: String,
        apiKey: String,
    ): ProviderConfigSaveResult {
        if (provider == ProviderId.OFFLINE) {
            return ProviderConfigSaveResult.Failed("Offline mode does not use provider credentials.")
        }

        val normalizedModel = model.trim()
        if (!MODEL_PATTERN.matches(normalizedModel)) {
            return ProviderConfigSaveResult.Failed("Enter a valid model name.")
        }

        val normalizedEndpoint = customEndpoint.trim()
        if (normalizedEndpoint.length > MAX_ENDPOINT_LENGTH ||
            (provider != ProviderId.GEMINI && normalizedEndpoint.contains(MODEL_PLACEHOLDER)) ||
            (normalizedEndpoint.isNotEmpty() && !isValidHttpsEndpoint(normalizedEndpoint, normalizedModel))
        ) {
            return ProviderConfigSaveResult.Failed("Endpoint must be a valid HTTPS URL without credentials, query, or fragment.")
        }

        val normalizedKey = apiKey.trim()
        if (normalizedKey.length > MAX_API_KEY_LENGTH || normalizedKey.any { it <= ' ' || it == '\u007f' }) {
            return ProviderConfigSaveResult.Failed("API key contains unsupported characters or is too long.")
        }

        return try {
            val editor = preferences.edit()
                .putString(modelKey(provider), normalizedModel)
                .putString(endpointKey(provider), normalizedEndpoint)
            if (normalizedKey.isNotEmpty()) {
                editor.putString(
                    apiKeyKey(provider),
                    cipherFor(provider).encrypt(normalizedKey.toByteArray(StandardCharsets.UTF_8)),
                )
            }
            if (editor.commit()) {
                ProviderConfigSaveResult.Saved
            } else {
                ProviderConfigSaveResult.Failed("Provider settings could not be saved.")
            }
        } catch (_: GeneralSecurityException) {
            ProviderConfigSaveResult.Failed("API key could not be encrypted on this device.")
        } catch (_: IOException) {
            ProviderConfigSaveResult.Failed("API key could not be encrypted on this device.")
        } catch (_: ProviderException) {
            ProviderConfigSaveResult.Failed("API key could not be encrypted on this device.")
        } catch (_: IllegalStateException) {
            ProviderConfigSaveResult.Failed("Provider settings could not be saved.")
        } catch (_: SecurityException) {
            ProviderConfigSaveResult.Failed("Provider settings could not be saved.")
        }
    }

    fun clearApiKey(provider: ProviderId): Boolean =
        try {
            preferences.edit().remove(apiKeyKey(provider)).commit()
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }

    internal fun apiKey(provider: ProviderId): String? {
        val encoded = preferences.getString(apiKeyKey(provider), null) ?: return null
        return String(cipherFor(provider).decrypt(encoded), StandardCharsets.UTF_8)
    }

    private fun cipherFor(provider: ProviderId) =
        AndroidKeystoreAesGcm("$KEY_ALIAS.${provider.name}")

    private fun isValidHttpsEndpoint(endpoint: String, model: String): Boolean {
        val resolvedEndpoint = endpoint.replace(MODEL_PLACEHOLDER, model)
        return try {
            val uri = URI(resolvedEndpoint)
            uri.scheme.equals("https", ignoreCase = true) &&
                !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: java.net.URISyntaxException) {
            false
        }
    }

    private fun modelKey(provider: ProviderId) = "model_${provider.name}"
    private fun endpointKey(provider: ProviderId) = "endpoint_${provider.name}"
    private fun apiKeyKey(provider: ProviderId) = "api_key_${provider.name}"

    private companion object {
        const val PREFERENCES_NAME = "maya_provider_settings"
        const val SELECTED_PROVIDER_KEY = "selected_provider"
        const val KEY_ALIAS = "com.maya.ai.provider-keys.v1"
        const val MODEL_PLACEHOLDER = "{model}"
        const val MAX_ENDPOINT_LENGTH = 2048
        const val MAX_API_KEY_LENGTH = 4096
        val MODEL_PATTERN = Regex("[A-Za-z0-9._:/-]{1,120}")
    }
}
