package app.securefiles.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.securefiles.R
import app.securefiles.data.DocEntry
import app.securefiles.data.DocumentRepository
import app.securefiles.data.RootEntry
import app.securefiles.data.SettingsStore
import app.securefiles.data.Volume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.io.IOException

enum class Screen { HOME, BROWSER, SETTINGS }

/** One level of the breadcrumb trail. */
data class Crumb(val documentId: String, val name: String)

/** Items waiting to be pasted, together with where they came from. */
data class PendingPaste(
    val items: List<DocEntry>,
    val sourceVolume: Volume,
    val sourceParentId: String,
    val move: Boolean,
)

data class Busy(val title: String, val detail: String)

data class HashResult(val name: String, val sha256: String)

class FilesViewModel(app: Application) : AndroidViewModel(app) {

    val settings = SettingsStore(app)
    private val repo = DocumentRepository(app)

    var screen by mutableStateOf(Screen.HOME)
        private set

    /** Starts locked whenever the lock is enabled, including after process death. */
    var locked by mutableStateOf(settings.state.appLock)
        private set

    var roots by mutableStateOf<List<RootEntry>>(emptyList())
        private set

    /** True while the user has granted "all files access" in the system settings. */
    var allFilesAccess by mutableStateOf(repo.hasAllFilesAccess())
        private set

    var currentVolume by mutableStateOf<Volume?>(null)
        private set
    var crumbs by mutableStateOf<List<Crumb>>(emptyList())
        private set
    var entries by mutableStateOf<List<DocEntry>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set

    /** Selected document IDs within the current directory. */
    var selection by mutableStateOf<Set<String>>(emptySet())
        private set
    var pendingPaste by mutableStateOf<PendingPaste?>(null)
        private set
    var busy by mutableStateOf<Busy?>(null)
        private set
    var hashResult by mutableStateOf<HashResult?>(null)
        private set

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    private var loadJob: Job? = null
    private var operationJob: Job? = null

    init {
        refreshRoots()
    }

    private fun text(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)
    private fun notify(id: Int, vararg args: Any) {
        _messages.tryEmit(text(id, *args))
    }

    // ------------------------------------------------------------------ lock

    fun unlock() {
        locked = false
    }

    /** Called when the activity leaves the foreground. */
    fun lockIfEnabled() {
        if (settings.state.appLock) {
            locked = true
            // Do not keep an old digest or selection around behind the lock screen.
            hashResult = null
        }
    }

    // ----------------------------------------------------------------- roots

    fun refreshRoots() {
        allFilesAccess = repo.hasAllFilesAccess()
        viewModelScope.launch { roots = repo.roots() }
    }

    fun onTreePicked(uri: Uri) {
        if (repo.takeRoot(uri)) {
            refreshRoots()
        } else {
            notify(R.string.msg_grant_rejected)
        }
    }

    fun revokeRoot(root: RootEntry) {
        repo.releaseRoot(root.volume)
        if (pendingPaste?.sourceVolume == root.volume) pendingPaste = null
        refreshRoots()
        notify(R.string.msg_access_revoked, root.name)
    }

    // ------------------------------------------------------------ navigation

    fun openSettings() {
        screen = Screen.SETTINGS
    }

    fun openRoot(root: RootEntry) {
        currentVolume = root.volume
        crumbs = listOf(Crumb(root.rootDocumentId, root.name))
        screen = Screen.BROWSER
        reload()
    }

    fun openDirectory(entry: DocEntry) {
        if (!entry.isDirectory) return
        crumbs = crumbs + Crumb(entry.documentId, entry.name)
        reload()
    }

    fun jumpTo(index: Int) {
        if (index !in crumbs.indices || index == crumbs.lastIndex) return
        crumbs = crumbs.take(index + 1)
        reload()
    }

    /** Back handling for every screen. */
    fun navigateUp() {
        when {
            screen == Screen.SETTINGS -> screen = Screen.HOME
            selection.isNotEmpty() -> selection = emptySet()
            crumbs.size > 1 -> {
                crumbs = crumbs.dropLast(1)
                reload()
            }
            else -> {
                screen = Screen.HOME
                currentVolume = null
                crumbs = emptyList()
                entries = emptyList()
                refreshRoots()
            }
        }
    }

    fun reload() {
        val tree = currentVolume ?: return
        val parent = crumbs.lastOrNull() ?: return
        selection = emptySet()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loading = true
            loadFailed = false
            try {
                entries = repo.list(tree, parent.documentId, settings.state.showHidden)
            } catch (e: IOException) {
                entries = emptyList()
                loadFailed = true
            } finally {
                loading = false
            }
        }
    }

    // ------------------------------------------------------------- selection

    fun toggleSelection(entry: DocEntry) {
        selection = if (entry.documentId in selection) selection - entry.documentId else selection + entry.documentId
    }

    fun clearSelection() {
        selection = emptySet()
    }

    fun selectedEntries(): List<DocEntry> = entries.filter { it.documentId in selection }

    // ------------------------------------------------------------ operations

    fun create(name: String, directory: Boolean) {
        val tree = currentVolume ?: return
        val parent = crumbs.lastOrNull() ?: return
        runOperation(text(R.string.busy_creating), failure = R.string.msg_create_failed) {
            repo.create(tree, parent.documentId, name, directory)
        }
    }

    fun rename(entry: DocEntry, newName: String) {
        runOperation(text(R.string.busy_renaming), failure = R.string.msg_rename_failed) {
            repo.rename(entry, newName)
        }
    }

    fun deleteSelected() {
        val targets = selectedEntries()
        if (targets.isEmpty()) return
        runOperation(text(R.string.busy_deleting), failure = R.string.msg_delete_failed) { progress ->
            for (target in targets) {
                progress(target.name)
                repo.delete(target)
            }
        }
    }

    fun stageSelection(move: Boolean) {
        val tree = currentVolume ?: return
        val parent = crumbs.lastOrNull() ?: return
        val items = selectedEntries()
        if (items.isEmpty()) return
        pendingPaste = PendingPaste(items, tree, parent.documentId, move)
        selection = emptySet()
    }

    fun cancelPaste() {
        pendingPaste = null
    }

    fun paste() {
        val paste = pendingPaste ?: return
        val tree = currentVolume ?: return
        val dest = crumbs.lastOrNull() ?: return
        val sameTree = paste.sourceVolume == tree

        // A directory must never be copied or moved into itself or one of its
        // descendants. Document IDs are opaque, so this is decided from the
        // breadcrumb trail instead of by comparing ID strings.
        if (sameTree) {
            val trail = crumbs.map { it.documentId }.toSet()
            if (paste.items.any { it.isDirectory && it.documentId in trail }) {
                notify(R.string.msg_paste_into_self)
                return
            }
            if (paste.move && paste.sourceParentId == dest.documentId) {
                pendingPaste = null
                return
            }
        }

        val title = text(if (paste.move) R.string.busy_moving else R.string.busy_copying)
        val failure = if (paste.move) R.string.msg_move_failed else R.string.msg_copy_failed
        pendingPaste = null
        runOperation(title, failure) { progress ->
            for (item in paste.items) {
                if (paste.move) {
                    repo.move(item, paste.sourceParentId, tree, dest.documentId, progress)
                } else {
                    repo.copy(item, tree, dest.documentId, progress)
                }
            }
        }
    }

    fun computeHash(entry: DocEntry) {
        runOperation(text(R.string.busy_hashing), failure = R.string.msg_hash_failed, reloadAfter = false) { progress ->
            progress(entry.name)
            hashResult = HashResult(entry.name, repo.sha256(entry))
        }
    }

    fun dismissHash() {
        hashResult = null
    }

    fun cancelOperation() {
        operationJob?.cancel()
    }

    fun reportOpenFailed() = notify(R.string.msg_no_app)

    /** content:// URI for handing one file to another app, or null if it cannot be shared. */
    fun shareUri(entry: DocEntry): Uri? = try {
        repo.shareUri(entry)
    } catch (e: IOException) {
        null
    }

    /** Runs one long operation at a time, with progress, cancellation and uniform error reporting. */
    private fun runOperation(
        title: String,
        failure: Int,
        reloadAfter: Boolean = true,
        block: suspend (progress: (String) -> Unit) -> Unit,
    ) {
        if (operationJob?.isActive == true) return
        selection = emptySet()
        operationJob = viewModelScope.launch {
            busy = Busy(title, "")
            try {
                block { name -> busy = Busy(title, name) }
            } catch (e: CancellationException) {
                notify(R.string.msg_cancelled)
                throw e
            } catch (e: IOException) {
                notify(failure)
            } finally {
                busy = null
                if (reloadAfter) reload()
            }
        }
    }
}
