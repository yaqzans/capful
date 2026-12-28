package app.hishab

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Google wants the owner to look at one of its own screens first. */
class AskGoogle(val screen: PendingIntent?) : Exception("Sign in again")

/**
 * Google's sign-in, the way Health Export Sync does it. It may only touch files this app made itself, never the rest of
 * somebody's Drive. Once allowed, new keys come without asking, also with the app closed.
 */
object Google {
    private const val FILES = "https://www.googleapis.com/auth/drive.file"
    private val asked = listOf(Scope(FILES), Scope("email"))

    class Key(val token: String, val email: String?)

    fun there(context: Context) = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    /** Not on the main thread. [email] is the account from last time, so that a second one on the phone is never asked about. */
    fun key(context: Context, email: String?): Key {
        val request = AuthorizationRequest.builder().setRequestedScopes(asked).apply { if (!email.isNullOrBlank()) setAccount(Account(email, "com.google")) }.build()
        val result = try {
            Tasks.await(Identity.getAuthorizationClient(context).authorize(request), 60, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.ExecutionException) {
            throw IOException("Google didn't answer (${(e.cause as? ApiException)?.statusCode ?: e.cause?.message})", e.cause)
        } catch (e: java.util.concurrent.TimeoutException) {
            throw IOException("Google didn't answer", e)
        }
        return read(result)
    }

    /** After the owner was on Google's own screen. */
    fun answer(context: Context, data: Intent?): Key = read(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))

    private fun read(r: AuthorizationResult): Key {
        // The box about Drive on Google's screen is easily left empty.
        if (r.hasResolution()) throw AskGoogle(r.pendingIntent)
        val token = r.accessToken
        if (token == null || r.grantedScopes.none { it == FILES }) throw AskGoogle(null)
        @Suppress("DEPRECATION") return Key(token, runCatching { r.toGoogleSignInAccount()?.email }.getOrNull())
    }

    fun forget(context: Context, token: String) { runCatching { Tasks.await(Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(token).build()), 20, TimeUnit.SECONDS) } }

    fun leave(context: Context, email: String) {
        runCatching { Tasks.await(Identity.getAuthorizationClient(context).revokeAccess(RevokeAccessRequest.builder().setAccount(Account(email, "com.google")).setScopes(asked).build()), 20, TimeUnit.SECONDS) }
    }
}

/** The few things asked of Google Drive. [base] is another address in the tests. */
class Drive(private val token: String, private val base: String = "https://www.googleapis.com", /** The version for trying things out keeps its own backups, so made-up money never lands in the real app. */ private val test: Boolean = false) {
    private val mine = if (test) "test" else "backup"
    private val home = if (test) "test-folder" else "folder"

    /** One backup: a file of its own for each day. */
    data class Copy(val id: String, val name: String, val md5: String, val made: Long, val phone: String, val things: Int, val model: String)

    class Refused(val code: Int, message: String) : IOException(message)

    /** Newest first. Google only shows the files this app made. */
    fun copies(): List<Copy> = copies(mine)

    private fun copies(kind: String): List<Copy> {
        val out = mutableListOf<Copy>(); var page: String? = null
        do {
            val all = JSONObject(call("GET", "/drive/v3/files?q=" + enc("trashed=false and appProperties has { key='capful' and value='$kind' }") + "&orderBy=" + enc("createdTime desc") +
                "&pageSize=100&fields=" + enc("nextPageToken,files($FIELDS)") + (page?.let { "&pageToken=" + enc(it) } ?: "")))
            val files = all.optJSONArray("files")
            for (i in 0 until (files?.length() ?: 0)) out += copy(files!!.getJSONObject(i))
            page = all.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out.sortedByDescending { it.made }
    }

    private fun copy(f: JSONObject): Copy {
        val own = f.optJSONObject("appProperties") ?: JSONObject()
        return Copy(f.getString("id"), f.optString("name"), f.optString("md5Checksum"), own.optString("made").toLongOrNull() ?: runCatching { Instant.parse(f.optString("createdTime")).toEpochMilli() }.getOrDefault(0), own.optString("phone"), own.optString("things").toIntOrNull() ?: 0, own.optString("model"))
    }

    private fun folder(): String {
        val q = enc("trashed=false and appProperties has { key='capful' and value='$home' }")
        JSONObject(call("GET", "/drive/v3/files?q=$q&fields=" + enc("files(id)"))).optJSONArray("files")?.let { if (it.length() > 0) return it.getJSONObject(0).getString("id") }
        val body = JSONObject().put("name", if (test) "Capful test" else "Capful").put("mimeType", "application/vnd.google-apps.folder").put("appProperties", JSONObject().put("capful", home))
        return JSONObject(call("POST", "/drive/v3/files?fields=id", body.toString().toByteArray(), "application/json; charset=UTF-8")).getString("id")
    }

    /** Always a new file. What is there already is never written over. */
    fun put(name: String, text: ByteArray, made: Long, phone: String, things: Int, model: String): Copy {
        val about = JSONObject().put("name", name).put("mimeType", "application/json").put("parents", org.json.JSONArray().put(folder()))
            .put("appProperties", JSONObject().put("capful", mine).put("made", made.toString()).put("phone", phone).put("things", things.toString()).put("model", model.take(40)))
        val edge = "capful-" + UUID.randomUUID()
        val head = "--$edge\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$about\r\n--$edge\r\nContent-Type: application/json\r\n\r\n".toByteArray()
        return copy(JSONObject(call("POST", "/upload/drive/v3/files?uploadType=multipart&fields=" + enc(FIELDS), head + text + "\r\n--$edge--".toByteArray(), "multipart/related; boundary=$edge")))
    }

    /** Whose Drive this is. Google's sign-in doesn't always say. */
    fun owner(): String? = JSONObject(call("GET", "/drive/v3/about?fields=" + enc("user(emailAddress)"))).optJSONObject("user")?.optString("emailAddress")?.takeIf { "@" in it }

    fun read(id: String): ByteArray = bytes("GET", "/drive/v3/files/$id?alt=media")

    fun delete(id: String) { runCatching { bytes("DELETE", "/drive/v3/files/$id") } }

    /**
     * Every backup of this app, from every phone, for good. Only its own files: the folder stays, because somebody may have
     * put something of their own in it, which this app can't see. Fails when anything is left.
     */
    fun wipe(): Int {
        // Until 29 December 2026 the version for trying things out saved under the real one's name.
        fun all() = copies(mine) + if (test) copies("backup").filter { it.made < APART } else emptyList()
        val gone = all().onEach { c -> try { bytes("DELETE", "/drive/v3/files/${c.id}") } catch (e: Refused) { if (e.code != 404) throw e } }
        if (all().isNotEmpty()) throw IOException("Some backups are still in Drive")
        return gone.size
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun call(method: String, path: String, body: ByteArray? = null, type: String? = null) = bytes(method, path, body, type).decodeToString().ifBlank { "{}" }

    private fun bytes(method: String, path: String, body: ByteArray? = null, type: String? = null): ByteArray {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 20_000; c.readTimeout = 60_000
            c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", type); c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
            val code = c.responseCode
            if (code !in 200..299) throw Refused(code, "Drive said $code: " + (c.errorStream?.use { it.readBytes().decodeToString().take(300) } ?: ""))
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private companion object { const val FIELDS = "id,name,md5Checksum,createdTime,appProperties"; const val APART = 1_798_502_400_000 }
}

/** Keeps the backup in the owner's own Drive in step with the phone, and never lets it get worse. */
class Safe(private val store: Store, private val drive: Drive, private val phone: String, private val model: String = android.os.Build.MODEL.orEmpty(), private val now: () -> Long = System::currentTimeMillis) {
    sealed interface Outcome {
        /** Everything is there. */
        data object Saved : Outcome

        /** This phone had nothing, and now it has all of it. */
        data class Back(val things: Int) : Outcome

        /** Somebody has to say which one counts: there is something else in Drive than what is on this phone. */
        data class Choose(val other: Drive.Copy) : Outcome

        /** Nothing here and nothing there. */
        data object Empty : Outcome
    }

    /**
     * Saves what is here. An empty phone gets what is in Drive instead, and something written by another phone is
     * never pushed aside without asking.
     */
    suspend fun run(): Outcome {
        val all = drive.copies()
        val text = store.export() ?: return if (all.isEmpty()) Outcome.Empty else back(all)
        val seen = store.setting(Settings.DRIVE_SEEN)?.toLongOrNull() ?: 0
        all.firstOrNull { it.phone != phone }?.let { if (it.made > seen) {
            // Nothing happened here since they were last the same, so this phone simply carries on from the other one.
            if (store.setting(Settings.DRIVE_SUM) == md5(text.toByteArray())) return back(all)
            store.set(Settings.DRIVE_OTHER, "${it.made}|${it.things}|${it.model}"); return Outcome.Choose(it) } }
        store.unset(Settings.DRIVE_OTHER)
        val bytes = text.toByteArray(); val sum = md5(bytes)
        // Nothing new since the last one of today.
        if (all.firstOrNull { it.phone == phone }?.let { it.md5 == sum && day(it.made) == day(now()) } != true) {
            val things = Backup.read(text).entries.size
            val made = send(bytes, sum, things)
            // Only once the new one is known to be whole: one for each of the last seven days stays.
            val kept = (listOf(made) + all.filter { it.id != made.id && day(it.made) != day(made.made) }.distinctBy { day(it.made) }.take(KEPT - 1)).map { it.id }.toSet()
            all.filter { it.id !in kept }.forEach { drive.delete(it.id) }
        }
        same(now(), sum)
        store.set(Settings.BACKED_UP, now().toString()); store.set(Settings.FAILING_SINCE, "")
        return Outcome.Saved
    }

    /** From here on this phone and Drive hold the same, up to [made]. */
    private suspend fun same(made: Long, sum: String) { store.set(Settings.DRIVE_SEEN, made.toString()); store.set(Settings.DRIVE_SUM, sum) }

    private fun send(bytes: ByteArray, sum: String, things: Int): Drive.Copy {
        repeat(3) {
            val c = drive.put("Capful ${day(now())}.json", bytes, now(), phone, things, model)
            if (c.md5 == sum) return c
            // It arrived damaged, so it goes again. The older ones are still there.
            drive.delete(c.id)
        }
        throw IOException("What arrived in Drive is not what was sent")
    }

    /** Brings back the newest one that is whole. A damaged one is passed over for the day before it. */
    private suspend fun back(all: List<Drive.Copy>): Outcome {
        for (c in all) {
            val bytes = drive.read(c.id)
            if (c.md5.isNotEmpty() && md5(bytes) != c.md5) continue
            val text = bytes.decodeToString()
            val things = runCatching { Backup.read(text).entries.size }.getOrNull() ?: continue
            store.import(text)
            same(all.maxOf { it.made }, md5(store.export()!!.toByteArray())); store.unset(Settings.DRIVE_OTHER)
            store.set(Settings.BACKED_UP, c.made.toString()); store.set(Settings.FAILING_SINCE, "")
            return Outcome.Back(things)
        }
        throw IOException("None of the backups can be read")
    }

    /** The owner said: what is in Drive counts. */
    suspend fun takeTheirs(): Outcome = back(drive.copies())

    /** The owner said: what is on this phone counts. The other one stays in Drive for a week. */
    suspend fun keepMine(): Outcome { store.set(Settings.DRIVE_SEEN, (drive.copies().maxOfOrNull { it.made } ?: 0).toString()); return run() }

    /** The owner said: nothing of this may stay in Drive. What is on the phone is not touched. */
    fun wipe(): Int = drive.wipe()

    private fun day(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

    companion object {
        private const val KEPT = 7
        /** Whether there is something here that Drive doesn't have yet, or that has to be decided first. */
        suspend fun unsaved(store: Store): Boolean {
            if (store.setting(Settings.DRIVE_ACCOUNT).isNullOrEmpty()) return false
            return store.export()?.let { md5(it.toByteArray()) != store.setting(Settings.DRIVE_SUM) } ?: false
        }

        fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

        /** This phone's own name. It is not part of any backup, so two phones never have the same one. */
        fun phone(context: Context): String = File(context.noBackupFilesDir, "phone").let { f -> if (f.exists()) f.readText() else UUID.randomUUID().toString().also(f::writeText) }

        /** Signs in quietly and saves. [key] is there when the owner has just been on Google's screen. */
        suspend fun <T> with(context: Context, store: Store, key: Google.Key? = null, work: suspend (Safe) -> T): T {
            suspend fun once(k: Google.Key): T {
                // With more than one account on the phone it has to stay with the same one, and the owner wants to see which.
                if (store.setting(Settings.DRIVE_ACCOUNT)?.contains("@") == false) runCatching { k.email ?: Drive(k.token).owner() }.getOrNull()?.let { store.set(Settings.DRIVE_ACCOUNT, it) }
                return work(Safe(store, Drive(k.token, test = context.packageName.endsWith(".test")), phone(context)))
            }
            val email = store.setting(Settings.DRIVE_ACCOUNT)?.takeIf { "@" in it }
            val k = key ?: Google.key(context, email)
            return try {
                once(k)
            } catch (e: Drive.Refused) {
                if (e.code != 401) throw e
                // The key ran out. Google gives a new one without asking.
                Google.forget(context, k.token)
                once(Google.key(context, k.email ?: email))
            }
        }

        fun on(state: Settings) = state.driveAccount != null
    }
}
