package com.rioogino.timetracker

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import com.beust.klaxon.JsonObject
import com.rioogino.timetracker.model.Me
import com.rioogino.timetracker.model.Project
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import com.rioogino.timetracker.model.TogglTag
import com.rioogino.timetracker.model.UnconfirmedEntry
import com.rioogino.timetracker.model.toWholeSeconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface QuotaUpdateListener {
    /// Toggl counts requests about the user (`/me`) separately from requests about a workspace
    fun onQuotaUpdated(isPersonal: Boolean, remaining: Int, resetTimestamp: Instant?)
}

open class TogglApiException(message: String, val code: Int? = null) : Exception(message) {
    /// Toggl may have carried out the request, even though it failed
    open val mayHaveSucceeded: Boolean get() = code != null && code >= 500
}

/// The connection failed part-way through, so Toggl may or may not have carried out the request
class ConnectionLostException(message: String) : TogglApiException(message) {
    override val mayHaveSucceeded get() = true
}

/// By default, OkHttp sends a request again if the connection fails, which could create an entry twice
private class OneShotBody(private val body: RequestBody) : RequestBody() {
    override fun contentType() = body.contentType()
    override fun contentLength() = body.contentLength()
    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
    override fun isOneShot() = true
}

class BasicAuthInterceptor(user: String, password: String) :
    Interceptor {
    private val credentials: String

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val request: Request = chain.request()
        val authenticatedRequest = request.newBuilder()
            .header("Authorization", credentials).build()
        return chain.proceed(authenticatedRequest)
    }

    init {
        credentials = Credentials.basic(user, password)
    }
}

class ApiRequest(private val baseUrl: HttpUrl = TOGGL_API_URL.toHttpUrl()) {
    val authenticated: Boolean get() = apiKey != null

    var apiKey: String? = null
        set(value) {
            field = value
            client = value?.let { buildClient(it, "api_token") }
        }

    var defaultWorkspaceId: Int? = null

    private var client: OkHttpClient? = null
    var quotaListener: QuotaUpdateListener? = null

    var context: Context? = null

    private fun buildClient(user: String, password: String): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(BasicAuthInterceptor(user, password))
            .callTimeout(Duration.ofSeconds(30))
            .build()
    }

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun authenticate(email: String, password: String): Me? {
        Log.d(TAG, "Authenticate user")
        val body = execute(Request.Builder().url(url("me")).build(), buildClient(email, password))
        return TogglJson.parseMe(body)?.also {
            apiKey = it.apiToken
            defaultWorkspaceId = it.defaultWorkspaceId
        }
    }

    fun clearCredentials() {
        apiKey = null
        defaultWorkspaceId = null
    }

    suspend fun getStringTags(): List<String> {
        val body = get(url("me/tags"))
        return withContext(Dispatchers.Default) { TogglJson.parseTags(body) }
            .filter { it.workspaceId == defaultWorkspaceId }
            .map(TogglTag::name)
    }

    /// Includes archived projects, as entries can still be for them
    suspend fun getProjects(): List<Project> {
        val url = url("workspaces/${workspaceOf(null)}/projects").newBuilder()
            .addQueryParameter("active", "both")
            .addQueryParameter("per_page", "200")
            .build()
        val body = get(url)
        return withContext(Dispatchers.Default) { TogglJson.parseProjects(body) }
    }

    /// Archive or restore a project
    suspend fun setProjectActive(project: Project, active: Boolean): Project {
        val url = url("workspaces/${workspaceOf(null)}/projects/${project.id}")
        val body = send("PUT", url, JsonObject(mapOf("active" to active)).toJsonString())
        return TogglJson.parseProject(body) ?: throw TogglApiException(message(R.string.error_json_not_parsed))
    }

    /// Get entries which started from `startDate` until just before `endDate`
    suspend fun getTimeEntries(startDate: Instant, endDate: Instant): List<TimeEntry> {
        val url = url("me/time_entries").newBuilder()
            .addQueryParameter("start_date", startDate.toWholeSeconds().toString())
            .addQueryParameter("end_date", endDate.toWholeSeconds().toString())
            .build()
        val body = get(url)
        return withContext(Dispatchers.Default) { TogglJson.parseEntries(body) }
            .also { Log.d(TAG, "Retrieved ${it.count()} entries") }
    }

    private suspend fun getTimeEntry(id: Long): TimeEntry = readEntry(get(url("me/time_entries/$id")))

    suspend fun findCreatedEntry(unconfirmed: UnconfirmedEntry): TimeEntry? {
        val start = unconfirmed.entry.startTime.toWholeSeconds()
        return unconfirmed.findIn(getTimeEntries(start.minusSeconds(1), start.plusSeconds(2)))
    }

    suspend fun newTimeEntry(entry: TimeEntry): TimeEntry {
        val workspaceId = workspaceOf(entry)
        return readEntry(
            send("POST", url("workspaces/$workspaceId/time_entries"), TogglJson.createPayload(entry, workspaceId))
        )
    }

    /// Send the differences between `entry` and `original`. If `original` is null, sends everything.
    /// Null if there are no differences. Toggl can't turn a finished entry back into a running one
    suspend fun updateTimeEntry(entry: TimeEntry, original: TimeEntry?): TimeEntry? {
        val payload = TogglJson.updatePayload(entry, original) ?: return null
        return readEntry(send("PUT", entryUrl(entry), payload))
    }

    /// Stop a running entry. If it was already stopped elsewhere, its stop time is kept
    suspend fun stopTimeEntry(entry: TimeEntry): TimeEntry {
        return try {
            readEntry(send("PATCH", entryUrl(entry, "/stop"), ""))
        } catch (err: TogglApiException) {
            if (err.code != 409) throw err
            getTimeEntry(entry.id!!)
        }
    }

    suspend fun deleteEntry(entry: TimeEntry) {
        try {
            send("DELETE", entryUrl(entry), null)
        } catch (err: TogglApiException) {
            // Already deleted elsewhere
            if (err.code != 404 && err.code != 410) throw err
        }
    }

    private fun readEntry(body: String): TimeEntry =
        TogglJson.parseEntry(body) ?: throw TogglApiException(message(R.string.error_json_not_parsed))

    private fun workspaceOf(entry: TimeEntry?): Int = entry?.workspaceId ?: defaultWorkspaceId
        ?: throw TogglApiException(message(R.string.api_error_not_authorized))

    private fun url(path: String): HttpUrl = baseUrl.newBuilder().addPathSegments(path).build()

    private fun entryUrl(entry: TimeEntry, suffix: String = ""): HttpUrl =
        url("workspaces/${workspaceOf(entry)}/time_entries/${entry.id!!}$suffix")

    private suspend fun get(url: HttpUrl): String = send("GET", url, null)

    private suspend fun send(method: String, url: HttpUrl, json: String?): String {
        val client = client ?: throw TogglApiException(message(R.string.api_error_not_authorized))
        val body = json?.toRequestBody(jsonType)?.let { if (method == "POST") OneShotBody(it) else it }
        return execute(Request.Builder().url(url).method(method, body).build(), client)
    }

    private suspend fun execute(request: Request, client: OkHttpClient): String {
        Log.d(TAG, "${request.method} ${request.url}")
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(connectionError(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    // OkHttp only logs exceptions thrown here, so any which don't get passed on
                    // would leave the caller waiting forever
                    val body = try {
                        response.use(::readResponse)
                    } catch (e: IOException) {
                        return continuation.resumeWithException(connectionError(e))
                    } catch (e: Exception) {
                        return continuation.resumeWithException(e)
                    }
                    continuation.resume(body)
                }
            })
        }
    }

    private fun connectionError(e: IOException): TogglApiException {
        Log.e(TAG, "Connection error", e)
        return when (e) {
            is UnknownHostException, is ConnectException ->
                TogglApiException(message(R.string.api_error_server_connection_failed))
            else -> ConnectionLostException(message(R.string.api_error_connection_lost))
        }
    }

    private fun readResponse(response: Response): String {
        updateQuota(response)
        val body = response.body.string()
        if (response.isSuccessful) return body

        Log.e(TAG, "Error ${response.code} from ${response.request.method} ${response.request.url}: $body")
        val message = when (response.code) {
            401 -> message(R.string.api_error_not_authorized)
            402 -> message(R.string.api_error_quota_exceeded)
            403 -> response.header("x-remaining-login-attempts")?.toIntOrNull()?.let {
                context?.resources?.getQuantityString(
                    R.plurals.api_error_invalid_credentials_x_attempts_left, it, it
                )
            } ?: message(R.string.api_error_invalid_credentials)
            429 -> message(R.string.api_error_rate_limit)
            else -> message(R.string.api_error_http_code, response.code, body)
        }
        throw TogglApiException(message, response.code)
    }

    private fun updateQuota(response: Response) {
        val remaining = response.header("X-Toggl-Quota-Remaining")?.toIntOrNull() ?: return
        val resetsIn = response.header("X-Toggl-Quota-Resets-In")?.toLongOrNull()
        quotaListener?.onQuotaUpdated(
            isPersonal = "me" in response.request.url.pathSegments,
            remaining = remaining,
            resetTimestamp = resetsIn?.let { Instant.now().plusSeconds(it) }
        )
    }

    private fun message(@StringRes id: Int, vararg args: Any): String =
        context?.getString(id, *args) ?: "Toggl API error"

    companion object {
        private const val TAG = "ApiRequest"
        const val TOGGL_API_URL = "https://api.track.toggl.com/api/v9/"
    }
}
