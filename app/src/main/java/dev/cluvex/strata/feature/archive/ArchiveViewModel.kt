package dev.cluvex.strata.feature.archive

import android.app.Application
import android.webkit.MimeTypeMap
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.cluvex.strata.R
import dev.cluvex.strata.core.archive.ArchiveBackgroundManager
import dev.cluvex.strata.core.archive.ArchiveBackgroundTask
import dev.cluvex.strata.core.archive.ArchiveEntry
import dev.cluvex.strata.core.archive.ArchiveManager
import dev.cluvex.strata.core.archive.ArchiveReader
import dev.cluvex.strata.core.archive.ArchiveSelection
import dev.cluvex.strata.core.archive.ArchiveSession
import dev.cluvex.strata.core.archive.ArchiveTree
import dev.cluvex.strata.core.archive.PasswordRequiredException
import dev.cluvex.strata.core.archive.WrongPasswordException
import dev.cluvex.strata.core.archive.ZipEditor
import dev.cluvex.strata.core.build.BuildRun
import dev.cluvex.strata.core.fs.FsUtil
import dev.cluvex.strata.core.fs.OpProgress
import dev.cluvex.strata.core.i18n.tr
import dev.cluvex.strata.core.i18n.trPlural
import dev.cluvex.strata.core.res.ArscDocument
import dev.cluvex.strata.core.res.AxmlCodec
import dev.cluvex.strata.core.res.AxmlEncodeException
import dev.cluvex.strata.core.res.BinaryResources
import dev.cluvex.strata.core.sound.UiSound
import dev.cluvex.strata.core.sound.UiSounds
import dev.cluvex.strata.feature.explorer.TaskState
import dev.cluvex.strata.feature.explorer.taskState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class EntryCodec { NONE, AXML }

enum class ArchiveViewMode { LIST, GRID }

enum class ArchiveSortField { NAME, SIZE, DATE, TYPE }

enum class ArchiveSelectionType { IMAGES, FOLDERS, FILES, VIDEOS, AUDIO, DOCUMENTS }

data class ArchiveSort(
    val field: ArchiveSortField = ArchiveSortField.NAME,
    val ascending: Boolean = true,
    val foldersFirst: Boolean = true,
)

data class ArchiveProperties(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val compressedSize: Long,
    val time: Long,
    val encrypted: Boolean,
    val stored: Boolean,
    val fileCount: Int,
    val folderCount: Int,
    val mimeType: String,
) {
    val compressionRatioPercent: Int?
        get() = if (size > 0L && compressedSize >= 0L) {
            (((size - compressedSize).toDouble() / size.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        } else {
            null
        }
}

data class PreparedExternalFile(
    val entry: ArchiveEntry,
    val file: File,
    val mimeType: String,
)

data class OpenedEntry(
    val entry: String,
    val file: File,
    val stamp: Long,
    val length: Long,
    val codec: EntryCodec = EntryCodec.NONE,
) {
    val modified: Boolean get() = file.exists() && (file.lastModified() != stamp || file.length() != length)
}

data class EncodeError(val entry: String, val file: File, val message: String)

data class ArchiveUiState(
    val path: String = "",
    val dir: String = "",
    val entries: List<ArchiveEntry> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val passwordNeeded: Boolean = false,
    val wrongPassword: Boolean = false,
    val hasSessionPassword: Boolean = false,
    val isArchiveEncrypted: Boolean = false,
    val selected: Set<String> = emptySet(),
    val viewMode: ArchiveViewMode = ArchiveViewMode.LIST,
    val sort: ArchiveSort = ArchiveSort(),
    val searchQuery: String = "",
    val searchRecursive: Boolean = false,
    val thumbnails: Map<String, File> = emptyMap(),
    val properties: ArchiveProperties? = null,
    val modified: List<OpenedEntry> = emptyList(),
    val apkChanged: Boolean = false,
    val encodeError: EncodeError? = null,
    val task: TaskState? = null,
    val build: BuildRun? = null,
    val message: String? = null,
    val totalEntries: Int = 0,
) {
    val name: String get() = File(path).name
    val canUpdate: Boolean get() = ArchiveReader.canUpdate(name)
    val isApk: Boolean get() = name.lowercase().endsWith(".apk")
    val atRoot: Boolean get() = dir.isEmpty()
}

class ArchiveViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(ArchiveUiState())
    val state: StateFlow<ArchiveUiState> = _state.asStateFlow()

    val backgroundTasks: StateFlow<List<ArchiveBackgroundTask>> = ArchiveBackgroundManager.tasks

    private var tree = ArchiveTree(emptyList())
    private var session: ArchiveSession? = null
    private var stamp = 0L
    private val opened = LinkedHashMap<String, OpenedEntry>()

    private var thumbJob: Job? = null
    private var prefetchJob: Job? = null
    private var activeTaskJob: Job? = null
    private var pendingAction: (() -> Unit)? = null

    private fun requireSession(path: String = _state.value.path): ArchiveSession {
        val current = session
        if (current != null && current.archivePath == path) return current
        current?.close()
        return ArchiveSession(path, getApplication<Application>().cacheDir).also { session = it }
    }

    fun open(path: String) {
        val file = File(path)
        if (_state.value.path == path && !_state.value.loading && _state.value.error == null) {
            if (file.lastModified() != stamp) reload(keepDir = true)
            checkModified()
            return
        }
        cancelBackgroundJobs()
        session?.close()
        session = ArchiveSession(path, getApplication<Application>().cacheDir)
        opened.clear()
        pendingAction = null
        _state.value = ArchiveUiState(path = path)
        reload(keepDir = false)
    }

    private fun reload(keepDir: Boolean) {
        val path = _state.value.path
        val currentSession = requireSession(path)
        cancelBackgroundJobs()
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val file = File(path)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val pw = currentSession.passwordCopy()
                    try {
                        val list = ArchiveReader.list(file, pw)
                        val encrypted = list.any { it.encrypted } || (ArchiveReader.isZip(file.name) && ZipEditor.isEncrypted(file))
                        list to encrypted
                    } finally {
                        pw?.fill('\u0000')
                    }
                }
            }
            result.onSuccess { (list, encrypted) ->
                tree = ArchiveTree(list)
                stamp = file.lastModified()
                val dir = _state.value.dir.takeIf { keepDir && tree.isDirectory(it) } ?: ""
                _state.update { s ->
                    val visible = buildVisibleEntries(dir, s.sort, s.searchQuery, s.searchRecursive)
                    s.copy(
                        loading = false,
                        dir = dir,
                        entries = visible,
                        passwordNeeded = false,
                        wrongPassword = false,
                        hasSessionPassword = currentSession.hasPassword(),
                        isArchiveEncrypted = encrypted,
                        selected = s.selected.filterTo(HashSet()) { tree[it] != null },
                        totalEntries = tree.size,
                    )
                }
                scheduleThumbnails()
            }.onFailure { e ->
                when (e) {
                    is PasswordRequiredException -> {
                        _state.update { it.copy(loading = false, passwordNeeded = true, isArchiveEncrypted = true) }
                    }
                    is WrongPasswordException -> {
                        currentSession.clearPassword()
                        _state.update {
                            it.copy(
                                loading = false,
                                passwordNeeded = true,
                                wrongPassword = true,
                                hasSessionPassword = false,
                                isArchiveEncrypted = true,
                            )
                        }
                    }
                    else -> _state.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
                }
            }
        }
    }

    fun onLockIconClick() {
        val s = _state.value
        if (!s.isArchiveEncrypted) return
        val currentSession = requireSession()
        if (s.hasSessionPassword) {
            currentSession.clearPassword()
            _state.update {
                it.copy(
                    hasSessionPassword = false,
                    wrongPassword = false,
                    passwordNeeded = false,
                )
            }
            scheduleThumbnails()
        } else {
            _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
        }
    }

    fun submitPassword(value: CharArray) {
        val currentSession = requireSession()
        if (value.isEmpty()) {
            _state.update { it.copy(passwordNeeded = true, wrongPassword = true) }
            return
        }
        viewModelScope.launch {
            val verified = runCatching {
                withContext(Dispatchers.IO) {
                    ArchiveManager.verifyPassword(_state.value.path, value)
                }
            }
            verified.onSuccess {
                currentSession.setPassword(value)
                value.fill('\u0000')
                _state.update {
                    it.copy(
                        passwordNeeded = false,
                        wrongPassword = false,
                        hasSessionPassword = true,
                    )
                }
                val next = pendingAction
                pendingAction = null
                if (tree.size == 0) {
                    reload(keepDir = true)
                } else {
                    scheduleThumbnails()
                    next?.invoke()
                }
            }.onFailure { e ->
                value.fill('\u0000')
                currentSession.clearPassword()
                if (e is WrongPasswordException || e is PasswordRequiredException) {
                    UiSounds.play(UiSound.ERROR)
                    _state.update {
                        it.copy(
                            passwordNeeded = true,
                            wrongPassword = true,
                            hasSessionPassword = false,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            passwordNeeded = false,
                            wrongPassword = false,
                            message = e.message ?: e.javaClass.simpleName,
                        )
                    }
                }
            }
        }
    }

    fun dismissPasswordPrompt() {
        pendingAction = null
        _state.update { it.copy(passwordNeeded = false, wrongPassword = false) }
    }

    fun enter(dir: String) {
        if (!tree.isDirectory(dir)) return
        val clean = ArchiveTree.normalize(dir)
        _state.update { s ->
            s.copy(
                dir = clean,
                searchQuery = "",
                entries = buildVisibleEntries(clean, s.sort, "", s.searchRecursive),
                selected = emptySet(),
            )
        }
        scheduleThumbnails()
    }

    fun up(): Boolean {
        val s = _state.value
        if (s.atRoot) return false
        enter(s.dir.substringBeforeLast('/', ""))
        return true
    }

    // --- View, Sort & Search ---

    fun setViewMode(mode: ArchiveViewMode) {
        _state.update { it.copy(viewMode = mode) }
        scheduleThumbnails()
    }

    fun toggleViewMode() {
        val next = if (_state.value.viewMode == ArchiveViewMode.LIST) ArchiveViewMode.GRID else ArchiveViewMode.LIST
        setViewMode(next)
    }

    fun setSort(sort: ArchiveSort) {
        _state.update { s ->
            s.copy(sort = sort, entries = buildVisibleEntries(s.dir, sort, s.searchQuery, s.searchRecursive))
        }
    }

    fun setSortField(field: ArchiveSortField) {
        val current = _state.value.sort
        val next = if (current.field == field) {
            current.copy(ascending = !current.ascending)
        } else {
            current.copy(field = field, ascending = field == ArchiveSortField.NAME || field == ArchiveSortField.TYPE)
        }
        setSort(next)
    }

    fun toggleSortDirection() {
        val current = _state.value.sort
        setSort(current.copy(ascending = !current.ascending))
    }

    fun setFoldersFirst(foldersFirst: Boolean) {
        setSort(_state.value.sort.copy(foldersFirst = foldersFirst))
    }

    fun setSearchQuery(query: String) {
        _state.update { s ->
            s.copy(
                searchQuery = query,
                entries = buildVisibleEntries(s.dir, s.sort, query, s.searchRecursive),
            )
        }
    }

    fun setSearchRecursive(recursive: Boolean) {
        _state.update { s ->
            s.copy(
                searchRecursive = recursive,
                entries = buildVisibleEntries(s.dir, s.sort, s.searchQuery, recursive),
            )
        }
    }

    // --- Selection Modes ---

    fun toggle(path: String) = _state.update {
        it.copy(selected = if (path in it.selected) it.selected - path else it.selected + path)
    }

    fun selectAll() = _state.update { s ->
        s.copy(selected = s.entries.mapTo(HashSet()) { it.path })
    }

    fun clearSelection() = _state.update { it.copy(selected = emptySet()) }

    fun invertSelection() = _state.update { s ->
        val all = s.entries.mapTo(HashSet()) { it.path }
        s.copy(selected = all - s.selected)
    }

    fun selectByType(type: ArchiveSelectionType) = _state.update { s ->
        val matched = s.entries.filter { entry ->
            when (type) {
                ArchiveSelectionType.FOLDERS -> entry.isDirectory
                ArchiveSelectionType.FILES -> !entry.isDirectory
                ArchiveSelectionType.IMAGES -> !entry.isDirectory && isImageName(entry.name)
                ArchiveSelectionType.VIDEOS -> !entry.isDirectory && isVideoName(entry.name)
                ArchiveSelectionType.AUDIO -> !entry.isDirectory && isAudioName(entry.name)
                ArchiveSelectionType.DOCUMENTS -> !entry.isDirectory && isDocumentName(entry.name)
            }
        }.mapTo(HashSet()) { it.path }
        s.copy(selected = matched)
    }

    // --- Properties ---

    fun showProperties(entry: ArchiveEntry) {
        _state.update { it.copy(properties = propertiesOf(entry)) }
    }

    fun showSelectionProperties() {
        val paths = _state.value.selected
        if (paths.isEmpty()) return
        if (paths.size == 1) {
            tree[paths.first()]?.let { showProperties(it) }
            return
        }
        val entries = paths.mapNotNull { tree[it] }
        if (entries.isEmpty()) return
        val files = entries.flatMap { e -> if (e.isDirectory) tree.files(e.path) else listOf(e) }.distinctBy { it.path }
        val totalSize = files.sumOf { it.size.coerceAtLeast(0L) }
        val totalCompressed = if (files.all { it.compressedSize >= 0L }) files.sumOf { it.compressedSize } else -1L
        val folderCount = entries.count { it.isDirectory }
        _state.update {
            it.copy(
                properties = ArchiveProperties(
                    name = "${entries.size} items",
                    path = it.dir.ifEmpty { "/" },
                    isDirectory = folderCount == entries.size,
                    size = totalSize,
                    compressedSize = totalCompressed,
                    time = files.maxOfOrNull { f -> f.time } ?: 0L,
                    encrypted = files.any { f -> f.encrypted },
                    stored = files.isNotEmpty() && files.all { f -> f.stored },
                    fileCount = files.size,
                    folderCount = folderCount,
                    mimeType = "*/*",
                ),
            )
        }
    }

    fun dismissProperties() = _state.update { it.copy(properties = null) }

    fun propertiesOf(entry: ArchiveEntry): ArchiveProperties {
        val nested = if (entry.isDirectory) tree.files(entry.path) else listOf(entry)
        val totalSize = if (entry.isDirectory) nested.sumOf { it.size.coerceAtLeast(0L) } else entry.size.coerceAtLeast(0L)
        val totalCompressed = when {
            !entry.isDirectory -> entry.compressedSize
            nested.isNotEmpty() && nested.all { it.compressedSize >= 0L } -> nested.sumOf { it.compressedSize }
            else -> -1L
        }
        return ArchiveProperties(
            name = entry.name,
            path = entry.path,
            isDirectory = entry.isDirectory,
            size = totalSize,
            compressedSize = totalCompressed,
            time = entry.time,
            encrypted = if (entry.isDirectory) nested.any { it.encrypted } else entry.encrypted,
            stored = entry.stored,
            fileCount = nested.size,
            folderCount = if (entry.isDirectory) 1 else 0,
            mimeType = if (entry.isDirectory) "inode/directory" else mimeTypeFor(entry.name),
        )
    }

    // --- Opening, Image Swiping, Share & Open With ---

    fun imagesInCurrentDir(): List<ArchiveEntry> =
        _state.value.entries.filter { !it.isDirectory && isImageName(it.name) }

    fun prefetchNeighbors(entryPath: String, radius: Int = 2) {
        val currentSession = session ?: return
        val images = imagesInCurrentDir()
        val index = images.indexOfFirst { it.path == entryPath }
        if (index < 0) return

        val start = (index - radius).coerceAtLeast(0)
        val end = (index + radius).coerceAtMost(images.lastIndex)
        val candidates = (start..end)
            .filter { it != index }
            .map { images[it] }
            .filter { !it.encrypted || currentSession.hasPassword() }
            .filter { currentSession.cachedFile(it.path) == null }
            .mapTo(LinkedHashSet()) { it.path }

        if (candidates.isEmpty()) return

        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val extracted = currentSession.extractBatch(candidates)
                if (extracted.isNotEmpty()) {
                    val newThumbs = LinkedHashMap<String, File>()
                    for ((p, file) in extracted) {
                        ensureActive()
                        newThumbs[p] = currentSession.generateLightweightThumbnail(file, p)
                    }
                    if (newThumbs.isNotEmpty()) {
                        _state.update { s -> s.copy(thumbnails = s.thumbnails + newThumbs) }
                    }
                }
            }
        }
    }

    suspend fun materialize(entry: ArchiveEntry): File {
        val currentSession = requireSession()
        opened[entry.path]?.file?.takeIf { it.isFile }?.let { return it }

        if (entry.encrypted && !currentSession.hasPassword()) {
            _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
            throw PasswordRequiredException(_state.value.name)
        }

        val target = try {
            currentSession.materializeFile(entry.path)
        } catch (e: WrongPasswordException) {
            _state.update {
                it.copy(passwordNeeded = true, wrongPassword = true, hasSessionPassword = false)
            }
            throw e
        } catch (e: PasswordRequiredException) {
            _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
            throw e
        }

        if (!target.isFile) throw IOException(tr(R.string.archive_couldnt_extract, entry.name))

        val decoded = withContext(Dispatchers.IO) { decodeIfBinary(entry, target, currentSession) }
        if (decoded != null) {
            val (file, codec) = decoded
            if (codec != null) {
                opened[entry.path] = OpenedEntry(entry.path, file, file.lastModified(), file.length(), codec)
            }
            return file
        }

        opened[entry.path] = OpenedEntry(entry.path, target, target.lastModified(), target.length())
        if (isImageName(entry.name)) {
            prefetchNeighbors(entry.path)
        }
        return target
    }

    fun prepareOpenWith(entry: ArchiveEntry, onReady: (PreparedExternalFile) -> Unit) {
        if (entry.isDirectory) return
        val currentSession = requireSession()
        if (entry.encrypted && !currentSession.hasPassword()) {
            pendingAction = { prepareOpenWith(entry, onReady) }
            _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
            return
        }
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            _state.update { it.copy(task = TaskState(entry.name, indeterminate = true)) }
            val result = runCatching { materialize(entry) }
            _state.update { it.copy(task = null) }
            result.onSuccess { file ->
                onReady(PreparedExternalFile(entry, file, mimeTypeFor(entry.name)))
            }.onFailure { e ->
                if (e is CancellationException) return@onFailure
                if (e is PasswordRequiredException || e is WrongPasswordException) {
                    pendingAction = { prepareOpenWith(entry, onReady) }
                    return@onFailure
                }
                UiSounds.play(UiSound.ERROR)
                _state.update { it.copy(message = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun prepareShare(paths: Set<String>, onReady: (List<PreparedExternalFile>) -> Unit) {
        val currentSession = requireSession()
        val filesToShare = paths
            .mapNotNull { tree[it] }
            .flatMap { e -> if (e.isDirectory) tree.files(e.path) else listOf(e) }
            .distinctBy { it.path }

        if (filesToShare.isEmpty()) return

        if (filesToShare.any { it.encrypted } && !currentSession.hasPassword()) {
            pendingAction = { prepareShare(paths, onReady) }
            _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
            return
        }

        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            _state.update { it.copy(task = TaskState(tr(R.string.archive_extracting), indeterminate = true)) }
            val result = runCatching {
                val extracted = currentSession.extractBatch(filesToShare.mapTo(LinkedHashSet()) { it.path })
                filesToShare.mapNotNull { entry ->
                    extracted[entry.path]?.let { file ->
                        PreparedExternalFile(entry, file, mimeTypeFor(entry.name))
                    }
                }
            }
            _state.update { it.copy(task = null) }
            result.onSuccess { prepared ->
                if (prepared.isNotEmpty()) {
                    _state.update { it.copy(selected = emptySet()) }
                    onReady(prepared)
                }
            }.onFailure { e ->
                if (e is CancellationException) return@onFailure
                if (e is WrongPasswordException || e is PasswordRequiredException) {
                    pendingAction = { prepareShare(paths, onReady) }
                    _state.update {
                        it.copy(
                            passwordNeeded = true,
                            wrongPassword = e is WrongPasswordException,
                            hasSessionPassword = false,
                        )
                    }
                    return@onFailure
                }
                UiSounds.play(UiSound.ERROR)
                _state.update { it.copy(message = tr(R.string.archive_extract_failed, e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    private fun decodeIfBinary(entry: ArchiveEntry, target: File, currentSession: ArchiveSession): Pair<File, EntryCodec?>? {
        val s = _state.value
        return runCatching {
            when {
                BinaryResources.isBinaryXml(target) -> {
                    val xml = if (s.isApk) BinaryResources.decodeXmlInApk(File(s.path), entry.path) else BinaryResources.decodeXml(target)
                    val copy = File(currentSession.cacheRoot, entry.path + ".decoded.xml").apply {
                        parentFile?.mkdirs()
                        writeText(xml)
                    }
                    copy to (if (s.canUpdate) EntryCodec.AXML else null)
                }
                entry.name == ArscDocument.RESOURCES_ARSC -> {
                    val dump = BinaryResources.dumpResourcesFromArsc(target)
                    File(currentSession.cacheRoot, entry.path + ".resources.txt").apply {
                        parentFile?.mkdirs()
                        writeText(dump)
                    } to null
                }
                else -> null
            }
        }.getOrNull()
    }

    // --- APK / In-archive Edit Tracking ---

    fun checkModified() {
        val changed = opened.values.filter { it.modified }
        _state.update { it.copy(modified = changed) }
    }

    fun applyUpdates() {
        val s = _state.value
        val changes = s.modified
        if (changes.isEmpty()) return
        if (!s.canUpdate) {
            discardUpdates(deleteCopies = false)
            return
        }
        val currentSession = requireSession()
        val archive = File(s.path)
        val encodes = changes.filter { it.codec == EntryCodec.AXML }.map { ArscDocument.encodeStep(it.entry) }
        val write = tr(R.string.build_step_write_into, archive.name)
        val count = BuildRun.number(changes.size)
        cancelBackgroundJobs()
        viewModelScope.launch {
            val result = dev.cluvex.strata.feature.build.runBuild(
                tr(if (s.isApk) R.string.archive_updating_apk else R.string.archive_updating),
                trPlural(R.plurals.archive_files_into, changes.size, count, archive.name),
                encodes + write,
                publish = { run -> _state.update { it.copy(build = run) } },
                summary = { _: Unit -> trPlural(R.plurals.archive_updated_files, changes.size, count) },
            ) { log ->
                currentSession.withWriteLock {
                    withContext(Dispatchers.IO) {
                        val staged = File(currentSession.cacheRoot, ".encoded").apply {
                            FsUtil.deleteRecursively(this)
                            mkdirs()
                        }
                        val pw = currentSession.passwordCopy()
                        try {
                            val contents = LinkedHashMap<String, File>()
                            for (change in changes) {
                                if (change.codec == EntryCodec.AXML) log.step(ArscDocument.encodeStep(change.entry))
                                val file = stage(change, archive, s.isApk, staged)
                                if (change.codec == EntryCodec.AXML) log.info(tr(R.string.archive_binary_xml, BuildRun.size(file.length())))
                                contents[change.entry] = file
                            }
                            log.step(write)
                            for ((entry, file) in contents) log.info("$entry · ${BuildRun.size(file.length())}")
                            ZipEditor.putAll(
                                zip = archive,
                                contents = contents,
                                password = pw,
                                encryptNewFiles = s.isArchiveEncrypted && pw != null,
                            )
                            log.info("${archive.name} · ${BuildRun.size(archive.length())}")
                        } finally {
                            pw?.fill('\u0000')
                            FsUtil.deleteRecursively(staged)
                        }
                    }
                }
            }
            result.onSuccess {
                changes.forEach { opened[it.entry] = it.copy(stamp = it.file.lastModified(), length = it.file.length()) }
                _state.update { it.copy(modified = emptyList(), apkChanged = it.apkChanged || it.isApk) }
                reload(keepDir = true)
            }.onFailure { e ->
                if (e is EntryEncodeException) {
                    _state.update {
                        it.copy(
                            modified = emptyList(),
                            encodeError = EncodeError(e.entry, e.file, e.message ?: tr(R.string.archive_invalid_xml)),
                        )
                    }
                }
            }
        }
    }

    fun closeBuild() = _state.update { it.copy(build = null) }

    private class EntryEncodeException(val entry: String, val file: File, message: String) : IOException(message)

    private fun stage(change: OpenedEntry, archive: File, isApk: Boolean, staged: File): File = when (change.codec) {
        EntryCodec.NONE -> change.file
        EntryCodec.AXML -> {
            val text = change.file.readText()
            val bytes = try {
                if (isApk) AxmlCodec.encodeForApk(text, archive) else AxmlCodec.encodeStandalone(text)
            } catch (e: AxmlEncodeException) {
                throw EntryEncodeException(change.entry, change.file, e.message ?: tr(R.string.archive_invalid_xml))
            }
            File(staged, change.entry.replace('/', '_')).apply { writeBytes(bytes) }
        }
    }

    fun dismissEncodeError() = _state.update { it.copy(encodeError = null) }

    fun discardEdits(entry: String) {
        opened.remove(entry)?.file?.delete()
        _state.update { it.copy(encodeError = null) }
    }

    fun discardUpdates(deleteCopies: Boolean = true) {
        _state.value.modified.forEach {
            if (deleteCopies) {
                opened.remove(it.entry)
                it.file.delete()
            } else {
                opened[it.entry] = it.copy(stamp = it.file.lastModified(), length = it.file.length())
            }
        }
        _state.update { it.copy(modified = emptyList()) }
    }

    // --- Extract (Foreground & Background) ---

    fun extract(
        paths: Set<String>,
        destDir: String,
        inBackground: Boolean = false,
        onDone: (String) -> Unit = {},
    ) {
        val s = _state.value
        val currentSession = requireSession()
        val needsPassword = needsPasswordForPaths(paths)
        if (needsPassword && !currentSession.hasPassword()) {
            pendingAction = { extract(paths, destDir, inBackground, onDone) }
            _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
            return
        }

        val selection = if (paths.isEmpty()) null else ArchiveSelection(paths, base = s.dir)

        if (inBackground) {
            val pw = currentSession.passwordCopy()
            ArchiveBackgroundManager.enqueueExtract(
                archivePath = s.path,
                destDir = destDir,
                title = s.name,
                password = pw,
                selection = selection,
                onComplete = { finished ->
                    if (finished.status == dev.cluvex.strata.core.archive.ArchiveTaskStatus.COMPLETED) {
                        onDone(destDir)
                    }
                },
            )
            pw?.fill('\u0000')
            _state.update { it.copy(selected = emptySet(), message = tr(R.string.archive_extracting)) }
            return
        }

        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            val title = tr(R.string.archive_extracting)
            _state.update { it.copy(task = TaskState(title, indeterminate = true)) }
            val pw = currentSession.passwordCopy()
            try {
                ArchiveManager.extract(s.path, destDir, password = pw, selection = selection).collect { p ->
                    if (p is OpProgress.Running) _state.update { it.copy(task = taskState(title, p)) }
                }
                _state.update { it.copy(task = null, selected = emptySet(), message = tr(R.string.archive_extracted_to, destDir)) }
                onDone(destDir)
            } catch (_: CancellationException) {
                _state.update { it.copy(task = null) }
            } catch (e: WrongPasswordException) {
                currentSession.clearPassword()
                pendingAction = { extract(paths, destDir, inBackground, onDone) }
                _state.update {
                    it.copy(task = null, passwordNeeded = true, wrongPassword = true, hasSessionPassword = false)
                }
            } catch (e: PasswordRequiredException) {
                pendingAction = { extract(paths, destDir, inBackground, onDone) }
                _state.update { it.copy(task = null, passwordNeeded = true, wrongPassword = false) }
            } catch (e: Exception) {
                UiSounds.play(UiSound.ERROR)
                _state.update { it.copy(task = null, message = tr(R.string.archive_extract_failed, e.message ?: e.javaClass.simpleName)) }
            } finally {
                pw?.fill('\u0000')
            }
        }
    }

    fun cancelActiveTask() {
        activeTaskJob?.cancel()
        activeTaskJob = null
        _state.update { it.copy(task = null) }
    }

    // --- Edit Archive: Delete, Rename, Add ---

    fun delete(paths: Set<String>) {
        val s = _state.value
        if (!s.canUpdate || paths.isEmpty()) return
        val currentSession = requireSession()
        runWriteTask(R.string.archive_deleting, R.string.archive_delete_failed, "Deleting", onSuccess = {
            paths.forEach { opened.remove(it) }
            currentSession.invalidateCache()
            _state.update { it.copy(selected = emptySet(), thumbnails = emptyMap(), apkChanged = it.apkChanged || it.isApk) }
            reload(keepDir = true)
        }) {
            val pw = currentSession.passwordCopy()
            try {
                val removed = ZipEditor.delete(File(s.path), paths, password = pw)
                if (removed == 0) throw IOException(tr(R.string.archive_nothing_to_delete))
            } finally {
                pw?.fill('\u0000')
            }
        }
    }

    fun rename(path: String, newName: String) {
        val s = _state.value
        val name = newName.trim()
        if (!s.canUpdate || name.isEmpty() || name.contains('/')) return
        val currentSession = requireSession()
        val parent = path.substringBeforeLast('/', "")
        val newPath = if (parent.isEmpty()) name else "$parent/$name"
        runWriteTask(R.string.archive_renaming, R.string.archive_rename_failed, "Renaming", onSuccess = {
            opened.remove(path)
            currentSession.invalidateCache()
            _state.update { it.copy(selected = emptySet(), thumbnails = emptyMap(), apkChanged = it.apkChanged || it.isApk) }
            reload(keepDir = true)
        }) {
            val pw = currentSession.passwordCopy()
            try {
                ZipEditor.rename(File(s.path), path, newPath, password = pw)
            } finally {
                pw?.fill('\u0000')
            }
        }
    }

    fun add(sources: List<File>, encryptNewFiles: Boolean? = null) {
        val s = _state.value
        if (!s.canUpdate || sources.isEmpty()) return
        val currentSession = requireSession()
        val shouldEncrypt = encryptNewFiles ?: s.isArchiveEncrypted

        if (shouldEncrypt && !currentSession.hasPassword()) {
            pendingAction = { add(sources, encryptNewFiles = true) }
            _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
            return
        }

        runWriteTask(R.string.archive_adding, R.string.archive_add_failed, "Adding", onSuccess = {
            _state.update {
                it.copy(
                    apkChanged = it.apkChanged || it.isApk,
                    message = trPlural(R.plurals.archive_added_items, sources.size, sources.size),
                )
            }
            reload(keepDir = true)
        }) {
            val pw = if (shouldEncrypt) currentSession.passwordCopy() else null
            try {
                ZipEditor.add(
                    zip = File(s.path),
                    sources = sources,
                    intoDir = s.dir,
                    password = pw,
                    encryptNewFiles = shouldEncrypt,
                )
            } finally {
                pw?.fill('\u0000')
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun acknowledgeApkChange() = _state.update { it.copy(apkChanged = false) }

    // --- Internal Helpers ---

    private fun runWriteTask(
        @StringRes title: Int,
        @StringRes failed: Int,
        soundKey: String,
        onSuccess: () -> Unit,
        work: () -> Unit,
    ) {
        val currentSession = requireSession()
        cancelBackgroundJobs()
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            _state.update { it.copy(task = TaskState(tr(title), indeterminate = true)) }
            val result = runCatching {
                currentSession.withWriteLock {
                    withContext(Dispatchers.IO) { work() }
                }
            }
            _state.update { it.copy(task = null) }
            result.onSuccess {
                UiSounds.forTask(soundKey, failed = false, okCount = 1)
                onSuccess()
            }.onFailure { e ->
                if (e is CancellationException) return@onFailure
                if (e is WrongPasswordException) {
                    currentSession.clearPassword()
                    UiSounds.play(UiSound.ERROR)
                    _state.update {
                        it.copy(passwordNeeded = true, wrongPassword = true, hasSessionPassword = false)
                    }
                    return@onFailure
                }
                if (e is PasswordRequiredException) {
                    _state.update { it.copy(passwordNeeded = true, wrongPassword = false) }
                    return@onFailure
                }
                UiSounds.play(UiSound.ERROR)
                _state.update { it.copy(message = tr(failed, e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    private fun scheduleThumbnails() {
        thumbJob?.cancel()
        val currentSession = session ?: return
        val s = _state.value
        val candidates = s.entries.filter { entry ->
            !entry.isDirectory &&
                isImageName(entry.name) &&
                (!entry.encrypted || currentSession.hasPassword())
        }
        if (candidates.isEmpty()) return

        thumbJob = viewModelScope.launch(Dispatchers.IO) {
            val ready = LinkedHashMap<String, File>()
            val toExtract = ArrayList<String>()

            for (entry in candidates) {
                ensureActive()
                val cachedThumb = currentSession.cachedThumbnail(entry.path)
                if (cachedThumb != null) {
                    ready[entry.path] = cachedThumb
                } else {
                    val cachedSrc = currentSession.cachedFile(entry.path)
                    if (cachedSrc != null) {
                        ready[entry.path] = currentSession.generateLightweightThumbnail(cachedSrc, entry.path)
                    } else {
                        toExtract += entry.path
                    }
                }
            }

            if (ready.isNotEmpty()) {
                _state.update { st -> st.copy(thumbnails = st.thumbnails + ready) }
            }

            for (batch in toExtract.chunked(THUMB_BATCH_SIZE)) {
                ensureActive()
                val extracted = runCatching { currentSession.extractBatch(batch.toSet()) }.getOrElse { e ->
                    if (e is WrongPasswordException) {
                        currentSession.clearPassword()
                        _state.update { st -> st.copy(hasSessionPassword = false) }
                    }
                    return@launch
                }
                val batchThumbs = LinkedHashMap<String, File>()
                for ((p, file) in extracted) {
                    ensureActive()
                    batchThumbs[p] = currentSession.generateLightweightThumbnail(file, p)
                }
                if (batchThumbs.isNotEmpty()) {
                    _state.update { st -> st.copy(thumbnails = st.thumbnails + batchThumbs) }
                }
            }
        }
    }

    private fun needsPasswordForPaths(paths: Set<String>): Boolean {
        if (paths.isEmpty()) return _state.value.isArchiveEncrypted
        return paths.any { p ->
            val entry = tree[p]
            when {
                entry == null -> false
                entry.isDirectory -> tree.files(entry.path).any { it.encrypted }
                else -> entry.encrypted
            }
        }
    }

    private fun buildVisibleEntries(
        dir: String,
        sort: ArchiveSort,
        query: String,
        recursive: Boolean,
    ): List<ArchiveEntry> {
        val q = query.trim()
        val raw = if (q.isNotEmpty() && recursive) {
            val prefix = if (dir.isEmpty()) "" else "$dir/"
            tree.files("").filter { it.path.startsWith(prefix) && it.name.contains(q, ignoreCase = true) }
        } else {
            val base = tree.list(dir)
            if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) }
        }
        return sortEntries(raw, sort)
    }

    private fun cancelBackgroundJobs() {
        thumbJob?.cancel()
        thumbJob = null
        prefetchJob?.cancel()
        prefetchJob = null
    }

    override fun onCleared() {
        cancelBackgroundJobs()
        activeTaskJob?.cancel()
        session?.close()
        session = null
    }

    private companion object {
        const val THUMB_BATCH_SIZE = 8

        val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
        val videoExtensions = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")
        val audioExtensions = setOf("mp3", "wav", "ogg", "flac", "m4a", "aac", "opus")
        val documentExtensions = setOf("pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "json", "xml", "html")

        fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

        fun isImageName(name: String): Boolean = extensionOf(name) in imageExtensions
        fun isVideoName(name: String): Boolean = extensionOf(name) in videoExtensions
        fun isAudioName(name: String): Boolean = extensionOf(name) in audioExtensions
        fun isDocumentName(name: String): Boolean = extensionOf(name) in documentExtensions

        fun mimeTypeFor(name: String): String {
            val ext = extensionOf(name)
            if (ext.isEmpty()) return "*/*"
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        }

        fun sortEntries(list: List<ArchiveEntry>, sort: ArchiveSort): List<ArchiveEntry> {
            val primary = Comparator<ArchiveEntry> { a, b ->
                val cmp = when (sort.field) {
                    ArchiveSortField.NAME -> a.name.lowercase().compareTo(b.name.lowercase())
                    ArchiveSortField.SIZE -> a.size.compareTo(b.size)
                    ArchiveSortField.DATE -> a.time.compareTo(b.time)
                    ArchiveSortField.TYPE -> {
                        val extCmp = extensionOf(a.name).compareTo(extensionOf(b.name))
                        if (extCmp != 0) extCmp else a.name.lowercase().compareTo(b.name.lowercase())
                    }
                }
                val directed = if (sort.ascending) cmp else -cmp
                if (directed != 0) directed else a.name.lowercase().compareTo(b.name.lowercase())
            }

            return if (sort.foldersFirst) {
                list.sortedWith(compareBy<ArchiveEntry> { !it.isDirectory }.then(primary))
            } else {
                list.sortedWith(primary)
            }
        }
    }
}
