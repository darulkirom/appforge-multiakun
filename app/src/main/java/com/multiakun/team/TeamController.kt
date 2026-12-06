package com.multiakun.team

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.multiakun.sync.Failure
import com.multiakun.sync.SyncApi
import com.multiakun.sync.SyncException
import com.multiakun.sync.SyncStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private const val CHAT_PREFIX = "https://claude.ai/chat/"
private val teamScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
private val teamLock = Mutex()

/** Papan tim di server; memakai alamat dan token dari pengaturan Sinkronisasi. */
class TeamController(context: Context) {
    private val store = SyncStore(context)

    /** Akun yang menunggu tautan chat baru untuk disimpan pada tugasnya. */
    private val awaiting = HashMap<String, Long>()

    var board by mutableStateOf(Board())
        private set
    var pending by mutableIntStateOf(0)
        private set
    var failure by mutableStateOf<Failure?>(null)
        private set
    var configured by mutableStateOf(true)
        private set
    var recording by mutableStateOf<Recording?>(null)
        private set
    var lastOpened: Long? = null

    fun refresh() = change(null)

    fun saveTeam(team: Team) = change {
        it.call(
            "PUT",
            "/v1/teams/${team.id}",
            JSONObject()
                .put("name", team.name)
                .put("lead", team.lead)
                .put("members", JSONArray(team.members)),
        )
    }

    fun deleteTeam(id: String) {
        if (board.tasks.any { it.teamId == id && it.id == recording?.taskId }) stopRecording()
        change { it.call("DELETE", "/v1/teams/$id") }
    }

    fun createTask(teamId: String, accountId: String, title: String, body: String) = change {
        it.call(
            "POST",
            "/v1/tasks",
            JSONObject()
                .put("teamId", teamId)
                .put("accountId", accountId)
                .put("title", title)
                .put("body", body),
        )
    }

    fun updateTask(id: Long, vararg fields: Pair<String, String>) {
        // Hasil yang diubah manual atau tugas yang dipindah menghentikan pencatatan.
        val overrides = fields.any { it.first == "result" || it.first == "accountId" }
        if (overrides && recording?.taskId == id) stopRecording()
        patch(id, *fields)
    }

    fun deleteTask(id: Long) {
        if (recording?.taskId == id) stopRecording()
        change { it.call("DELETE", "/v1/tasks/$id") }
    }

    /** Tugas yang baru dibuka untuk akun ini. */
    fun openedTask(accountId: String): Task? =
        board.tasks.firstOrNull { it.id == lastOpened && it.accountId == accountId }

    /** Mulai mencatat hasil tugas; null menghentikan pencatatan. */
    fun record(task: Task?, prompt: String) {
        val current = recording
        recording = task?.let {
            if (current?.taskId == it.id) {
                current.copy(prompt = prompt)
            } else {
                Recording(it.id, it.accountId, it.title, prompt, it.result)
            }
        }
    }

    fun capture(piece: String): Capture {
        val current = recording ?: return Capture.IGNORED
        val (next, outcome) = current.add(piece)
        if (outcome == Capture.ADDED) {
            recording = next
            upload(next)
        }
        return outcome
    }

    fun undo() {
        recording?.undo()?.let {
            recording = it
            upload(it)
        }
    }

    fun resend() {
        recording?.let(::upload)
    }

    /** Kirim hasil terakhir, tandai selesai, lalu berhenti mencatat. */
    fun finish() {
        val current = recording ?: return
        patch(current.taskId, "result" to current.result, "status" to TaskStatus.DONE.name)
        stopRecording()
    }

    fun stopRecording() {
        recording = null
    }

    fun awaitChatLink(accountId: String, taskId: Long) {
        awaiting[accountId] = taskId
    }

    fun captureLinks(urlOf: (String) -> String?) {
        awaiting.toMap().forEach { (accountId, taskId) ->
            val url = urlOf(accountId).orEmpty().substringBefore('?')
            if (url.startsWith(CHAT_PREFIX)) {
                awaiting.remove(accountId)
                updateTask(taskId, "chatUrl" to url)
            }
        }
    }

    private fun upload(current: Recording) = patch(current.taskId, "result" to current.result)

    private fun patch(id: Long, vararg fields: Pair<String, String>) = change { api ->
        val body = JSONObject()
        fields.forEach { (key, value) -> body.put(key, value) }
        api.call("PATCH", "/v1/tasks/$id", body)
    }

    /** Jalankan perubahan (bila ada), lalu muat ulang papan dari server. */
    private fun change(action: (suspend (SyncApi) -> Unit)?) {
        val url = store.url
        val token = store.token
        configured = url != null && token != null
        if (url == null || token == null) return
        pending++
        teamScope.launch {
            teamLock.withLock {
                try {
                    val api = SyncApi(url, token)
                    action?.invoke(api)
                    board = parse(api.call("GET", "/v1/board"))
                    failure = null
                } catch (e: SyncException) {
                    failure = e.failure
                } catch (e: Exception) {
                    failure = Failure.BAD_DATA
                } finally {
                    pending--
                }
            }
        }
    }

    private fun parse(json: JSONObject): Board {
        val teams = json.getJSONArray("teams").objects().map { item ->
            val members = item.getJSONArray("members")
            Team(
                item.getString("id"),
                item.getString("name"),
                item.getString("lead"),
                List(members.length()) { members.getString(it) },
            )
        }
        val tasks = json.getJSONArray("tasks").objects().map { item ->
            Task(
                item.getLong("id"),
                item.getString("teamId"),
                item.getString("accountId"),
                item.getString("title"),
                item.getString("body"),
                runCatching { TaskStatus.valueOf(item.getString("status")) }
                    .getOrDefault(TaskStatus.TODO),
                item.optString("result"),
                // Tautan dari server hanya dipercaya bila menunjuk chat claude.ai; selain itu
                // dianggap kosong (tugas membuka chat baru) sebelum sampai ke WebView.
                item.optString("chatUrl").takeIf { it.startsWith(CHAT_PREFIX) }.orEmpty(),
            )
        }
        return Board(teams, tasks)
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
}
