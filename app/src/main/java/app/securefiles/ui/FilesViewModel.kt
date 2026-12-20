// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.securefiles.R
import app.securefiles.data.DocEntry
import app.securefiles.data.DocumentRepository
import app.securefiles.data.QuickFolder
import app.securefiles.data.RecentFile
import app.securefiles.data.RecentsStore
import app.securefiles.data.RootEntry
import app.securefiles.data.SettingsStore
import app.securefiles.data.TrashItem
import app.securefiles.data.Volume
import app.securefiles.security.ApkReport
import app.securefiles.security.MetadataStripper
import app.securefiles.security.NameValidator
import app.securefiles.security.TypeSniffer
import app.securefiles.security.VaultKeystore
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.io.IOException

enum class Screen { HOME, BROWSER, TRASH, SETTINGS }

enum class SortMode { NAME, DATE, SIZE }

/** One level of the breadcrumb trail. */
data class Crumb(val documentId: String, val name: String)

/** Items waiting to be pasted, together with where they came from. */
data class PendingPaste(
    val items: List<DocEntry>,
    val sourceVolume: Volume,
    val sourceParentId: String,
    val move: Boolean,
)

data class HashResult(val name: String, val sha256: String)

/** A decision the user has to take before a file is opened or shared. */
sealed interface OpenPrompt {
    val entry: DocEntry

    /** Spoofed name and/or content that does not match the extension. */
    data class Warning(override val entry: DocEntry, val deceptive: Boolean, val detected: TypeSniffer.Kind?) : OpenPrompt

    /** Installation package: show what it declares before handing it to the installer. */
    data class Apk(
        override val entry: DocEntry,
        val report: ApkReport?,
        val deceptive: Boolean,
        val mismatch: Boolean,
    ) : OpenPrompt

    /** Zip archive: unpack here or open with another app. */
    data class Zip(override val entry: DocEntry) : OpenPrompt

    /**
     * The files to share include images with removable metadata: share with or
     * without it. [kinds] maps the document ID of each such image to its type.
     */
    data class ShareImages(
        val entries: List<DocEntry>,
        val kinds: Map<String, TypeSniffer.Kind>,
    ) : OpenPrompt {
        override val entry: DocEntry get() = entries.first()
    }
}

/** Files ready to be handed to another app. */
data class HandOver(val uris: List<Uri>, val mimeType: String, val share: Boolean)

class FilesViewModel(app: Application) : AndroidViewModel(app) {

    val settings = SettingsStore(app)
    private val repo = DocumentRepository(app)
    private val recentsStore = RecentsStore(app)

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

    var vaultInitialized by mutableStateOf(repo.isVaultInitialized)
        private set
    var vaultUnlocked by mutableStateOf(false)
        private set
    var vaultSetupPrompt by mutableStateOf(false)
        private set

    var trashItems by mutableStateOf<List<TrashItem>>(emptyList())
        private set
    var quickFolders by mutableStateOf<List<QuickFolder>>(emptyList())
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

    var searching by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var sortMode by mutableStateOf(SortMode.NAME)
        private set

    /** What the list shows: [entries] filtered by [query] and ordered by [sortMode], folders first. */
    val visibleEntries: List<DocEntry> by derivedStateOf {
        val needle = query.trim()
        val filtered = if (needle.isEmpty()) entries else entries.filter { it.name.contains(needle, ignoreCase = true) }
        val order: Comparator<DocEntry> = when (sortMode) {
            SortMode.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortMode.DATE -> compareByDescending { it.lastModified }
            SortMode.SIZE -> compareByDescending { it.size }
        }
        filtered.sortedWith(compareByDescending<DocEntry> { it.isDirectory }.then(order))
    }

    /**
     * Recently opened files for the start page: only while the feature is on and
     * only for storage that is still accessible right now.
     */
    val recents: List<RecentFile> by derivedStateOf {
        if (!settings.state.rememberRecents) {
            emptyList()
        } else {
            val available = roots.map { it.volume }.toSet()
            recentsStore.items.filter { it.volume in available }.take(MAX_RECENTS_SHOWN)
        }
    }

    /** Selected document IDs within the current directory. */
    var selection by mutableStateOf<Set<String>>(emptySet())
        private set
    var pendingPaste by mutableStateOf<PendingPaste?>(null)
        private set
    val busy: Busy? get() = OperationCenter.busy
    var hashResult by mutableStateOf<HashResult?>(null)
        private set
    var openPrompt by mutableStateOf<OpenPrompt?>(null)
        private set

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    private val _handOvers = MutableSharedFlow<HandOver>(extraBufferCapacity = 2)
    val handOvers: SharedFlow<HandOver> = _handOvers

    /** Fired when an operation with a notification starts; the UI may ask for the permission. */
    private val _backgroundStarted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val backgroundStarted: SharedFlow<Unit> = _backgroundStarted

    private var loadJob: Job? = null
    private var lockVaultWhenIdle = false

    init {
        refreshRoots()
        viewModelScope.launch { repo.purgeExpiredTrash(TRASH_RETENTION_MILLIS) }
    }

    private fun text(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)
    private fun notify(id: Int, vararg args: Any) {
        _messages.tryEmit(text(id, *args))
    }

    val isBusy: Boolean get() = OperationCenter.isActive

    // ------------------------------------------------------------------ lock

    fun unlock() {
        locked = false
    }

    /** Locks the app UI if the app lock is enabled. */
    fun lockIfEnabled() {
        if (settings.state.appLock) {
            locked = true
            // Nothing sensitive stays on screen state behind the lock.
            hashResult = null
            openPrompt = null
        }
    }

    // ----------------------------------------------------------------- vault

    fun showVaultSetup() {
        vaultSetupPrompt = true
    }

    fun dismissVaultSetup() {
        vaultSetupPrompt = false
    }

    fun reportVaultNeedsScreenLock() = notify(R.string.vault_needs_lock)

    /** Call right after a successful authentication; creates the vault on first use. */
    fun unlockVault() {
        vaultSetupPrompt = false
        viewModelScope.launch {
            try {
                repo.unlockVault()
                vaultInitialized = true
                vaultUnlocked = true
                openVault()
            } catch (e: VaultKeystore.KeyLostException) {
                notify(R.string.vault_key_lost)
            } catch (e: IOException) {
                notify(R.string.vault_unlock_failed)
            }
        }
    }

    fun openVault() {
        if (!vaultUnlocked) return
        currentVolume = Volume.Vault
        crumbs = listOf(Crumb("", text(R.string.vault_title)))
        closeSearch()
        screen = Screen.BROWSER
        reload()
    }

    /**
     * Drops the vault key from memory. While a file operation is running the
     * lock is deferred until it finished, so a copy into the vault is never
     * cut off half way.
     */
    fun lockVault() {
        if (!vaultUnlocked) return
        if (isBusy) {
            lockVaultWhenIdle = true
            return
        }
        lockVaultNow()
    }

    private fun lockVaultNow() {
        lockVaultWhenIdle = false
        repo.lockVault()
        vaultUnlocked = false
        if (pendingPaste?.sourceVolume == Volume.Vault) pendingPaste = null
        hashResult = null
        openPrompt = null
        if (currentVolume == Volume.Vault) goHome()
    }

    // ----------------------------------------------------------------- roots

    fun refreshRoots() {
        allFilesAccess = repo.hasAllFilesAccess()
        viewModelScope.launch {
            roots = repo.roots()
            trashItems = repo.trashItems()
            quickFolders = repo.quickFolders()
        }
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
        recentsStore.removeVolume(root.volume)
        refreshRoots()
        notify(R.string.msg_access_revoked, NameValidator.displaySafe(root.name))
    }

    // ------------------------------------------------------------ navigation

    fun openSettings() {
        screen = Screen.SETTINGS
    }

    fun openTrash() {
        screen = Screen.TRASH
        refreshRoots()
    }

    fun openRoot(root: RootEntry) {
        currentVolume = root.volume
        crumbs = listOf(Crumb(root.rootDocumentId, root.name))
        closeSearch()
        screen = Screen.BROWSER
        reload()
    }

    /** Jumps straight into a standard folder; "up" leads to the volume it lives on. */
    fun openQuickFolder(folder: QuickFolder, label: String) {
        currentVolume = folder.volume
        crumbs = listOf(Crumb(folder.volume.rootPath, folder.volumeName), Crumb(folder.path, label))
        closeSearch()
        screen = Screen.BROWSER
        reload()
    }

    fun openDirectory(entry: DocEntry) {
        if (!entry.isDirectory) return
        crumbs = crumbs + Crumb(entry.documentId, entry.name)
        closeSearch()
        reload()
    }

    fun jumpTo(index: Int) {
        if (index !in crumbs.indices || index == crumbs.lastIndex) return
        crumbs = crumbs.take(index + 1)
        closeSearch()
        reload()
    }

    private fun goHome() {
        screen = Screen.HOME
        currentVolume = null
        crumbs = emptyList()
        entries = emptyList()
        selection = emptySet()
        closeSearch()
        refreshRoots()
    }

    /** Back handling for every screen. */
    fun navigateUp() {
        when {
            screen == Screen.SETTINGS || screen == Screen.TRASH -> {
                screen = Screen.HOME
                refreshRoots()
            }
            selection.isNotEmpty() -> selection = emptySet()
            searching -> closeSearch()
            crumbs.size > 1 -> {
                crumbs = crumbs.dropLast(1)
                reload()
            }
            else -> goHome()
        }
    }

    fun reload() {
        val volume = currentVolume ?: return
        val parent = crumbs.lastOrNull() ?: return
        selection = emptySet()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loading = true
            loadFailed = false
            try {
                entries = repo.list(volume, parent.documentId, settings.state.showHidden)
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

    fun selectAll() {
        selection = visibleEntries.map { it.documentId }.toSet()
    }

    fun selectedEntries(): List<DocEntry> = entries.filter { it.documentId in selection }

    // ---------------------------------------------------------- search, sort

    fun openSearch() {
        searching = true
    }

    fun closeSearch() {
        searching = false
        query = ""
    }

    fun updateQuery(value: String) {
        // Bounded: the query is only ever matched against names in memory.
        query = value.take(MAX_QUERY_LENGTH)
    }

    fun sortBy(mode: SortMode) {
        sortMode = mode
    }

    // ------------------------------------------------------------ operations

    fun create(name: String, directory: Boolean) {
        val volume = currentVolume ?: return
        val parent = crumbs.lastOrNull() ?: return
        runOperation(text(R.string.busy_creating), failure = R.string.msg_create_failed) {
            repo.create(volume, parent.documentId, name, directory)
        }
    }

    fun rename(entry: DocEntry, newName: String) {
        runOperation(text(R.string.busy_renaming), failure = R.string.msg_rename_failed) {
            repo.rename(entry, newName)
        }
    }

    /** Deletes the selection: into the trash where one exists and [permanently] is false. */
    fun deleteSelected(permanently: Boolean) {
        val targets = selectedEntries()
        if (targets.isEmpty()) return
        runOperation(text(R.string.busy_deleting), R.string.msg_delete_failed, background = true) { progress ->
            for (target in targets) {
                progress(target.name)
                if (!permanently && target.volume is Volume.Local) repo.trash(target) else repo.delete(target)
            }
        }
    }

    fun stageSelection(move: Boolean) {
        val volume = currentVolume ?: return
        val parent = crumbs.lastOrNull() ?: return
        val items = selectedEntries()
        if (items.isEmpty()) return
        pendingPaste = PendingPaste(items, volume, parent.documentId, move)
        selection = emptySet()
    }

    fun cancelPaste() {
        pendingPaste = null
    }

    fun paste() {
        val paste = pendingPaste ?: return
        val volume = currentVolume ?: return
        val dest = crumbs.lastOrNull() ?: return
        val sameVolume = paste.sourceVolume == volume

        // A directory must never be copied or moved into itself or one of its
        // descendants. IDs are opaque for SAF, so this is decided from the
        // breadcrumb trail instead of by comparing ID strings.
        if (sameVolume) {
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
        runOperation(title, failure, background = true) { progress ->
            for (item in paste.items) {
                if (paste.move) {
                    repo.move(item, paste.sourceParentId, volume, dest.documentId, progress)
                } else {
                    repo.copy(item, volume, dest.documentId, progress)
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

    fun cancelOperation() = OperationCenter.cancel()

    fun reportOpenFailed() = notify(R.string.msg_no_app)

    // ------------------------------------------------------- opening, sharing

    private fun isPackage(entry: DocEntry, kind: TypeSniffer.Kind?): Boolean =
        entry.mimeType == APK_MIME ||
            (TypeSniffer.extension(entry.name) in TypeSniffer.PACKAGE_EXTENSIONS && kind == TypeSniffer.Kind.ZIP)

    /**
     * Entry point for tapping a file. The content is looked at first; anything
     * suspicious or consequential becomes an [OpenPrompt] instead of opening.
     */
    fun requestOpen(entry: DocEntry, onFailed: () -> Unit = {}) {
        runOperation(
            title = text(R.string.busy_checking),
            failure = R.string.msg_open_failed,
            reloadAfter = false,
            onFailed = onFailed,
        ) { progress ->
            progress(entry.name)
            val kind = TypeSniffer.detect(repo.head(entry))
            val deceptive = NameValidator.isDeceptive(entry.name)
            val mismatch = TypeSniffer.isMismatch(entry.name, kind)
            when {
                isPackage(entry, kind) -> openPrompt = OpenPrompt.Apk(entry, repo.inspectApk(entry), deceptive, mismatch)
                deceptive || mismatch -> openPrompt = OpenPrompt.Warning(entry, deceptive, kind.takeIf { mismatch })
                kind == TypeSniffer.Kind.ZIP && TypeSniffer.extension(entry.name) == "zip" ->
                    openPrompt = OpenPrompt.Zip(entry)
                else -> emitHandOver(entry, share = false, strip = null)
            }
        }
    }

    /** Re-opens a file from the recents list; it goes through the same checks as any other file. */
    fun openRecent(recent: RecentFile) {
        // A file that is gone or no longer readable drops out of the list.
        requestOpen(recent.toEntry(), onFailed = { recentsStore.remove(recent.volume, recent.documentId) })
    }

    fun clearRecents() = recentsStore.clear()

    fun setRememberRecents(enabled: Boolean) {
        settings.update { it.copy(rememberRecents = enabled) }
        // Switching the feature off also forgets what was recorded.
        if (!enabled) recentsStore.clear()
    }

    fun reportLockout(remainingMillis: Long) =
        notify(R.string.lockout_wait, ((remainingMillis + 999) / 1000).toInt())

    /**
     * Entry point for sharing one or several files (folders are left out). If
     * images with removable metadata are among them the user is asked first;
     * nothing is stripped unasked.
     */
    fun requestShare(selected: List<DocEntry>) {
        val files = selected.filter { !it.isDirectory && !it.isVirtual }.take(MAX_SHARED_FILES)
        if (files.isEmpty()) return
        runOperation(text(R.string.busy_checking), failure = R.string.msg_open_failed, reloadAfter = false) { progress ->
            val kinds = HashMap<String, TypeSniffer.Kind>()
            for (file in files) {
                progress(file.name)
                val kind = TypeSniffer.detect(repo.head(file))
                if (kind != null && MetadataStripper.supports(kind)) kinds[file.documentId] = kind
            }
            if (kinds.isNotEmpty()) {
                openPrompt = OpenPrompt.ShareImages(files, kinds)
            } else {
                emitShare(files, emptyMap(), progress)
            }
        }
    }

    fun dismissPrompt() {
        openPrompt = null
    }

    /** The user decided to open the file despite the prompt. */
    fun confirmOpen() {
        val prompt = openPrompt ?: return
        openPrompt = null
        // A package only reaches the system installer under the package MIME type;
        // providers often report such files as generic binary data.
        val mimeType = if (prompt is OpenPrompt.Apk) APK_MIME else null
        prepareHandOver(prompt.entry, share = false, strip = null, mimeType = mimeType)
    }

    fun confirmShare(removeMetadata: Boolean) {
        val prompt = openPrompt as? OpenPrompt.ShareImages ?: return
        openPrompt = null
        val strip = if (removeMetadata) prompt.kinds else emptyMap()
        runOperation(text(R.string.busy_preparing), failure = R.string.msg_open_failed, reloadAfter = false) { progress ->
            emitShare(prompt.entries, strip, progress)
        }
    }

    private suspend fun emitShare(
        files: List<DocEntry>,
        strip: Map<String, TypeSniffer.Kind>,
        progress: (String) -> Unit,
    ) {
        val uris = ArrayList<Uri>(files.size)
        for (file in files) {
            progress(file.name)
            uris += repo.shareUri(file, strip[file.documentId])
        }
        // One concrete type if all files agree, otherwise the receiving apps decide.
        val mimeType = files.map { it.mimeType }.distinct().singleOrNull() ?: "*/*"
        _handOvers.tryEmit(HandOver(uris, mimeType, share = true))
    }

    fun extractHere() {
        val prompt = openPrompt as? OpenPrompt.Zip ?: return
        val volume = currentVolume ?: return
        val dest = crumbs.lastOrNull() ?: return
        openPrompt = null
        runOperation(text(R.string.busy_extracting), R.string.msg_extract_failed, background = true) { progress ->
            repo.extractZip(prompt.entry, volume, dest.documentId, progress)
        }
    }

    private fun prepareHandOver(
        entry: DocEntry,
        share: Boolean,
        strip: TypeSniffer.Kind?,
        mimeType: String? = null,
    ) {
        runOperation(text(R.string.busy_preparing), failure = R.string.msg_open_failed, reloadAfter = false) { progress ->
            progress(entry.name)
            emitHandOver(entry, share, strip, mimeType)
        }
    }

    private suspend fun emitHandOver(
        entry: DocEntry,
        share: Boolean,
        strip: TypeSniffer.Kind?,
        mimeType: String? = null,
    ) {
        _handOvers.tryEmit(HandOver(listOf(repo.shareUri(entry, strip)), mimeType ?: entry.mimeType, share))
        if (!share && settings.state.rememberRecents) recentsStore.record(entry)
    }

    /** Deletes decrypted or stripped copies left over from earlier hand-overs. */
    fun clearTemporaryFiles() {
        if (!isBusy) repo.clearTemporaryFiles()
    }

    // ----------------------------------------------------------------- trash

    fun restore(item: TrashItem) = trashOperation(R.string.busy_restoring, R.string.msg_restore_failed) {
        repo.restore(item)
    }

    fun purge(item: TrashItem) = trashOperation(R.string.busy_deleting, R.string.msg_delete_failed) {
        repo.purge(item)
    }

    fun emptyTrash() {
        val items = trashItems
        trashOperation(R.string.busy_deleting, R.string.msg_delete_failed, background = true) {
            for (item in items) repo.purge(item)
        }
    }

    private fun trashOperation(title: Int, failure: Int, background: Boolean = false, block: suspend () -> Unit) {
        runOperation(text(title), failure, reloadAfter = false, background = background) {
            try {
                block()
            } finally {
                trashItems = repo.trashItems()
            }
        }
    }

    // --------------------------------------------------------------- plumbing

    /**
     * Runs one long operation at a time, with progress, cancellation and uniform
     * error reporting. [background] operations survive leaving the app and show
     * a notification while they run.
     */
    private fun runOperation(
        title: String,
        failure: Int,
        reloadAfter: Boolean = true,
        background: Boolean = false,
        onFailed: () -> Unit = {},
        block: suspend (progress: (String) -> Unit) -> Unit,
    ) {
        val started = OperationCenter.start(
            context = getApplication(),
            title = title,
            background = background,
            body = block,
            onFinished = { outcome ->
                when (outcome) {
                    OperationCenter.Outcome.CANCELLED -> notify(R.string.msg_cancelled)
                    OperationCenter.Outcome.FAILED -> {
                        notify(failure)
                        onFailed()
                    }
                    OperationCenter.Outcome.DONE -> Unit
                }
                if (lockVaultWhenIdle) {
                    lockVaultNow()
                } else if (reloadAfter) {
                    reload()
                }
            },
        )
        if (!started) return
        selection = emptySet()
        if (background) _backgroundStarted.tryEmit(Unit)
    }

    private companion object {
        const val MAX_QUERY_LENGTH = 128
        const val MAX_SHARED_FILES = 100
        const val MAX_RECENTS_SHOWN = 6
        const val APK_MIME = "application/vnd.android.package-archive"
        const val TRASH_RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000
    }
}
