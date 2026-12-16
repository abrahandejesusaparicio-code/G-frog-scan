package com.gfrog.scan

import android.content.Context
import android.content.pm.ApplicationInfo
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Talks to the university's Moodle through its mobile web-service API, the same one the
 * official Moodle app uses. The password is sent once to get a session token; only the
 * token is kept, encrypted with a key that never leaves this phone.
 *
 * ULatina's server forgets to send one certificate of its chain; it is bundled in
 * res/raw and trusted for that host only (res/xml/network_security_config.xml).
 */
object MoodleSite {
    const val URL = "https://moodle.ulatina.edu.pa"
    fun assignmentLink(cmid: Int) = "$URL/mod/assign/view.php?id=$cmid"
}

class MoodleException(message: String, val sessionExpired: Boolean = false) : Exception(message)

data class Course(
    val id: Int,
    val name: String,
    val shortName: String,
    val start: Long,
    val end: Long,
    val lastAccess: Long,
)

data class Assignment(
    val id: Int,
    val cmid: Int,
    val courseId: Int,
    val name: String,
    val opens: Long,
    val due: Long,
    val cutoff: Long,
    val acceptsFiles: Boolean,
    val acceptsText: Boolean,
    /** 0 = no limit set on the assignment */
    val maxFiles: Int,
    val maxBytes: Long,
    /** Moodle's accepted types list ("" = anything), e.g. ".pdf,.docx" or "document" */
    val fileTypes: String,
    /** true when saving leaves a draft and a separate "submit for grading" is needed */
    val drafts: Boolean,
    val statement: String?,
    val team: Boolean,
) {
    val link get() = MoodleSite.assignmentLink(cmid)

    /** null if a PDF is fine, else why not. */
    fun pdfProblem(): String? {
        if (!acceptsFiles) return "This assignment doesn't take files"
        val t = fileTypes.lowercase().replace(" ", "")
        if (t.isEmpty() || t == "*") return null
        val ok = t.split(',', ';').any { it in setOf(".pdf", "pdf", "application/pdf", "document", "*") }
        return if (ok) null else "Only accepts: $fileTypes"
    }
}

data class RemoteFile(val name: String, val url: String, val size: Long)

data class SubmissionStatus(
    /** new, draft, submitted, reopened */
    val status: String,
    val files: List<RemoteFile>,
    val canEdit: Boolean,
    val canSubmit: Boolean,
    val locked: Boolean,
    val graded: Boolean,
    val extensionDue: Long,
    /** When the submission was last saved (unix seconds), 0 if never. */
    val submittedAt: Long = 0,
) {
    val submitted get() = status == "submitted"
}

data class SiteInfo(val userId: Int, val fullName: String, val maxUpload: Long, val uploadsAllowed: Boolean, val functions: Set<String>)

/** What the screens need from Moodle. [MoodleClient] is the real one, [DemoMoodle] fakes it for testing. */
interface MoodleApi {
    suspend fun siteInfo(): SiteInfo
    suspend fun courses(userId: Int): List<Course>
    /** Courses Moodle itself files under "In progress"; null if the server doesn't offer that. */
    suspend fun inProgress(): Set<Int>?
    suspend fun assignments(courseIds: List<Int>): List<Assignment>
    suspend fun status(assignId: Int): SubmissionStatus
    /** Puts a file in a draft area (new one when [itemId] is 0) and returns the area's id. */
    suspend fun upload(name: String, bytes: Long, open: () -> java.io.InputStream, itemId: Long, progress: (Float) -> Unit): Long
    suspend fun download(url: String): ByteArray
    suspend fun saveSubmission(assignId: Int, itemId: Long)
    suspend fun submitForGrading(assignId: Int, acceptStatement: Boolean)
}

object Moodle {
    private const val UA = "MoodleMobile"

    suspend fun login(context: Context, user: String, password: String, remember: Boolean = true): MoodleApi {
        if (isDebug(context) && user.trim() == "demo" && password == "demo") {
            TokenVault.save(context, DemoMoodle.TOKEN)
            if (remember) TokenVault.saveLogin(context, user.trim(), password) else TokenVault.forgetLogin(context)
            return DemoMoodle()
        }
        val json = withContext(Dispatchers.IO) {
            postForm("/login/token.php", listOf("username" to user.trim(), "password" to password, "service" to "moodle_mobile_app"))
        }
        val o = JSONObject(json)
        val token = o.optString("token")
        if (token.isEmpty()) {
            val code = o.optString("errorcode")
            throw MoodleException(
                when (code) {
                    "invalidlogin" -> "That ID or password isn't right."
                    "enablewsdescription", "servicenotavailable" -> "This Moodle doesn't let apps log in."
                    else -> o.optString("error").ifBlank { "Couldn't log in." }
                }
            )
        }
        TokenVault.save(context, token)
        if (remember) TokenVault.saveLogin(context, user.trim(), password) else TokenVault.forgetLogin(context)
        return MoodleClient(token)
    }

    /** Logs in again with the saved ID and password, when the session ran out. null if none saved or it failed. */
    suspend fun relogin(context: Context): MoodleApi? {
        val (u, p) = TokenVault.savedLogin(context) ?: return null
        return runCatching { login(context, u, p, remember = true) }.getOrNull()
    }

    /** The saved session, if any. */
    fun restore(context: Context): MoodleApi? {
        val t = TokenVault.load(context) ?: return null
        return if (t == DemoMoodle.TOKEN) { if (isDebug(context)) DemoMoodle() else null } else MoodleClient(t)
    }

    /** [forget] also deletes the saved ID and password. */
    fun logout(context: Context, forget: Boolean) = TokenVault.clear(context, forget)

    private fun isDebug(context: Context) = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    internal fun open(path: String): HttpURLConnection =
        (URL(MoodleSite.URL + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", UA)
        }

    internal fun postForm(path: String, form: List<Pair<String, String>>): String {
        val body = form.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }
            .toByteArray()
        val conn = open(path)
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            return readBody(conn)
        } catch (e: javax.net.ssl.SSLException) {
            throw MoodleException("Secure connection to Moodle failed: ${e.message}")
        } catch (e: IOException) {
            throw MoodleException("Can't reach Moodle. Check your internet.")
        } finally {
            conn.disconnect()
        }
    }

    internal fun readBody(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw MoodleException("Moodle answered $code")
        return text
    }
}

/** Moodle's form encoding for arrays and objects: courseids[0]=1, options[0][name]=x. */
private fun flatten(prefix: String, value: Any?, out: MutableList<Pair<String, String>>) {
    when (value) {
        null -> {}
        is List<*> -> value.forEachIndexed { i, v -> flatten("$prefix[$i]", v, out) }
        is Map<*, *> -> value.forEach { (k, v) -> flatten(if (prefix.isEmpty()) "$k" else "$prefix[$k]", v, out) }
        is Boolean -> out += prefix to if (value) "1" else "0"
        else -> out += prefix to value.toString()
    }
}

class MoodleClient(private val token: String) : MoodleApi {

    private suspend fun call(fn: String, params: Map<String, Any?> = emptyMap()): Any = withContext(Dispatchers.IO) {
        val form = mutableListOf("wstoken" to token, "wsfunction" to fn, "moodlewsrestformat" to "json")
        flatten("", params, form)
        val text = Moodle.postForm("/webservice/rest/server.php", form)
        val v: Any = when {
            text.isBlank() || text == "null" -> JSONObject()
            text.trimStart().startsWith("[") -> JSONArray(text)
            text.trimStart().startsWith("{") -> JSONObject(text)
            else -> throw MoodleException("$fn: Moodle sent something unexpected")
        }
        if (v is JSONObject && (v.has("exception") || v.has("errorcode"))) {
            val code = v.optString("errorcode")
            if (code == "invalidtoken" || code == "accessexception" && v.optString("message").contains("token", true))
                throw MoodleException("Your Moodle session expired. Log in again.", sessionExpired = true)
            throw MoodleException(v.optString("message").ifBlank { code })
        }
        v
    }

    private suspend fun obj(fn: String, params: Map<String, Any?> = emptyMap()) = call(fn, params) as? JSONObject ?: JSONObject()
    private suspend fun arr(fn: String, params: Map<String, Any?> = emptyMap()) = call(fn, params) as? JSONArray ?: JSONArray()

    override suspend fun siteInfo(): SiteInfo {
        val o = obj("core_webservice_get_site_info")
        val fns = o.optJSONArray("functions")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("name") }.toSet() }.orEmpty()
        return SiteInfo(
            userId = o.getInt("userid"),
            fullName = o.optString("fullname"),
            maxUpload = o.optLong("usermaxuploadfilesize", -1),
            uploadsAllowed = o.optBoolean("uploadfiles", o.optInt("uploadfiles", 1) == 1),
            functions = fns,
        )
    }

    override suspend fun courses(userId: Int): List<Course> {
        val a = arr("core_enrol_get_users_courses", mapOf("userid" to userId))
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Course(
                id = it.getInt("id"),
                name = readableCourse(it.optString("fullname").ifBlank { it.optString("shortname") }.htmlDecoded()),
                shortName = it.optString("shortname"),
                start = it.optLong("startdate"),
                end = it.optLong("enddate"),
                lastAccess = it.optLong("lastaccess"),
            )
        }
    }

    override suspend fun inProgress(): Set<Int>? = runCatching {
        val o = obj("core_course_get_enrolled_courses_by_timeline_classification", mapOf("classification" to "inprogress", "limit" to 0))
        val a = o.optJSONArray("courses") ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it).getInt("id") }.toSet()
    }.getOrElse { if (it is MoodleException && it.sessionExpired) throw it else null }

    override suspend fun assignments(courseIds: List<Int>): List<Assignment> {
        if (courseIds.isEmpty()) return emptyList()
        val o = obj("mod_assign_get_assignments", mapOf("courseids" to courseIds))
        val out = ArrayList<Assignment>()
        val cs = o.optJSONArray("courses") ?: return out
        for (i in 0 until cs.length()) {
            val c = cs.getJSONObject(i)
            val list = c.optJSONArray("assignments") ?: continue
            for (j in 0 until list.length()) {
                val x = list.getJSONObject(j)
                val cfg = HashMap<String, String>()
                x.optJSONArray("configs")?.let { cf ->
                    for (k in 0 until cf.length()) cf.getJSONObject(k).let { cfg["${it.optString("subtype")}/${it.optString("plugin")}/${it.optString("name")}"] = it.optString("value") }
                }
                out += Assignment(
                    id = x.getInt("id"),
                    cmid = x.getInt("cmid"),
                    courseId = c.getInt("id"),
                    name = x.optString("name").htmlDecoded().trim(),
                    opens = x.optLong("allowsubmissionsfromdate"),
                    due = x.optLong("duedate"),
                    cutoff = x.optLong("cutoffdate"),
                    acceptsFiles = cfg["assignsubmission/file/enabled"] == "1",
                    acceptsText = cfg["assignsubmission/onlinetext/enabled"] == "1",
                    maxFiles = cfg["assignsubmission/file/maxfilesubmissions"]?.toIntOrNull() ?: 0,
                    maxBytes = cfg["assignsubmission/file/maxsubmissionsizebytes"]?.toLongOrNull() ?: 0,
                    fileTypes = cfg["assignsubmission/file/filetypeslist"].orEmpty(),
                    drafts = x.optInt("submissiondrafts") == 1,
                    statement = if (x.optInt("requiresubmissionstatement") == 1)
                        x.optString("submissionstatement").stripHtml().ifBlank { "This work is my own, and I haven't copied it from anyone." }
                    else null,
                    team = x.optInt("teamsubmission") == 1,
                )
            }
        }
        return out
    }

    override suspend fun status(assignId: Int): SubmissionStatus {
        val o = obj("mod_assign_get_submission_status", mapOf("assignid" to assignId))
        val last = o.optJSONObject("lastattempt") ?: JSONObject()
        // group assignments report the group's submission separately; whichever is turned in counts
        val own = last.optJSONObject("submission")?.takeIf { it.length() > 0 }
        val team = last.optJSONObject("teamsubmission")?.takeIf { it.length() > 0 }
        val sub = listOfNotNull(own, team).firstOrNull { it.optString("status") == "submitted" } ?: own ?: team ?: JSONObject()
        val files = ArrayList<RemoteFile>()
        sub.optJSONArray("plugins")?.let { ps ->
            for (i in 0 until ps.length()) {
                val p = ps.getJSONObject(i)
                if (p.optString("type") != "file") continue
                val areas = p.optJSONArray("fileareas") ?: continue
                for (j in 0 until areas.length()) {
                    val fs = areas.getJSONObject(j).optJSONArray("files") ?: continue
                    for (k in 0 until fs.length()) fs.getJSONObject(k).let {
                        files += RemoteFile(it.optString("filename"), it.optString("fileurl"), it.optLong("filesize"))
                    }
                }
            }
        }
        return SubmissionStatus(
            status = sub.optString("status", "new").ifBlank { "new" },
            files = files,
            canEdit = last.optBoolean("canedit", true),
            canSubmit = last.optBoolean("cansubmit", false),
            locked = last.optBoolean("locked", false),
            graded = last.optString("gradingstatus") == "graded",
            extensionDue = last.optLong("extensionduedate"),
            submittedAt = sub.optLong("timemodified"),
        )
    }

    override suspend fun upload(name: String, bytes: Long, open: () -> java.io.InputStream, itemId: Long, progress: (Float) -> Unit): Long =
        withContext(Dispatchers.IO) {
            val boundary = "----gfrog" + System.nanoTime()
            fun field(k: String, v: String) = "--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n"
            val safeName = name.replace("\"", "'")
            val head = (field("token", token) + field("filearea", "draft") + field("itemid", itemId.toString()) + field("filepath", "/") +
                "--$boundary\r\nContent-Disposition: form-data; name=\"file_1\"; filename=\"$safeName\"\r\nContent-Type: application/pdf\r\n\r\n").toByteArray()
            val tail = "\r\n--$boundary--\r\n".toByteArray()
            val conn = Moodle.open("/webservice/upload.php")
            val text = try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.readTimeout = 180_000
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                conn.setFixedLengthStreamingMode(head.size + bytes + tail.size)
                conn.outputStream.use { out ->
                    out.write(head)
                    open().use { input ->
                        val buf = ByteArray(32 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            progress(done.toFloat() / bytes.coerceAtLeast(1))
                        }
                    }
                    out.write(tail)
                }
                Moodle.readBody(conn)
            } catch (e: MoodleException) {
                throw e
            } catch (e: IOException) {
                throw MoodleException("The upload was cut off. Check your internet and try again.")
            } finally {
                conn.disconnect()
            }
            val trimmed = text.trim()
            if (trimmed.startsWith("{")) {
                val o = JSONObject(trimmed)
                val code = o.optString("errorcode")
                if (code == "invalidtoken") throw MoodleException("Your Moodle session expired. Log in again.", sessionExpired = true)
                throw MoodleException("Moodle didn't accept the file: " + (o.optString("error").ifBlank { o.optString("message").ifBlank { code } }))
            }
            val a = runCatching { JSONArray(trimmed) }.getOrNull()
            val id = a?.optJSONObject(0)?.optLong("itemid", 0) ?: 0
            if (id <= 0) throw MoodleException("Moodle didn't confirm the upload.")
            id
        }

    override suspend fun download(url: String): ByteArray = withContext(Dispatchers.IO) {
        // fileurl points at webservice/pluginfile.php; the token goes in the query, never in a link we show
        val sep = if (url.contains('?')) '&' else '?'
        val u = URL("$url${sep}token=${URLEncoder.encode(token, "UTF-8")}")
        if (u.host != URL(MoodleSite.URL).host) throw MoodleException("Unexpected file location")
        val conn = (u.openConnection() as HttpURLConnection).apply { setRequestProperty("User-Agent", "MoodleMobile"); connectTimeout = 20_000; readTimeout = 60_000 }
        try {
            if (conn.responseCode != 200) throw MoodleException("Couldn't copy the file already in Moodle (${conn.responseCode})")
            conn.inputStream.use { it.readBytes() }
        } catch (e: IOException) {
            throw MoodleException("Couldn't copy the file already in Moodle.")
        } finally {
            conn.disconnect()
        }
    }

    override suspend fun saveSubmission(assignId: Int, itemId: Long) {
        val r = call("mod_assign_save_submission", mapOf("assignmentid" to assignId, "plugindata" to mapOf("files_filemanager" to itemId)))
        warnings(r)?.let { throw MoodleException("Moodle didn't save it: $it") }
    }

    override suspend fun submitForGrading(assignId: Int, acceptStatement: Boolean) {
        val r = call("mod_assign_submit_for_grading", mapOf("assignmentid" to assignId, "acceptsubmissionstatement" to acceptStatement))
        warnings(r)?.let { throw MoodleException("Moodle didn't turn it in: $it") }
    }

    /** These functions answer with a list of warnings; empty means it worked. */
    private fun warnings(r: Any): String? {
        val a = when (r) {
            is JSONArray -> r
            is JSONObject -> r.optJSONArray("warnings")
            else -> null
        } ?: return null
        if (a.length() == 0) return null
        return (0 until a.length()).joinToString("; ") { a.getJSONObject(it).optString("message").ifBlank { a.getJSONObject(it).optString("warningcode") } }
    }
}

/**
 * ULatina names courses "UDH-B1-001-IMP-08-26-03-G1 - Circuitos Eléctricos I": keep the
 * part a person reads. Names without such a code are left as they are.
 */
internal fun readableCourse(name: String): String {
    val i = name.indexOf(" - ")
    val code = if (i > 0) name.substring(0, i) else return name.trim()
    val looksLikeCode = code.none { it == ' ' } && code.count { it == '-' } >= 2 && code.any { it.isDigit() }
    return if (looksLikeCode) name.substring(i + 3).replace("(*)", "").trim() else name.trim()
}

private fun String.htmlDecoded() = androidx.core.text.HtmlCompat.fromHtml(this, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
private fun String.stripHtml() = htmlDecoded().replace(Regex("\\s+"), " ").trim()

/**
 * Keeps the Moodle session (and, with "Remember me", the ID and password) encrypted with
 * an AES key held by Android's keystore. The key can't be copied off the phone, so a
 * backup restored elsewhere just asks to log in again.
 */
object TokenVault {
    private const val ALIAS = "gfrog-moodle"
    private const val PREFS = "moodle"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun put(context: Context, name: String, value: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = c.doFinal(value.toByteArray())
        context.getSharedPreferences(PREFS, 0).edit()
            .putString("$name.iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
            .putString(name, Base64.encodeToString(enc, Base64.NO_WRAP))
            .apply()
    }

    private fun get(context: Context, name: String): String? = runCatching {
        val p = context.getSharedPreferences(PREFS, 0)
        val iv = Base64.decode(p.getString("$name.iv", null) ?: return null, Base64.NO_WRAP)
        val enc = Base64.decode(p.getString(name, null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        String(c.doFinal(enc))
    }.getOrNull()

    private fun remove(context: Context, vararg names: String) {
        val e = context.getSharedPreferences(PREFS, 0).edit()
        names.forEach { e.remove(it).remove("$it.iv") }
        e.apply()
    }

    fun save(context: Context, token: String) = put(context, "token", token)
    fun load(context: Context): String? = get(context, "token")

    fun saveLogin(context: Context, user: String, password: String) { put(context, "user", user); put(context, "pass", password) }
    fun savedLogin(context: Context): Pair<String, String>? {
        val u = get(context, "user") ?: return null
        val p = get(context, "pass") ?: return null
        return u to p
    }
    fun forgetLogin(context: Context) = remove(context, "user", "pass")

    /** Ends the session; the saved ID and password stay unless [forget]. */
    fun clear(context: Context, forget: Boolean = false) {
        remove(context, "token")
        if (forget) forgetLogin(context)
    }
}

/** Which subjects count as "this term". */
object ActiveCourses {
    private const val DAY = 86_400L

    /**
     * Moodle's own "In progress" (start date passed, end date not yet) is the base. A course
     * without an end date is only kept if it shows signs of life: homework due within the
     * last two months or the next five, or you opened it in the last 45 days.
     */
    fun auto(c: Course, now: Long, inProgress: Set<Int>?, busy: Set<Int>): Boolean {
        val byDates = c.start <= now && (c.end == 0L || c.end >= now)
        if (!(inProgress?.contains(c.id) ?: byDates)) return false
        if (c.end != 0L) return true
        return c.id in busy || c.lastAccess > now - 45 * DAY
    }

    fun busyCourses(all: List<Assignment>, now: Long): Set<Int> =
        all.filter { a -> listOf(a.due, a.opens).any { it in (now - 60 * DAY)..(now + 150 * DAY) } }.map { it.courseId }.toSet()

    /** The user's own choice for a subject, overriding the automatic guess: true = show, false = hide, null = auto. */
    fun override(context: Context, id: Int): Boolean? {
        val p = context.getSharedPreferences("moodle_courses", 0)
        return if (p.contains("c$id")) p.getBoolean("c$id", true) else null
    }

    fun setOverride(context: Context, id: Int, value: Boolean?) {
        val e = context.getSharedPreferences("moodle_courses", 0).edit()
        if (value == null) e.remove("c$id") else e.putBoolean("c$id", value)
        e.apply()
    }
}

/** Assignments and their submission status, fetched a few at a time. */
suspend fun loadStatuses(api: MoodleApi, list: List<Assignment>): Map<Int, SubmissionStatus?> = coroutineScope {
    suspend fun one(a: Assignment) =
        runCatching { api.status(a.id) }.getOrElse { if (it is MoodleException && it.sessionExpired) throw it else null }
    val gate = Semaphore(4)
    val first = list.map { a -> async { a.id to gate.withPermit { one(a) } } }.awaitAll().toMap().toMutableMap()
    // Moodle sometimes fails a few of these; ask again, one at a time, before giving up
    for (a in list) if (first[a.id] == null) {
        delay(300)
        first[a.id] = one(a)
    }
    first
}

/** Fake Moodle for the emulator: log in with demo / demo on a debug build. */
class DemoMoodle : MoodleApi {
    companion object {
        const val TOKEN = "demo-token"
        private val submitted = HashMap<Int, SubmissionStatus>()
    }

    private val now = System.currentTimeMillis() / 1000
    private val day = 86_400L

    override suspend fun siteInfo(): SiteInfo { delay(500); return SiteInfo(7, "Demo Student", 20L * 1024 * 1024, true, emptySet()) }

    override suspend fun courses(userId: Int) = listOf(
        Course(1, "Circuitos Eléctricos II", "CE2", now - 40 * day, now + 60 * day, now - day),
        Course(2, "Cálculo III", "CAL3", now - 40 * day, now + 60 * day, now - 3 * day),
        Course(3, "Física II", "FIS2", now - 40 * day, 0, now - 2 * day),
        Course(4, "Inducción a la Vida Universitaria", "IND", now - 400 * day, now - 300 * day, now - 300 * day),
        Course(5, "Biblioteca Virtual", "BIB", now - 900 * day, 0, now - 200 * day),
    )

    override suspend fun inProgress() = setOf(1, 2, 3, 5)

    override suspend fun assignments(courseIds: List<Int>): List<Assignment> {
        delay(600)
        fun a(id: Int, c: Int, name: String, due: Long, drafts: Boolean = true, statement: Boolean = false, types: String = "", files: Boolean = true) =
            Assignment(id, 100 + id, c, name, now - 10 * day, due, 0, files, !files, 3, 10L * 1024 * 1024, types, drafts,
                if (statement) "Confirmo que este trabajo es de mi autoría." else null, false)
        return listOf(
            a(1, 1, "Taller 01 – Análisis de circuitos", now + day / 2, statement = true),
            a(2, 2, "Tarea 4: Integrales dobles", now + 3 * day),
            a(3, 3, "Laboratorio 2 – Péndulo simple", now + 6 * day, drafts = false),
            a(4, 2, "Quiz de práctica (foro)", now + 9 * day, files = false),
            a(5, 1, "Taller 00 – Repaso", now - 5 * day),
            a(6, 4, "Ensayo de bienvenida", now - 320 * day),
            a(7, 3, "Tarea 1 – Cinemática", now - 12 * day),
        ).filter { it.courseId in courseIds }
    }

    override suspend fun status(assignId: Int): SubmissionStatus {
        delay(150)
        submitted[assignId]?.let { return it }
        return when (assignId) {
            5 -> SubmissionStatus("draft", listOf(RemoteFile("repaso.pdf", "", 120_000)), true, true, false, false, 0)
            7 -> SubmissionStatus("submitted", listOf(RemoteFile("cinematica.pdf", "", 300_000)), false, false, false, true, 0, now - 13 * day)
            else -> SubmissionStatus("new", emptyList(), true, true, false, false, 0)
        }
    }

    private val drafts = HashMap<Long, MutableList<RemoteFile>>()

    override suspend fun upload(name: String, bytes: Long, open: () -> java.io.InputStream, itemId: Long, progress: (Float) -> Unit): Long {
        for (i in 1..20) { delay(90); progress(i / 20f) }
        val id = if (itemId == 0L) System.nanoTime() else itemId
        drafts.getOrPut(id) { mutableListOf() } += RemoteFile(name, "", bytes)
        return id
    }

    override suspend fun download(url: String) = ByteArray(10)

    override suspend fun saveSubmission(assignId: Int, itemId: Long) {
        delay(400)
        val drafted = assignments(listOf(1, 2, 3, 4)).firstOrNull { it.id == assignId }?.drafts ?: true
        submitted[assignId] = SubmissionStatus(if (drafted) "draft" else "submitted", drafts[itemId].orEmpty(), true, drafted, false, false, 0, System.currentTimeMillis() / 1000)
    }

    override suspend fun submitForGrading(assignId: Int, acceptStatement: Boolean) {
        delay(400)
        submitted[assignId] = submitted[assignId]!!.copy(status = "submitted", canSubmit = false)
    }
}

/** Copies a local file into the draft area. Used by the send flow. */
suspend fun MoodleApi.uploadFile(file: File, name: String, itemId: Long, progress: (Float) -> Unit) =
    upload(name, file.length(), { file.inputStream() }, itemId, progress)
