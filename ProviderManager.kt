package com.maya.ai.assistant

import android.os.Handler
import android.os.Looper
import org.json.JSONException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import javax.net.ssl.HttpsURLConnection

class ProviderManager(
    private val settings: ProviderSettingsStore,
) : AutoCloseable, RemoteAssistantGateway {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun completeAsync(
        provider: ProviderId,
        conversation: List<ConversationMessage>,
        onResult: (ProviderResult) -> Unit,
    ) {
        try {
            executor.execute {
                val result = complete(provider, conversation)
                mainHandler.post { onResult(result) }
            }
        } catch (_: RejectedExecutionException) {
            onResult(ProviderResult.Failure("Provider request could not be started."))
        }
    }

    override fun close() {
        executor.shutdownNow()
    }

    private fun complete(
        provider: ProviderId,
        conversation: List<ConversationMessage>,
    ): ProviderResult {
        if (provider == ProviderId.OFFLINE) {
            return ProviderResult.Failure("Offline mode does not send network requests.")
        }

        return try {
            val configuration = settings.configuration(provider)
            if (!configuration.hasApiKey) {
                return ProviderResult.Failure("Add an API key for ${provider.displayName} in Settings.")
            }
            if (configuration.model.isBlank()) {
                return ProviderResult.Failure("Set a model name for ${provider.displayName} in Settings.")
            }
            val adapter = ProviderProtocolAdapters.forProvider(provider)
                ?: return ProviderResult.Failure("The selected provider is not supported.")
            val apiKey = settings.apiKey(provider)
                ?: return ProviderResult.Failure("Add an API key for ${provider.displayName} in Settings.")
            if (apiKey.isBlank()) {
                return ProviderResult.Failure("Add an API key for ${provider.displayName} in Settings.")
            }
            request(adapter, configuration, apiKey, conversation)
        } catch (_: GeneralSecurityException) {
            ProviderResult.Failure("The saved API key could not be decrypted on this device.")
        } catch (_: ProviderException) {
            ProviderResult.Failure("The saved API key could not be decrypted on this device.")
        } catch (_: IOException) {
            ProviderResult.Failure("The saved API key could not be read.")
        } catch (_: JSONException) {
            ProviderResult.Failure("The provider request could not be prepared.")
        } catch (_: IllegalArgumentException) {
            ProviderResult.Failure("The saved API key is invalid. Save it again in Settings.")
        } catch (_: ClassCastException) {
            ProviderResult.Failure("Saved provider settings are invalid. Review them in Settings.")
        } catch (_: SecurityException) {
            ProviderResult.Failure("The provider request was blocked by device security.")
        }
    }

    private fun request(
        adapter: ProviderProtocolAdapter,
        configuration: ProviderConfiguration,
        apiKey: String,
        conversation: List<ConversationMessage>,
    ): ProviderResult {
        val endpoint = resolvedEndpoint(adapter.endpoint(configuration))
            ?: return ProviderResult.Failure("Configure a valid HTTPS endpoint in Settings.")
        val body = adapter.requestBody(configuration, conversation)
        if (body.size > MAX_REQUEST_BYTES) {
            return ProviderResult.Failure("This conversation is too large to send. Clear some history and try again.")
        }

        var connection: HttpsURLConnection? = null
        return try {
            val activeConnection = URL(endpoint).openConnection() as HttpsURLConnection
            connection = activeConnection
            activeConnection.connectTimeout = CONNECT_TIMEOUT_MS
            activeConnection.readTimeout = READ_TIMEOUT_MS
            activeConnection.requestMethod = "POST"
            activeConnection.instanceFollowRedirects = false
            activeConnection.useCaches = false
            activeConnection.doOutput = true
            activeConnection.setRequestProperty("Accept", "application/json")
            activeConnection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            adapter.applyAuthentication(activeConnection, apiKey)
            activeConnection.outputStream.use { it.write(body) }

            val statusCode = activeConnection.responseCode
            if (statusCode !in 200..299) {
                return ProviderResult.Failure(safeHttpError(statusCode, adapter.provider))
            }

            val responseBytes = activeConnection.inputStream.use { readBounded(it, MAX_RESPONSE_BYTES) }
            val text = adapter.responseText(String(responseBytes, StandardCharsets.UTF_8))
                .trim()
            if (text.isEmpty()) {
                ProviderResult.Failure("The provider returned an empty response.")
            } else {
                ProviderResult.Success(adapter.provider, text)
            }
        } catch (_: SocketTimeoutException) {
            ProviderResult.Failure("The provider request timed out. Check the connection and try again.")
        } catch (_: IOException) {
            ProviderResult.Failure("Could not reach the provider over HTTPS. Check the connection and endpoint.")
        } catch (_: JSONException) {
            ProviderResult.Failure("The provider returned an unreadable response.")
        } catch (_: IllegalArgumentException) {
            ProviderResult.Failure("The provider endpoint or response is invalid.")
        } finally {
            connection?.disconnect()
        }
    }

    private fun resolvedEndpoint(endpoint: String): String? {
        return try {
            val uri = URI(endpoint)
            if (uri.scheme.equals("https", ignoreCase = true) &&
                !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null
            ) {
                uri.toASCIIString()
            } else {
                null
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.net.URISyntaxException) {
            null
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxBytes) {
                throw IOException("Provider response exceeded the size limit.")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun safeHttpError(statusCode: Int, provider: ProviderId): String =
        when (statusCode) {
            401, 403 -> "${provider.displayName} rejected the API key. Check the saved credentials."
            429 -> "${provider.displayName} rate limit reached. Try again later."
            in 300..399 -> "The provider endpoint redirected the request. Redirects are blocked for safety."
            else -> "${provider.displayName} request failed (HTTP $statusCode)."
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val MAX_REQUEST_BYTES = 512 * 1024
        const val MAX_RESPONSE_BYTES = 1024 * 1024
        const val BUFFER_SIZE = 8 * 1024
    }
}
