package com.studysync.android

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val GEMINI_ENDPOINT =
    "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
private const val GEMINI_PROXY_ENDPOINT = "https://studysync-vercel.vercel.app/api/gemini"
private const val GEMINI_PROXY_UPLOAD_SESSION_ENDPOINT =
    "https://studysync-vercel.vercel.app/api/gemini/upload-session"
private const val MAX_UPLOAD_BYTES = 5 * 1024 * 1024
private const val MAX_PROXY_UPLOAD_BYTES = 3 * 1024 * 1024
private const val MAX_GEMINI_RESPONSE_BYTES = 2L * 1024 * 1024

internal fun validateGeminiUploadUrl(rawUrl: String): String? {
    val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return null
    if (parsed.scheme != "https") return null
    if (parsed.host != "generativelanguage.googleapis.com") return null
    if (!parsed.encodedPath.startsWith("/upload/")) return null
    if (parsed.queryParameter("key") != null) return null
    return parsed.toString()
}

internal class GeminiClient(private val context: Context) {
    private val keyVault = GeminiKeyVault(context.applicationContext)
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun hasApiKey(): Boolean = keyVault.read() != null
    fun saveApiKey(apiKey: String) = keyVault.write(apiKey.trim().takeIf(String::isNotEmpty))
    fun clearApiKey() = keyVault.write(null)

    suspend fun generateStudyPlan(
        fileUri: Uri,
        zone: ZoneId,
        subjects: List<JSONObject>,
        timetableSlots: List<TimetableSlot> = emptyList(),
        now: ZonedDateTime = ZonedDateTime.now(zone),
    ): StudyPlanResult {
        val doc = readInlineDocument(fileUri)
        val subjectContext = subjects.joinToString(", ") {
            "${it.text("code")} ${it.text("name")}".trim()
        }.ifBlank { "none added yet" }
        val timetableContext = formatTimetableSlots(timetableSlots)
        val prompt = buildString {
            appendLine("You are an academic study planner inside StudySync.")
            appendLine("Current local time: $now (time zone: ${zone.id}).")
            appendLine("Student's current subjects: $subjectContext.")
            if (timetableContext.isNotBlank()) {
                appendLine("Student's recurring weekly timetable (avoid overlapping unless unavoidable): $timetableContext.")
            }
            appendLine("Inspect the attached PDF or image.")
            appendLine("Determine if it is an exam schedule / date sheet / exam syllabus OR a class/study timetable.")
            appendLine("If the file is unrelated (not an exam schedule/syllabus or timetable), blank, or unreadable so you cannot comprehend a study plan from it, set recognized=false, documentKind=\"unknown\", goals=[], and explain why in errorMessage.")
            appendLine("Otherwise set recognized=true, documentKind=\"exam_schedule\" or \"timetable\", and generate concrete study goals starting from today (${now.toLocalDate()}) or upcoming dates in local time (YYYY-MM-DDTHH:mm).")
            appendLine("Each goal must have a clear title, a detailed actionable goal description (topics/chapters/tasks to finish), startsAt, endsAt, optional subjectHint, estimatedMinutes, and deadline (for exam dates if present).")
            appendLine("Leave reasonable spacing between study blocks when deadlines allow so breaks of 10 minutes to 2 hours fit, unless deadlines are too tight to allow breaks.")
        }
        val responseText = callGemini(prompt, studyPlanSchema(), doc)
        return parseGeminiPlanResponse(responseText, zone, now)
    }

    suspend fun remakeStudyPlanAroundTimetable(
        currentPlan: StudyPlanResult,
        timetableSlots: List<TimetableSlot>,
        zone: ZoneId,
        now: ZonedDateTime = ZonedDateTime.now(zone),
    ): StudyPlanResult {
        val completedGoals = currentPlan.goals.filter { it.completed }
        val pendingGoals = currentPlan.goals.filter { !it.completed }
        if (pendingGoals.isEmpty()) return currentPlan
        val timetableContext = formatTimetableSlots(timetableSlots)
        val goalsJson = JSONArray(
            pendingGoals.map { goal ->
                obj(
                    "title" to goal.title,
                    "goal" to goal.goal,
                    "subjectHint" to goal.subjectHint,
                    "startsAt" to localStamp(goal.startsAt, zone, "yyyy-MM-dd'T'HH:mm"),
                    "endsAt" to localStamp(goal.endsAt, zone, "yyyy-MM-dd'T'HH:mm"),
                    "deadline" to goal.deadline,
                )
            },
        )
        val prompt = buildString {
            appendLine("You are rescheduling a student's study plan in StudySync to avoid collisions with their weekly class timetable.")
            appendLine("Current local time: $now (time zone: ${zone.id}).")
            appendLine("Recurring weekly class timetable (1=Monday .. 7=Sunday): $timetableContext")
            appendLine("Existing study goals that need to fit cleanly around the timetable: $goalsJson")
            appendLine("Return recognized=true and documentKind=\"${currentPlan.documentKind.ifBlank { "study_plan" }}\" with every goal rescheduled into free time outside all recurring class windows (in YYYY-MM-DDTHH:mm local time).")
            appendLine("Keep each goal's title and detailed goal text, and leave room for 10-minute to 2-hour breaks when deadlines allow.")
        }
        val responseText = callGemini(prompt, studyPlanSchema(), doc = null)
        val remade = parseGeminiPlanResponse(responseText, zone, now)
        val safePending = rescheduleAroundTimetable(remade.goals, timetableSlots, zone, remade.documentKind)
        return safePending.copy(
            goals = (completedGoals + safePending.goals).sortedBy { java.time.Instant.parse(it.startsAt) },
        )
    }

    private fun formatTimetableSlots(slots: List<TimetableSlot>): String =
        slots.joinToString("; ") {
            "Day ${it.weekday} ${it.start}-${it.end}: ${it.subjectName}"
        }

    suspend fun extractExams(
        fileUri: Uri,
        zone: ZoneId,
        subjects: List<JSONObject>,
        now: ZonedDateTime = ZonedDateTime.now(zone),
    ): List<ExtractedExam> {
        val doc = readInlineDocument(fileUri)
        val subjectContext = subjects.joinToString(", ") {
            "${it.text("code")} ${it.text("name")}".trim()
        }.ifBlank { "none added yet" }
        val prompt = buildString {
            appendLine("You are extracting an exam schedule for StudySync.")
            appendLine("Current local time: $now (time zone: ${zone.id}).")
            appendLine("Student's subjects: $subjectContext.")
            appendLine("Inspect the attached PDF or image and extract all scheduled exams/assessments.")
            appendLine("If the document is not an exam schedule/date sheet or is too unclear to comprehend exam dates and subjects, set recognized=false, exams=[], and explain why in errorMessage.")
            appendLine("For each exam provide: title, type (one of Quiz, Midterm, Final, Practical, Other), startsAt in local YYYY-MM-DDTHH:mm, duration in minutes (5..720), estimatedPrepMinutes (5..2400), location (empty if not listed), syllabus/topics, subjectName, and subjectCode.")
        }
        val responseText = callGemini(prompt, examSchema(), doc)
        return parseGeminiExamsResponse(responseText, zone)
    }

    suspend fun extractTimetable(
        fileUri: Uri,
        zone: ZoneId,
        subjects: List<JSONObject>,
    ): List<ExtractedTimetableEntry> {
        val doc = readInlineDocument(fileUri)
        val subjectContext = subjects.joinToString(", ") {
            "${it.text("code")} ${it.text("name")}".trim()
        }.ifBlank { "none added yet" }
        val prompt = buildString {
            appendLine("You are extracting a weekly class timetable for StudySync.")
            appendLine("Time zone: ${zone.id}. Student's subjects: $subjectContext.")
            appendLine("Inspect the attached PDF or image and extract every recurring weekly class slot.")
            appendLine("If the document is not a class timetable or cannot be comprehended into days, times, and subjects, set recognized=false, classes=[], and explain why in errorMessage.")
            appendLine("For each class provide: weekday (1=Monday .. 7=Sunday), start (24-hour HH:mm), end (24-hour HH:mm after start), type (one of Lecture, Tutorial, Lab), location, faculty, subjectName, and subjectCode.")
        }
        val responseText = callGemini(prompt, timetableSchema(), doc)
        return parseGeminiTimetableResponse(responseText)
    }

    private data class InlineDocument(
        val mimeType: String,
        val displayName: String,
        val bytes: ByteArray,
    ) {
        fun toBase64(): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private suspend fun readInlineDocument(uri: Uri): InlineDocument = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri)
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment ?: "document"
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_UPLOAD_BYTES) {
                    throw GeminiPlanException("This file is larger than 5 MB. Please choose a smaller PDF or image.")
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } ?: throw GeminiPlanException("Couldn't read the selected file.")

        if (bytes.isEmpty()) throw GeminiPlanException("The selected file is empty.")
        val mime = detectSupportedDocumentMime(rawMime, displayName, bytes)
            ?: throw GeminiPlanException("Please select a PDF or image file for your exam schedule or timetable.")
        InlineDocument(mime, displayName, bytes)
    }

    private suspend fun callGemini(
        prompt: String,
        schema: JSONObject,
        doc: InlineDocument?,
    ): String {
        val personalKey = keyVault.read()
        try {
            return callViaProxy(prompt, schema, doc)
        } catch (proxyError: ProxyUnavailableException) {
            if (personalKey == null) {
                throw GeminiPlanException(
                    proxyError.message
                        ?: "Universal Gemini service is not enabled on the server yet. Deploy /api/gemini with GEMINI_API_KEY on Vercel, or add your Gemini API key in Settings.",
                )
            }
        }

        val directKey = personalKey
            ?: throw GeminiPlanException("Add your Gemini API key in Settings to process files.")
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (doc != null) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", doc.mimeType).put("data", doc.toBase64()),
                ),
            )
        }
        val directPayload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("responseSchema", schema)
                    .put("temperature", 0.2),
            )
        return postJson(
            url = GEMINI_ENDPOINT,
            bodyJson = directPayload,
            apiKey = directKey,
            parse = ::extractTextFromGeminiResponse,
        )
    }

    private suspend fun callViaProxy(
        prompt: String,
        schema: JSONObject,
        doc: InlineDocument?,
    ): String {
        val proxyPayload = JSONObject()
            .put("prompt", prompt)
            .put("schema", schema)
        if (doc == null) {
            return postJson(
                url = GEMINI_PROXY_ENDPOINT,
                bodyJson = proxyPayload,
                apiKey = null,
                parse = ::extractTextFromProxyResponse,
            )
        }
        if (doc.bytes.size <= MAX_PROXY_UPLOAD_BYTES) {
            proxyPayload
                .put("mimeType", doc.mimeType)
                .put("data", doc.toBase64())
            return postJson(
                url = GEMINI_PROXY_ENDPOINT,
                bodyJson = proxyPayload,
                apiKey = null,
                parse = ::extractTextFromProxyResponse,
            )
        }

        // Files between 3 MB and 5 MB exceed Vercel's 4.5 MB request body limit when Base64-encoded,
        // so start a Gemini Files API resumable session on Vercel, upload bytes directly to Google,
        // then send only the fileUri back through /api/gemini.
        val sessionBody = JSONObject()
            .put("mimeType", doc.mimeType)
            .put("byteLength", doc.bytes.size)
            .put("displayName", doc.displayName)
        val rawUploadUrl = postJson(
            url = GEMINI_PROXY_UPLOAD_SESSION_ENDPOINT,
            bodyJson = sessionBody,
            apiKey = null,
            parse = ::extractUploadSessionUrl,
        )
        val uploadUrl = validateGeminiUploadUrl(rawUploadUrl)
            ?: throw GeminiPlanException("Server returned an invalid Gemini upload URL.")
        val uploadedFileUri = uploadToGeminiSession(uploadUrl, doc)
        proxyPayload
            .put("mimeType", doc.mimeType)
            .put("fileUri", uploadedFileUri)
        return postJson(
            url = GEMINI_PROXY_ENDPOINT,
            bodyJson = proxyPayload,
            apiKey = null,
            parse = ::extractTextFromProxyResponse,
        )
    }

    private suspend fun postJson(
        url: String,
        bodyJson: JSONObject,
        apiKey: String?,
        parse: (Response) -> String,
    ): String {
        val encoded = bodyJson.toString().toByteArray(Charsets.UTF_8)
        val body = object : RequestBody() {
            override fun contentType() = jsonType
            override fun contentLength() = encoded.size.toLong()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                sink.write(encoded)
            }
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .apply {
                if (apiKey != null) header("x-goog-api-key", apiKey)
            }
            .post(body)
            .build()
        return executeRequest(request, parse)
    }

    private suspend fun uploadToGeminiSession(
        uploadUrl: String,
        doc: InlineDocument,
    ): String {
        val mediaType = doc.mimeType.toMediaType()
        val body = object : RequestBody() {
            override fun contentType() = mediaType
            override fun contentLength() = doc.bytes.size.toLong()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                sink.write(doc.bytes)
            }
        }
        val request = Request.Builder()
            .url(uploadUrl)
            .header("Accept", "application/json")
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(body)
            .build()
        return executeRequest(request, ::extractUploadedFileUri)
    }

    private suspend fun executeRequest(
        request: Request,
        parse: (Response) -> String,
    ): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(
                    GeminiPlanException("Couldn't reach Gemini service. Check your internet connection and try again."),
                )
            }

            override fun onResponse(call: Call, response: Response) {
                val result = response.use {
                    if (!continuation.isActive) return
                    try {
                        Result.success(parse(response))
                    } catch (error: Exception) {
                        when (error) {
                            is ProxyUnavailableException, is GeminiPlanException -> Result.failure(error)
                            is IOException -> Result.failure(GeminiPlanException("The connection was interrupted. Try again."))
                            is JSONException -> Result.failure(GeminiPlanException("Gemini returned an unreadable response."))
                            else -> Result.failure(error)
                        }
                    }
                }
                result.fold(continuation::resume, continuation::resumeWithException)
            }
        })
    }

    private fun extractUploadSessionUrl(response: Response): String {
        val raw = readBoundedBody(response, "Gemini proxy returned an empty response.")
        if (response.code in setOf(401, 404, 503)) {
            throw ProxyUnavailableException(
                "Large files (> 3 MB, up to 5 MB) need /api/gemini/upload-session on Vercel, or add your own Gemini API key in Settings.",
            )
        }
        if (response.code == 413) {
            throw ProxyUnavailableException(
                "Upload session request was rejected as too large by the server. Add your own Gemini API key in Settings.",
            )
        }
        if (!response.isSuccessful) {
            val message = runCatching { JSONObject(raw).optString("message").trim() }.getOrDefault("")
            throw GeminiPlanException(
                message.ifBlank { "Couldn't start file upload on the server (HTTP ${response.code})." },
            )
        }
        val uploadUrl = runCatching { JSONObject(raw).optString("uploadUrl").trim() }.getOrDefault("")
        if (uploadUrl.isEmpty()) {
            throw GeminiPlanException("Server didn't return a Gemini upload URL.")
        }
        return uploadUrl
    }

    private fun extractUploadedFileUri(response: Response): String {
        val raw = readBoundedBody(response, "Gemini upload returned an empty response.")
        if (!response.isSuccessful) {
            val message = runCatching {
                JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")
            throw GeminiPlanException(
                message.ifBlank { "Couldn't upload this file to Gemini (HTTP ${response.code})." },
            )
        }
        val json = JSONObject(raw)
        val fileUri = json.optJSONObject("file")?.optString("uri").orEmpty()
            .ifBlank { json.optString("uri") }
            .trim()
        if (fileUri.isEmpty()) {
            throw GeminiPlanException("Gemini didn't return an uploaded file URI.")
        }
        return fileUri
    }

    private fun readBoundedBody(response: Response, emptyMessage: String): String {
        val body = response.body ?: throw GeminiPlanException(emptyMessage)
        val source = body.source()
        if (body.contentLength() > MAX_GEMINI_RESPONSE_BYTES || source.request(MAX_GEMINI_RESPONSE_BYTES + 1)) {
            throw GeminiPlanException("Gemini returned a response that was too large.")
        }
        return source.readUtf8()
    }

    private fun extractTextFromProxyResponse(response: Response): String {
        val raw = readBoundedBody(response, "Gemini proxy returned an empty response.")
        if (response.code in setOf(401, 404, 503)) {
            throw ProxyUnavailableException(
                "Universal Gemini service is not enabled on the server yet. Deploy /api/gemini with GEMINI_API_KEY on Vercel, or add your Gemini API key in Settings.",
            )
        }
        if (response.code == 413) {
            val serverMessage = runCatching { JSONObject(raw).optString("message").trim() }.getOrDefault("")
            throw ProxyUnavailableException(
                listOfNotNull(
                    serverMessage.ifBlank { "The PDF is too large for the server." },
                    "Raise the /api/gemini JSON body limit above 64 KB on Vercel (up to 4.4 MB), or add your Gemini API key in Settings.",
                ).joinToString(" "),
            )
        }
        if (!response.isSuccessful) {
            val message = runCatching { JSONObject(raw).optString("message").trim() }.getOrDefault("")
            val fallback = when (response.code) {
                429 -> "Too many Gemini requests. Please try again in a few minutes."
                else -> "StudySync couldn't process this file with Gemini (HTTP ${response.code})."
            }
            throw GeminiPlanException(message.ifBlank { fallback })
        }
        val text = runCatching { JSONObject(raw).optString("text").trim() }.getOrDefault("")
        if (text.isEmpty()) {
            throw GeminiPlanException("Gemini couldn't read any study schedule or timetable from this file.")
        }
        return text
    }

    private class ProxyUnavailableException(message: String? = null) : Exception(message)

    private fun extractTextFromGeminiResponse(response: Response): String {
        val raw = readBoundedBody(response, "Gemini returned an empty response.")
        if (!response.isSuccessful) {
            val message = runCatching {
                JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")
            val fallback = when (response.code) {
                400, 401, 403 -> "Gemini rejected the request or API key. Check your Gemini API key in Settings."
                429 -> "Gemini rate limit reached. Please try again in a moment."
                else -> "Gemini couldn't process this file (HTTP ${response.code})."
            }
            throw GeminiPlanException(message.takeIf { it.isNotBlank() && response.code !in setOf(401, 403) } ?: fallback)
        }
        val root = JSONObject(raw)
        val candidates = root.optJSONArray("candidates")
        val first = candidates?.optJSONObject(0)
        val parts = first?.optJSONObject("content")?.optJSONArray("parts")
        val text = (0 until (parts?.length() ?: 0))
            .mapNotNull { parts?.optJSONObject(it)?.optString("text") }
            .joinToString("")
            .trim()
        if (text.isEmpty()) {
            throw GeminiPlanException("Gemini couldn't read any study schedule or timetable from this file.")
        }
        return text
    }

    private fun studyPlanSchema(): JSONObject = JSONObject()
        .put("type", "OBJECT")
        .put(
            "properties",
            JSONObject()
                .put("recognized", JSONObject().put("type", "BOOLEAN"))
                .put("documentKind", JSONObject().put("type", "STRING"))
                .put("errorMessage", JSONObject().put("type", "STRING"))
                .put(
                    "goals",
                    JSONObject().put("type", "ARRAY").put(
                        "items",
                        JSONObject().put("type", "OBJECT").put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("subjectHint", JSONObject().put("type", "STRING"))
                                .put("goal", JSONObject().put("type", "STRING"))
                                .put("startsAt", JSONObject().put("type", "STRING"))
                                .put("endsAt", JSONObject().put("type", "STRING"))
                                .put("estimatedMinutes", JSONObject().put("type", "INTEGER"))
                                .put("deadline", JSONObject().put("type", "STRING")),
                        ).put("required", JSONArray().put("title").put("goal").put("startsAt").put("endsAt")),
                    ),
                ),
        )
        .put("required", JSONArray().put("recognized").put("documentKind").put("goals"))

    private fun examSchema(): JSONObject = JSONObject()
        .put("type", "OBJECT")
        .put(
            "properties",
            JSONObject()
                .put("recognized", JSONObject().put("type", "BOOLEAN"))
                .put("errorMessage", JSONObject().put("type", "STRING"))
                .put(
                    "exams",
                    JSONObject().put("type", "ARRAY").put(
                        "items",
                        JSONObject().put("type", "OBJECT").put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("type", JSONObject().put("type", "STRING"))
                                .put("startsAt", JSONObject().put("type", "STRING"))
                                .put("duration", JSONObject().put("type", "INTEGER"))
                                .put("estimatedPrepMinutes", JSONObject().put("type", "INTEGER"))
                                .put("location", JSONObject().put("type", "STRING"))
                                .put("syllabus", JSONObject().put("type", "STRING"))
                                .put("subjectName", JSONObject().put("type", "STRING"))
                                .put("subjectCode", JSONObject().put("type", "STRING")),
                        ).put("required", JSONArray().put("title").put("type").put("startsAt").put("subjectName")),
                    ),
                ),
        )
        .put("required", JSONArray().put("recognized").put("exams"))

    private fun timetableSchema(): JSONObject = JSONObject()
        .put("type", "OBJECT")
        .put(
            "properties",
            JSONObject()
                .put("recognized", JSONObject().put("type", "BOOLEAN"))
                .put("errorMessage", JSONObject().put("type", "STRING"))
                .put(
                    "classes",
                    JSONObject().put("type", "ARRAY").put(
                        "items",
                        JSONObject().put("type", "OBJECT").put(
                            "properties",
                            JSONObject()
                                .put("weekday", JSONObject().put("type", "INTEGER"))
                                .put("start", JSONObject().put("type", "STRING"))
                                .put("end", JSONObject().put("type", "STRING"))
                                .put("type", JSONObject().put("type", "STRING"))
                                .put("location", JSONObject().put("type", "STRING"))
                                .put("faculty", JSONObject().put("type", "STRING"))
                                .put("subjectName", JSONObject().put("type", "STRING"))
                                .put("subjectCode", JSONObject().put("type", "STRING")),
                        ).put("required", JSONArray().put("weekday").put("start").put("end").put("subjectName")),
                    ),
                ),
        )
        .put("required", JSONArray().put("recognized").put("classes"))

    private companion object {
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(90, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}

/**
 * Encrypts the user's Gemini API key with Android Keystore AES/GCM in noBackupFilesDir.
 */
private class GeminiKeyVault(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "studysync-gemini-key"))

    fun read(): String? = storageAccess(null) {
        val bytes = file.openRead().use { input ->
            val size = input.channel.size()
            if (size in (IV_BYTES + TAG_BYTES + 1L)..MAX_FILE_BYTES.toLong()) {
                ByteArray(size.toInt()).also(DataInputStream(input)::readFully)
            } else {
                null
            }
        } ?: run {
            file.delete()
            return@storageAccess null
        }
        val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey ?: run {
            file.delete()
            return@storageAccess null
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, bytes, 0, IV_BYTES))
        val plaintext = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
        plaintext.toString(Charsets.UTF_8).trim().takeIf(String::isNotEmpty)
    }

    fun write(apiKey: String?) {
        if (apiKey.isNullOrBlank()) {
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
            val contents = apiKey.trim().toByteArray(Charsets.UTF_8)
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
        const val MAX_FILE_BYTES = 2048
        const val KEY_ALIAS = "studysync.gemini.v1"
        const val KEY_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * Persists study goals and breaks per workspace in app-private noBackupFilesDir.
 */
internal class StudyGoalsStore(context: Context) {
    private val dir = File(context.noBackupFilesDir, "study-goals").apply { mkdirs() }

    fun load(scopeKey: String): StudyPlanResult {
        val file = AtomicFile(fileFor(scopeKey))
        val raw = runCatching {
            file.openRead().use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return StudyPlanResult(emptyList(), emptyList())
        return runCatching { StudyPlanResult.fromJson(JSONObject(raw)) }
            .getOrDefault(StudyPlanResult(emptyList(), emptyList()))
    }

    fun save(scopeKey: String, plan: StudyPlanResult) {
        val file = AtomicFile(fileFor(scopeKey))
        val bytes = plan.toJson().toString().toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun fileFor(scopeKey: String): File {
        val safe = scopeKey.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default" }
        return File(dir, "$safe.json")
    }
}
