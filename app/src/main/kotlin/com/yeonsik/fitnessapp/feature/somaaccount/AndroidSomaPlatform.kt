package com.yeonsik.fitnessapp.feature.somaaccount

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.yeonsik.fitness.shared.core.somaaccount.SomaHttpResponse
import com.yeonsik.fitness.shared.core.somaaccount.SomaHttpTransport
import com.yeonsik.fitness.shared.core.somaaccount.SomaNetworkException
import com.yeonsik.fitness.shared.core.somaaccount.SomaSessionVault
import com.yeonsik.fitness.shared.core.somaaccount.SomaStoredSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Sends only to the configured SOMA base URL. Plain HTTP is accepted only for the loopback
 * development Foundation (reached from an emulator or USB device through `adb reverse`).
 * Proxies, redirects and caches are disabled; bodies and headers are never logged.
 */
internal class AndroidSomaTransport(baseUrl: String) : SomaHttpTransport {
    private val base: String = baseUrl.trimEnd('/').also(::requireAllowedBase)

    override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse =
        withContext(Dispatchers.IO) {
            require(path.startsWith("/") && !path.contains("..") && !path.contains("://")) { "Invalid SOMA path" }
            val connection = try {
                URL(base + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            } catch (exception: IOException) {
                throw SomaNetworkException(exception)
            }
            try {
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.requestMethod = method
                connection.setRequestProperty("Accept", "application/json")
                if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
                if (jsonBody != null) {
                    val bytes = jsonBody.toByteArray(Charsets.UTF_8)
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { out: OutputStream -> out.write(bytes) }
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                SomaHttpResponse(status, stream?.use(::readLimited).orEmpty())
            } catch (exception: IOException) {
                throw SomaNetworkException(exception)
            } finally {
                connection.disconnect()
            }
        }

    private fun readLimited(input: InputStream): String {
        val buffer = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
            if (out.size() > MAX_RESPONSE_BYTES) throw IOException("Unexpected SOMA response size")
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_RESPONSE_BYTES = 65_536
        private val loopbackHosts = setOf("127.0.0.1", "localhost")

        fun requireAllowedBase(base: String) {
            val uri = URI(base)
            val allowed = when (uri.scheme) {
                "https" -> !uri.host.isNullOrBlank()
                "http" -> uri.host in loopbackHosts
                else -> false
            }
            require(allowed && uri.userInfo == null && uri.rawPath.isNullOrEmpty() && uri.rawQuery == null) {
                "SOMA base URL must be HTTPS, or HTTP on the loopback development server"
            }
        }
    }
}

/**
 * Encrypts the whole SOMA session record with an AES-GCM key that never leaves the Android
 * Keystore. Stored in its own preferences file, separate from TERON's Supabase session; app
 * backup and device transfer already exclude all shared preferences.
 */
internal class AndroidSomaSessionVault(
    context: Context,
    private val keyAlias: String = "teron:soma-session:v1",
    preferencesName: String = "teron_soma_session_v1",
) : SomaSessionVault {
    private val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    private val lock = Any()

    override suspend fun load(): SomaStoredSession? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val sealed = preferences.getString(KEY_SESSION, null) ?: return@synchronized null
            val opened = runCatching { decrypt(sealed) }.getOrNull()
            val session = opened?.let(SomaStoredSession::decode)
            if (session == null) preferences.edit().clear().commit()
            session
        }
    }

    override suspend fun save(session: SomaStoredSession) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val saved = preferences.edit().putString(KEY_SESSION, encrypt(session.encode())).commit()
            check(saved) { "SOMA session not saved" }
        }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(preferences.edit().clear().commit()) { "SOMA session not cleared" }
        }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." + Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val parts = value.split('.', limit = 2)
        require(parts.size == 2)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_SESSION = "session"
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
