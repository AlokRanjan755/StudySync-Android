package com.studysync.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

class StudyApiException(
    val status: Int,
    override val message: String,
    val fields: Map<String, String> = emptyMap(),
) : Exception(message)

private const val PRODUCTION_ORIGIN = "https://studysync-vercel.vercel.app"
private const val SESSION_COOKIE = "__Host-studysync"
private const val MAX_BODY_BYTES = 64 * 1024
private const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
private val origin = PRODUCTION_ORIGIN.toHttpUrl()
private val jsonType = "application/json; charset=utf-8".toMediaType()
private val route = Regex("/[a-z0-9_-]+(?:/[a-z0-9_-]+)*")
private val compactToken = Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")
private val bodyMethods = setOf("POST", "PUT", "PATCH")
private val signInRoutes = setOf("/auth/login", "/auth/register", "/auth/demo")

internal fun studyEndpoint(path: String, method: String): String {
    val endpoint = path.substringBefore('?')
    val query = path.substringAfter('?', "")
    val timetableWrite = method in setOf("POST", "PUT") &&
        (endpoint == "/timetable" || endpoint.startsWith("/timetable/"))
    require(route.matches(endpoint))
    require('?' !in path || (query == "allowOverlap=true" && timetableWrite))
    return "$PRODUCTION_ORIGIN/api$path"
}

internal data class StudySession(val token: String, val expiresAt: Long) {
    fun isActive(now: Long = System.currentTimeMillis()): Boolean = expiresAt > now
}

internal fun parseSessionCookie(header: String): StudySession? {
    val cookie = Cookie.parse(origin, header) ?: return null
    if (
        cookie.name != SESSION_COOKIE || !cookie.secure || !cookie.httpOnly ||
        !cookie.hostOnly || cookie.path != "/" || !cookie.persistent ||
        cookie.value.length > 2048 || !compactToken.matches(cookie.value)
    ) return null
    return StudySession(cookie.value, cookie.expiresAt).takeIf { it.isActive() }
}

class StudyApi(context: Context) {
    private val state = synchronized(sharedLock) {
        sharedSession ?: SessionState(context.applicationContext).also { sharedSession = it }
    }

    fun hasSession(): Boolean = state.snapshot().session != null

    fun clearSession() = state.clear()

    suspend fun call(path: String, method: String = "GET", body: JSONObject? = null): Any? {
        require(method in setOf("GET", "POST", "PUT", "PATCH", "DELETE"))
        require(body == null || method in bodyMethods)
        val url = studyEndpoint(path, method)
        val payload = if (method in bodyMethods) {
            val encoded = (body?.toString() ?: "{}").toByteArray(Charsets.UTF_8)
            if (encoded.size > MAX_BODY_BYTES) {
                throw StudyApiException(413, "The request is too large")
            }
            object : RequestBody() {
                override fun contentType() = jsonType
                override fun contentLength() = encoded.size.toLong()
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) {
                    sink.write(encoded)
                }
            }
        } else {
            null
        }
        val snapshot = state.snapshot()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .method(method, payload)
            .apply {
                snapshot.session?.let { header("Cookie", "$SESSION_COOKIE=${it.token}") }
            }
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(
                        StudyApiException(0, "Couldn’t reach StudySync. Check your connection and try again"),
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = response.use {
                        if (!continuation.isActive) return
                        try {
                            Result.success(readResponse(response, path.substringBefore('?'), snapshot))
                        } catch (error: StudyApiException) {
                            Result.failure(error)
                        } catch (_: IOException) {
                            Result.failure(StudyApiException(0, "The connection was interrupted. Try again"))
                        } catch (_: JSONException) {
                            Result.failure(StudyApiException(502, "StudySync returned an unreadable response"))
                        }
                    }
                    result.fold(continuation::resume, continuation::resumeWithException)
                }
            })
        }
    }

    private fun readResponse(response: Response, path: String, snapshot: SessionState.Snapshot): Any? {
        val status = response.code
        if (!response.isSuccessful) {
            state.accept(path, status, snapshot, emptyList())
            val fallback = when (status) {
                401 -> "Sign in to continue"
                403 -> "This action is unavailable for your account"
                429 -> "Too many attempts. Try again later"
                else -> "StudySync couldn’t complete the request"
            }
            val details = try {
                readJson(response) as? JSONObject
            } catch (_: JSONException) {
                null
            } catch (_: StudyApiException) {
                null
            }
            val fields = details?.optJSONObject("fields")
            throw StudyApiException(
                status,
                details?.optString("message")?.publicMessage() ?: fallback,
                fields?.keys()?.asSequence()?.mapNotNull { key ->
                    fields.optString(key).publicMessage()?.let { key to it }
                }?.toMap().orEmpty(),
            )
        }
        val payload = if (status == 204) null else readJson(response)
            ?: throw StudyApiException(502, "StudySync returned an unreadable response")
        state.accept(path, status, snapshot, response.headers("Set-Cookie"))
        return payload
    }

    private fun readJson(response: Response): Any? {
        val body = response.body ?: return null
        val type = body.contentType()
        if (type?.type != "application" || type.subtype != "json") return null
        val source = body.source()
        if (body.contentLength() > MAX_RESPONSE_BYTES || source.request(MAX_RESPONSE_BYTES + 1)) {
            throw StudyApiException(502, "The StudySync response is too large")
        }
        val tokener = JSONTokener(source.readUtf8())
        val value = tokener.nextValue()
        if (tokener.nextClean() != '\u0000') return null
        return value.takeIf { it is JSONObject || it is JSONArray }
    }

    private companion object {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(25, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
        val sharedLock = Any()
        var sharedSession: SessionState? = null
    }
}

private fun String.publicMessage(): String? =
    trim().takeIf { it.isNotEmpty() && it.length <= 240 && it.none(Char::isISOControl) }

private class SessionState(context: Context) {
    data class Snapshot(val session: StudySession?, val revision: Long)

    private val lock = Any()
    private val vault = SessionVault(context)
    private var loaded = false
    private var session: StudySession? = null
    private var revision = 0L

    fun snapshot(): Snapshot = synchronized(lock) {
        if (!loaded) {
            session = vault.read()
            loaded = true
        }
        if (session?.isActive() == false) replace(null)
        Snapshot(session, revision)
    }

    fun clear() = synchronized(lock) { replace(null) }

    fun accept(path: String, status: Int, snapshot: Snapshot, cookies: List<String>) {
        synchronized(lock) {
            if (snapshot.revision != revision) {
                throw StudyApiException(0, "Your session changed. Try again")
            }
            if (status == 401 && !path.startsWith("/auth/") && snapshot.session != null) {
                replace(null)
            }
            if (status !in 200..299) return
            when {
                path == "/auth/logout" -> replace(null)
                path in signInRoutes || path == "/account/password" -> {
                    val session = cookies.lastOrNull { it.startsWith("$SESSION_COOKIE=") }
                        ?.let(::parseSessionCookie)
                    if (session == null) {
                        replace(null)
                        throw StudyApiException(502, "StudySync couldn’t establish a secure session")
                    }
                    replace(session)
                }
            }
        }
    }

    private fun replace(next: StudySession?) {
        session = next
        loaded = true
        revision++
        vault.write(next)
    }
}

private class SessionVault(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "studysync-session"))

    fun read(): StudySession? = storageAccess(null) {
        val bytes = file.openRead().use { input ->
            val size = input.channel.size()
            val minimum = IV_BYTES + TAG_BYTES + Long.SIZE_BYTES + 1
            if (size in minimum.toLong()..MAX_FILE_BYTES.toLong()) {
                ByteArray(size.toInt()).also(DataInputStream(input)::readFully)
            } else {
                null
            }
        }
        if (bytes == null) {
            file.delete()
            return@storageAccess null
        }
        val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey
        if (key == null) {
            file.delete()
            return@storageAccess null
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, bytes, 0, IV_BYTES))
        val plaintext = ByteBuffer.wrap(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
        val expiresAt = plaintext.long
        val token = ByteArray(plaintext.remaining()).also(plaintext::get).toString(Charsets.UTF_8)
        val session = StudySession(token, expiresAt)
            .takeIf { it.isActive() && compactToken.matches(it.token) }
        if (session == null) file.delete()
        session
    }

    fun write(session: StudySession?) {
        if (session == null) {
            file.delete()
            return
        }
        storageAccess(Unit) {
            val key = (keyStore().getKey(KEY_ALIAS, null) as? SecretKey) ?: KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES, KEY_PROVIDER)
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                            KEY_ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build(),
                    )
                }.generateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val token = session.token.toByteArray(Charsets.UTF_8)
            val contents = ByteBuffer.allocate(Long.SIZE_BYTES + token.size)
                .putLong(session.expiresAt).put(token).array()
            val stream = file.startWrite()
            try {
                stream.write(cipher.iv + cipher.doFinal(contents))
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEY_PROVIDER).apply { load(null) }

    private inline fun <T> storageAccess(fallback: T, action: () -> T): T = try {
        action()
    } catch (_: IOException) {
        file.delete()
        fallback
    } catch (_: GeneralSecurityException) {
        file.delete()
        fallback
    } catch (_: ProviderException) {
        file.delete()
        fallback
    }

    private companion object {
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        const val MAX_FILE_BYTES = 4096
        const val KEY_ALIAS = "studysync.session.v1"
        const val KEY_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
