package dev.cluvex.strata.feature.archive

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.cluvex.strata.R
import dev.cluvex.strata.core.archive.ArchiveBackgroundManager
import dev.cluvex.strata.core.archive.ArchiveBackgroundTask
import dev.cluvex.strata.core.archive.ArchiveEntry
import dev.cluvex.strata.core.archive.ArchiveManager
import dev.cluvex.strata.core.archive.ArchiveTaskStatus
import dev.cluvex.strata.core.archive.PasswordRequiredException
import dev.cluvex.strata.core.archive.WrongPasswordException
import dev.cluvex.strata.core.i18n.tr
import dev.cluvex.strata.core.model.FileItem
import dev.cluvex.strata.core.res.ArscDocument
import dev.cluvex.strata.feature.explorer.components.FileRow
import dev.cluvex.strata.feature.explorer.components.InputDialog
import dev.cluvex.strata.feature.explorer.components.InputSelection
import dev.cluvex.strata.feature.explorer.components.PasswordDialog
import dev.cluvex.strata.feature.explorer.components.TaskOverlay
import dev.cluvex.strata.ui.expressive.Art
import dev.cluvex.strata.ui.expressive.ExpressiveEmptyState
import dev.cluvex.strata.ui.isolated
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

data class ArchiveActions(
    val onBack: () -> Unit,
    val onOpenFile: (File) -> Unit,
    val onSignApk: (String) -> Unit,
    val onLocate: (folder: String, reveal: String?) -> Unit,
    val onOpenArsc: (archive: String, entry: String) -> Unit,
)

private sealed interface ArchiveDialog {
    data object None : ArchiveDialog
    data class Extract(val paths: Set<String>) : ArchiveDialog
    data class Rename(val entry: ArchiveEntry) : ArchiveDialog
    data class Delete(val paths: Set<String>) : ArchiveDialog
    data object Sort : ArchiveDialog
    data object SelectMenu : ArchiveDialog
    data class AddEncryptionChoice(val files: List<File>) : ArchiveDialog
    data class ImageViewer(val images: List<ArchiveEntry>, val initialIndex: Int) : ArchiveDialog
    data object LeaveApk : ArchiveDialog
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArchiveScreen(
    path: String,
    otherPaneDir: String?,
    actions: ArchiveActions,
    vm: ArchiveViewModel = viewModel(),
) {
    LaunchedEffect(path) { vm.open(path) }
    LifecycleResumeEffect(path) {
        vm.checkModified()
        onPauseOrDispose { }
    }
    val s by vm.state.collectAsStateWithLifecycle()
    val bgTasks by vm.backgroundTasks.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<ArchiveDialog>(ArchiveDialog.None) }
    var menu by remember { mutableStateOf(false) }
    var selectionMenu by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    var pendingOpen by remember { mutableStateOf<ArchiveEntry?>(null) }

    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }

    LaunchedEffect(s.dir) {
        if (s.searchQuery.isEmpty()) searchVisible = false
    }

    fun open(entry: ArchiveEntry) {
        if (entry.isDirectory) {
            vm.enter(entry.path)
            return
        }
        if (entry.name == ArscDocument.RESOURCES_ARSC && s.canUpdate) {
            actions.onOpenArsc(s.path, entry.path)
            return
        }
        val images = vm.imagesInCurrentDir()
        val imgIndex = images.indexOfFirst { it.path == entry.path }
        if (imgIndex >= 0) {
            if (entry.encrypted && !s.hasSessionPassword) {
                pendingOpen = entry
                scope.launch {
                    runCatching { vm.materialize(entry) }
                }
            } else {
                dialog = ArchiveDialog.ImageViewer(images, imgIndex)
            }
            return
        }
        scope.launch {
            try {
                actions.onOpenFile(vm.materialize(entry))
            } catch (_: PasswordRequiredException) {
                pendingOpen = entry
            } catch (_: WrongPasswordException) {
                pendingOpen = entry
                snackbar.showSnackbar(tr(R.string.archive_wrong_password))
            } catch (e: Exception) {
                snackbar.showSnackbar(tr(R.string.archive_couldnt_open, entry.name, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    LaunchedEffect(s.hasSessionPassword, s.passwordNeeded) {
        val target = pendingOpen
        if (target != null && s.hasSessionPassword && !s.passwordNeeded) {
            pendingOpen = null
            open(target)
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val staged = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "archive-add/${System.nanoTime()}").apply { mkdirs() }
                uris.mapNotNull { uri -> copyToDir(context, uri, dir) }
            }
            if (staged.isEmpty()) return@launch
            if (s.isArchiveEncrypted) {
                dialog = ArchiveDialog.AddEncryptionChoice(staged)
            } else {
                vm.add(staged, encryptNewFiles = false)
            }
        }
    }

    fun launchOpenWith(prepared: PreparedExternalFile) {
        runCatching {
            val uri = fileProviderUri(context, prepared.file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, prepared.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, prepared.entry.name))
        }.onFailure { e ->
            scope.launch { snackbar.showSnackbar(e.message ?: "Unable to open file") }
        }
    }

    fun launchShare(files: List<PreparedExternalFile>) {
        if (files.isEmpty()) return
        runCatching {
            val uris = ArrayList<Uri>(files.size)
            for (item in files) {
                uris.add(fileProviderUri(context, item.file))
            }
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = files.first().mimeType
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                val commonMime = if (files.all { it.mimeType.startsWith("image/") }) "image/*" else "*/*"
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = commonMime
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            context.startActivity(Intent.createChooser(intent, "Share"))
        }.onFailure { e ->
            scope.launch { snackbar.showSnackbar(e.message ?: "Unable to share") }
        }
    }

    fun leave() {
        if (s.apkChanged) dialog = ArchiveDialog.LeaveApk else actions.onBack()
    }

    BackHandler {
        when {
            searchVisible -> {
                searchVisible = false
                vm.setSearchQuery("")
            }
            s.selected.isNotEmpty() -> vm.clearSelection()
            vm.up() -> Unit
            else -> leave()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (s.selected.isNotEmpty()) {
                val singleSelected = if (s.selected.size == 1) {
                    s.entries.firstOrNull { it.path in s.selected }
                } else {
                    null
                }
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = vm::clearSelection) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear_selection))
                        }
                    },
                    title = { Text(pluralStringResource(R.plurals.archive_selected, s.selected.size, s.selected.size)) },
                    actions = {
                        IconButton(onClick = { dialog = ArchiveDialog.Extract(s.selected) }) {
                            Icon(Icons.Rounded.Unarchive, contentDescription = stringResource(R.string.archive_extract))
                        }
                        IconButton(onClick = { vm.prepareShare(s.selected, ::launchShare) }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share")
                        }
                        Box {
                            IconButton(onClick = { selectionMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.archive_options))
                            }
                            DropdownMenu(expanded = selectionMenu, onDismissRequest = { selectionMenu = false }) {
                                if (singleSelected != null && !singleSelected.isDirectory) {
                                    DropdownMenuItem(
                                        text = { Text("Open with") },
                                        leadingIcon = { Icon(Icons.Rounded.OpenInNew, contentDescription = null) },
                                        onClick = {
                                            selectionMenu = false
                                            vm.prepareOpenWith(singleSelected, ::launchOpenWith)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Properties") },
                                    leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                                    onClick = {
                                        selectionMenu = false
                                        vm.showSelectionProperties()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Select…") },
                                    leadingIcon = { Icon(Icons.Rounded.SelectAll, contentDescription = null) },
                                    onClick = {
                                        selectionMenu = false
                                        dialog = ArchiveDialog.SelectMenu
                                    },
                                )
                                if (s.canUpdate) {
                                    HorizontalDivider()
                                    if (singleSelected != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.common_rename)) },
                                            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                                            onClick = {
                                                selectionMenu = false
                                                dialog = ArchiveDialog.Rename(singleSelected)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) },
                                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            selectionMenu = false
                                            dialog = ArchiveDialog.Delete(s.selected)
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            } else {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = ::leave) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
                        }
                    },
                    title = {
                        Column {
                            Text(isolated(s.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val entriesText = pluralStringResource(R.plurals.archive_entries, s.totalEntries, s.totalEntries)
                            val readOnly = stringResource(R.string.archive_read_only)
                            Text(
                                entriesText + if (s.canUpdate) "" else " · $readOnly",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                searchVisible = !searchVisible
                                if (!searchVisible) vm.setSearchQuery("")
                            },
                            enabled = !s.loading,
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = vm::toggleViewMode, enabled = !s.loading) {
                            Icon(
                                if (s.viewMode == ArchiveViewMode.LIST) Icons.Rounded.GridView else Icons.Rounded.ViewList,
                                contentDescription = "View",
                            )
                        }
                        IconButton(onClick = { dialog = ArchiveDialog.Extract(emptySet()) }, enabled = !s.loading) {
                            Icon(Icons.Rounded.Unarchive, contentDescription = stringResource(R.string.archive_extract_all))
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.archive_options))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Sort") },
                                    leadingIcon = { Icon(Icons.Rounded.SwapVert, contentDescription = null) },
                                    onClick = { menu = false; dialog = ArchiveDialog.Sort },
                                )
                                DropdownMenuItem(
                                    text = { Text("Select…") },
                                    leadingIcon = { Icon(Icons.Rounded.SelectAll, contentDescription = null) },
                                    onClick = { menu = false; dialog = ArchiveDialog.SelectMenu },
                                )
                                if (s.canUpdate) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.archive_add_files)) },
                                        onClick = { menu = false; pick.launch(arrayOf("*/*")) },
                                    )
                                }
                                if (s.isApk) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.common_sign_apk)) },
                                        onClick = { menu = false; actions.onSignApk(s.path) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.archive_show_in_files)) },
                                    onClick = { menu = false; actions.onLocate(File(s.path).parent ?: "/", s.path) },
                                )
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 4.dp)) {
            InnerPath(s.name, s.dir, s.isArchiveEncrypted, s.hasSessionPassword)

            if (searchVisible) {
                OutlinedTextField(
                    value = s.searchQuery,
                    onValueChange = vm::setSearchQuery,
                    placeholder = { Text("Filter files in this folder…") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (s.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { vm.setSearchQuery("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
                )
            }

            if (bgTasks.isNotEmpty()) {
                BackgroundTasksBanner(
                    tasks = bgTasks,
                    onCancel = ArchiveBackgroundManager::cancel,
                    onDismiss = ArchiveBackgroundManager::dismiss,
                )
            }

            when {
                s.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                s.error != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(s.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                s.viewMode == ArchiveViewMode.GRID -> EntryGrid(
                    s = s,
                    onUp = { vm.up() },
                    onOpen = ::open,
                    onToggle = { vm.toggle(it.path) },
                )
                else -> EntryList(
                    s = s,
                    onUp = { vm.up() },
                    onOpen = ::open,
                    onToggle = { vm.toggle(it.path) },
                )
            }
        }
    }

    s.task?.let { TaskOverlay(it) }
    s.build?.let { dev.cluvex.strata.feature.build.BuildDialog(it, onClose = vm::closeBuild) }

    s.properties?.let { props ->
        PropertiesDialog(props = props, onDismiss = vm::dismissProperties)
    }

    if (s.passwordNeeded) {
        PasswordDialog(
            title = stringResource(R.string.archive_encrypted_title),
            fileName = s.name,
            wrong = s.wrongPassword,
            onConfirm = { pw -> vm.submitPassword(pw) },
            onDismiss = {
                pendingOpen = null
                vm.dismissPasswordPrompt()
                if (s.totalEntries == 0) actions.onBack()
            },
        )
    }

    s.encodeError?.takeIf { s.build == null }?.let { err ->
        AlertDialog(
            onDismissRequest = vm::dismissEncodeError,
            title = { Text(stringResource(R.string.archive_couldnt_save, err.entry.substringAfterLast('/'))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(err.message, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.archive_edits_kept))
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.dismissEncodeError(); actions.onOpenFile(err.file) }) { Text(stringResource(R.string.archive_edit_again)) }
            },
            dismissButton = { TextButton(onClick = { vm.discardEdits(err.entry) }) { Text(stringResource(R.string.archive_discard_edits)) } },
        )
    }

    if (s.modified.isNotEmpty() && dialog == ArchiveDialog.None && !s.passwordNeeded && s.encodeError == null) {
        ModifiedDialog(
            modified = s.modified,
            canUpdate = s.canUpdate,
            onUpdate = vm::applyUpdates,
            onDiscard = { vm.discardUpdates() },
            onIgnore = { vm.discardUpdates(deleteCopies = false) },
            onLocate = { f -> vm.discardUpdates(deleteCopies = false); actions.onLocate(f.parent ?: "/", f.path) },
        )
    }

    when (val d = dialog) {
        ArchiveDialog.None -> Unit
        is ArchiveDialog.Extract -> ExtractDialog(
            archivePath = s.path,
            count = d.paths.size,
            otherPaneDir = otherPaneDir,
            onConfirm = { dest, inBackground ->
                dialog = ArchiveDialog.None
                vm.extract(d.paths, dest, inBackground = inBackground)
            },
            onDismiss = { dialog = ArchiveDialog.None },
        )
        is ArchiveDialog.Rename -> InputDialog(
            title = stringResource(R.string.common_rename),
            label = stringResource(R.string.archive_new_name),
            initial = d.entry.name,
            select = if (d.entry.isDirectory) InputSelection.ALL else InputSelection.BASE_NAME,
            onConfirm = { vm.rename(d.entry.path, it); dialog = ArchiveDialog.None },
            onDismiss = { dialog = ArchiveDialog.None },
        )
        is ArchiveDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = ArchiveDialog.None },
            title = { Text(stringResource(R.string.archive_delete_title)) },
            text = { Text(pluralStringResource(R.plurals.archive_delete_text, d.paths.size, d.paths.size, s.name)) },
            confirmButton = {
                TextButton(onClick = { vm.delete(d.paths); dialog = ArchiveDialog.None }) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { dialog = ArchiveDialog.None }) { Text(stringResource(R.string.common_cancel)) } },
        )
        ArchiveDialog.Sort -> SortDialog(
            current = s.sort,
            onSelectField = vm::setSortField,
            onToggleDirection = vm::toggleSortDirection,
            onFoldersFirst = vm::setFoldersFirst,
            onDismiss = { dialog = ArchiveDialog.None },
        )
        ArchiveDialog.SelectMenu -> SelectModeDialog(
            hasSelection = s.selected.isNotEmpty(),
            onSelectAll = { vm.selectAll(); dialog = ArchiveDialog.None },
            onInvert = { vm.invertSelection(); dialog = ArchiveDialog.None },
            onClear = { vm.clearSelection(); dialog = ArchiveDialog.None },
            onSelectByType = { type -> vm.selectByType(type); dialog = ArchiveDialog.None },
            onDismiss = { dialog = ArchiveDialog.None },
        )
        is ArchiveDialog.AddEncryptionChoice -> AlertDialog(
            onDismissRequest = { dialog = ArchiveDialog.None },
            title = { Text(stringResource(R.string.archive_add_files)) },
            text = { Text("This archive is password-protected. How should the new files be added?") },
            confirmButton = {
                TextButton(onClick = {
                    val files = d.files
                    dialog = ArchiveDialog.None
                    vm.add(files, encryptNewFiles = true)
                }) { Text("With password (AES-256)") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { dialog = ArchiveDialog.None }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                    TextButton(onClick = {
                        val files = d.files
                        dialog = ArchiveDialog.None
                        vm.add(files, encryptNewFiles = false)
                    }) { Text("Without password") }
                }
            },
        )
        is ArchiveDialog.ImageViewer -> ArchiveImageViewerDialog(
            images = d.images,
            initialIndex = d.initialIndex,
            materialize = vm::materialize,
            onPageChanged = { entry -> vm.prefetchNeighbors(entry.path) },
            onOpenWith = { entry -> vm.prepareOpenWith(entry, ::launchOpenWith) },
            onShare = { entry -> vm.prepareShare(setOf(entry.path), ::launchShare) },
            onProperties = { entry -> vm.showProperties(entry) },
            onDismiss = { dialog = ArchiveDialog.None },
        )
        ArchiveDialog.LeaveApk -> AlertDialog(
            onDismissRequest = { dialog = ArchiveDialog.None },
            title = { Text(stringResource(R.string.archive_apk_modified)) },
            text = { Text(stringResource(R.string.archive_apk_modified_text)) },
            confirmButton = {
                TextButton(onClick = {
                    dialog = ArchiveDialog.None
                    vm.acknowledgeApkChange()
                    actions.onSignApk(s.path)
                }) { Text(stringResource(R.string.common_sign_apk)) }
            },
            dismissButton = {
                TextButton(onClick = { dialog = ArchiveDialog.None; vm.acknowledgeApkChange(); actions.onBack() }) {
                    Text(stringResource(R.string.common_later))
                }
            },
        )
    }
}

@Composable
private fun InnerPath(
    name: String,
    dir: String,
    encrypted: Boolean,
    unlocked: Boolean,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (dir.isEmpty()) name else dir.substringAfterLast('/'),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "$name/" + dir,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
            if (encrypted) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = if (unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp).size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun BackgroundTasksBanner(
    tasks: List<ArchiveBackgroundTask>,
    onCancel: (String) -> Unit,
    onDismiss: (String) -> Unit,
) {
    val task = tasks.firstOrNull() ?: return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        task.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = when (task.status) {
                        ArchiveTaskStatus.RUNNING -> task.currentName.ifBlank { "Processing in background…" }
                        ArchiveTaskStatus.COMPLETED -> "Completed · ${task.targetPath}"
                        ArchiveTaskStatus.FAILED -> task.errorMessage ?: "Failed"
                        ArchiveTaskStatus.CANCELLED -> "Cancelled"
                    }
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (task.isActive) {
                    TextButton(onClick = { onCancel(task.id) }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                } else {
                    IconButton(onClick = { onDismiss(task.id) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (task.isActive) {
                val frac = task.progressFraction
                if (frac != null) {
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)))
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)))
                }
            }
        }
    }
}

@Composable
private fun EntryList(
    s: ArchiveUiState,
    onUp: () -> Unit,
    onOpen: (ArchiveEntry) -> Unit,
    onToggle: (ArchiveEntry) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(s.dir) { listState.scrollToItem(0) }
    val selecting = s.selected.isNotEmpty()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("archive-list"),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (!s.atRoot) {
            item(key = "..") { UpRow(onUp) }
        }
        if (s.entries.isEmpty()) {
            item(key = "empty") {
                ExpressiveEmptyState(
                    stringResource(R.string.archive_empty_folder),
                    Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    art = Art.EMPTY_FOLDER,
                    maxHero = 140.dp,
                )
            }
        }
        items(s.entries, key = { it.path }) { entry ->
            val thumbFile = s.thumbnails[entry.path]
            FileRow(
                item = entry.toFileItem(thumbFile?.absolutePath),
                selected = entry.path in s.selected,
                flashKey = 0,
                showThumbnail = thumbFile != null,
                onClick = { if (selecting) onToggle(entry) else onOpen(entry) },
                onLongClick = { onToggle(entry) },
                onIconClick = { onToggle(entry) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryGrid(
    s: ArchiveUiState,
    onUp: () -> Unit,
    onOpen: (ArchiveEntry) -> Unit,
    onToggle: (ArchiveEntry) -> Unit,
) {
    val gridState = rememberLazyGridState()
    LaunchedEffect(s.dir) { gridState.scrollToItem(0) }
    val selecting = s.selected.isNotEmpty()
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize()) {
        if (!s.atRoot) {
            UpRow(onUp)
        }
        if (s.entries.isEmpty()) {
            ExpressiveEmptyState(
                stringResource(R.string.archive_empty_folder),
                Modifier.fillMaxWidth().padding(vertical = 32.dp),
                art = Art.EMPTY_FOLDER,
                maxHero = 140.dp,
            )
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 104.dp),
                modifier = Modifier.fillMaxSize().testTag("archive-grid"),
                contentPadding = PaddingValues(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gridItems(s.entries, key = { it.path }) { entry ->
                    val selected = entry.path in s.selected
                    val thumbFile = s.thumbnails[entry.path]
                    val bitmap by produceState<Bitmap?>(null, thumbFile) {
                        value = thumbFile?.let { file ->
                            withContext(Dispatchers.IO)
