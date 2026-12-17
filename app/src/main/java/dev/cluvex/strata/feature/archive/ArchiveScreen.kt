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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import java.util.Locale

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

    val activeImageViewer = dialog as? ArchiveDialog.ImageViewer

    BackHandler(enabled = activeImageViewer == null) {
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
                    title = {
                        Text(
                            pluralStringResource(R.plurals.archive_selected, s.selected.size, s.selected.size),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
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
                            DropdownMenu(
                                expanded = selectionMenu,
                                onDismissRequest = { selectionMenu = false },
                                modifier = Modifier.widthIn(min = 216.dp),
                            ) {
                                if (singleSelected != null && !singleSelected.isDirectory) {
                                    DropdownMenuItem(
                                        text = { Text("Open with", style = MaterialTheme.typography.bodyLarge) },
                                        leadingIcon = { Icon(Icons.Rounded.OpenInNew, contentDescription = null) },
                                        onClick = {
                                            selectionMenu = false
                                            vm.prepareOpenWith(singleSelected, ::launchOpenWith)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Properties", style = MaterialTheme.typography.bodyLarge) },
                                    leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                                    onClick = {
                                        selectionMenu = false
                                        vm.showSelectionProperties()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Select…", style = MaterialTheme.typography.bodyLarge) },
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
                                            text = { Text(stringResource(R.string.common_rename), style = MaterialTheme.typography.bodyLarge) },
                                            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                                            onClick = {
                                                selectionMenu = false
                                                dialog = ArchiveDialog.Rename(singleSelected)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(R.string.common_delete),
                                                color = MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.bodyLarge,
                                            )
                                        },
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
                            Text(isolated(s.name), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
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
                            DropdownMenu(
                                expanded = menu,
                                onDismissRequest = { menu = false },
                                modifier = Modifier.widthIn(min = 216.dp),
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Sort", style = MaterialTheme.typography.bodyLarge) },
                                    leadingIcon = { Icon(Icons.Rounded.SwapVert, contentDescription = null) },
                                    onClick = { menu = false; dialog = ArchiveDialog.Sort },
                                )
                                DropdownMenuItem(
                                    text = { Text("Select…", style = MaterialTheme.typography.bodyLarge) },
                                    leadingIcon = { Icon(Icons.Rounded.SelectAll, contentDescription = null) },
                                    onClick = { menu = false; dialog = ArchiveDialog.SelectMenu },
                                )
                                if (s.canUpdate) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.archive_add_files), style = MaterialTheme.typography.bodyLarge) },
                                        onClick = { menu = false; pick.launch(arrayOf("*/*")) },
                                    )
                                }
                                if (s.isApk) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.common_sign_apk), style = MaterialTheme.typography.bodyLarge) },
                                        onClick = { menu = false; actions.onSignApk(s.path) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.archive_show_in_files), style = MaterialTheme.typography.bodyLarge) },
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
            InnerPath(
                name = s.name,
                dir = s.dir,
                encrypted = s.isArchiveEncrypted,
                unlocked = s.hasSessionPassword,
                onNavigateDir = vm::enter,
                onLockClick = vm::onLockIconClick,
            )

            if (searchVisible) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp)) {
                    OutlinedTextField(
                        value = s.searchQuery,
                        onValueChange = vm::setSearchQuery,
                        placeholder = { Text(if (s.searchRecursive) "Search in subfolders…" else "Filter files in this folder…") },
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
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = s.searchRecursive,
                            onClick = { vm.setSearchRecursive(!s.searchRecursive) },
                            label = { Text("Include subfolders") },
                        )
                    }
                }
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
                    Text(s.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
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

    if (activeImageViewer != null) {
        ArchiveImageViewerOverlay(
            images = activeImageViewer.images,
            initialIndex = activeImageViewer.initialIndex,
            materialize = vm::materialize,
            onPageChanged = { entry -> vm.prefetchNeighbors(entry.path) },
            onOpenWith = { entry -> vm.prepareOpenWith(entry, ::launchOpenWith) },
            onShare = { entry -> vm.prepareShare(setOf(entry.path), ::launchShare) },
            onProperties = { entry -> vm.showProperties(entry) },
            onDismiss = { dialog = ArchiveDialog.None },
        )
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
        ArchiveDialog.None, is ArchiveDialog.ImageViewer -> Unit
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
    onNavigateDir: (String) -> Unit,
    onLockClick: () -> Unit,
) {
    val segments = remember(dir) {
        if (dir.isEmpty()) emptyList() else dir.split('/').filter { it.isNotEmpty() }
    }
    val scrollState = rememberScrollState()
    LaunchedEffect(dir, segments.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val rootActive = segments.isEmpty()
                Text(
                    isolated(name.uppercase()),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (rootActive) FontWeight.Bold else FontWeight.Medium,
                    color = if (rootActive) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    },
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onNavigateDir("") }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                segments.forEachIndexed { index, part ->
                    val targetPath = segments.subList(0, index + 1).joinToString("/")
                    val isLast = index == segments.lastIndex
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        isolated(part.uppercase()),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                        color = if (isLast) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        },
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onNavigateDir(targetPath) }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
            if (encrypted) {
                IconButton(
                    onClick = onLockClick,
                    modifier = Modifier.padding(start = 4.dp).size(36.dp),
                ) {
                    Icon(
                        imageVector = if (unlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = if (unlocked) "Unlocked archive" else "Locked archive",
                        tint = if (unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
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
                    val isVideo = !entry.isDirectory && isVideoEntryName(entry.name)
                    val bitmap by produceState<Bitmap?>(null, thumbFile) {
                        value = thumbFile?.let { file ->
                            withContext(Dispatchers.IO) { decodeScaledBitmap(file, 256) }
                        }
                    }

                    Surface(
                        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .combinedClickable(
                                onClick = { if (selecting) onToggle(entry) else onOpen(entry) },
                                onLongClick = { onToggle(entry) },
                            ),
                    ) {
                        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (entry.isDirectory) colors.secondaryContainer else colors.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap!!.asImageBitmap(),
                                        contentDescription = entry.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                                        contentDescription = null,
                                        tint = if (entry.isDirectory) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                        modifier = Modifier.size(34.dp),
                                    )
                                }
                                if (isVideo) {
                                    Box(
                                        Modifier
                                            .align(Alignment.Center)
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.58f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Video",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                if (entry.encrypted) {
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(colors.surface.copy(alpha = 0.85f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(12.dp), tint = colors.onSurface)
                                    }
                                }
                                if (selected) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(colors.primary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.onPrimary)
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                entry.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArchiveImageViewerOverlay(
    images: List<ArchiveEntry>,
    initialIndex: Int,
    materialize: suspend (ArchiveEntry) -> File,
    onPageChanged: (ArchiveEntry) -> Unit,
    onOpenWith: (ArchiveEntry) -> Unit,
    onShare: (ArchiveEntry) -> Unit,
    onProperties: (ArchiveEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val safeInitial = initialIndex.coerceIn(0, (images.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { images.size })
    val scope = rememberCoroutineScope()
    val currentEntry = images.getOrNull(pagerState.currentPage)
    var currentZoomed by remember { mutableStateOf(false) }

    BackHandler(onBack = onDismiss)

    LaunchedEffect(pagerState.currentPage) {
        currentZoomed = false
        images.getOrNull(pagerState.currentPage)?.let(onPageChanged)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !currentZoomed,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val entry = images[page]
            var scale by remember(entry.path) { mutableFloatStateOf(1f) }
            var offset by remember(entry.path) { mutableStateOf(Offset.Zero) }

            LaunchedEffect(scale, pagerState.currentPage) {
                if (pagerState.currentPage == page) {
                    currentZoomed = scale > 1.01f
                }
            }

            val loaded by produceState<Result<Bitmap>?>(null, entry.path) {
                value = runCatching {
                    val file = materialize(entry)
                    withContext(Dispatchers.IO) {
                        decodeScaledBitmap(file, 2048) ?: error("Unable to decode image")
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(entry.path) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.01f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                        )
                    }
                    .pointerInput(entry.path, scale > 1.01f) {
                        if (scale > 1.01f) {
                            detectTransformGestures(panZoomLock = false) { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                if (nextScale <= 1.01f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    val maxX = (size.width * (nextScale - 1f)) / 2f
                                    val maxY = (size.height * (nextScale - 1f)) / 2f
                                    scale = nextScale
                                    offset = Offset(
                                        x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                        y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                                    )
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loaded == null -> LoadingIndicator()
                    loaded!!.isSuccess -> {
                        val bmp = loaded!!.getOrNull()
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = entry.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    },
                            )
                        }
                    }
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(48.dp))
                        Text(
                            loaded!!.exceptionOrNull()?.message ?: "Unable to load image",
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Black.copy(alpha = 0.65f),
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White,
            ),
            navigationIcon = {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
                }
            },
            title = {
                Column {
                    Text(
                        currentEntry?.name.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (images.isNotEmpty()) {
                        Text(
                            "${pagerState.currentPage + 1} / ${images.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.75f),
                        )
                    }
                }
            },
            actions = {
                if (currentEntry != null) {
                    IconButton(onClick = { onOpenWith(currentEntry) }) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = "Open with")
                    }
                    IconButton(onClick = { onShare(currentEntry) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share")
                    }
                    IconButton(onClick = { onProperties(currentEntry) }) {
                        Icon(Icons.Rounded.Info, contentDescription = "Properties")
                    }
                }
            },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        if (images.size > 1) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.6f),
                ) {
                    IconButton(
                        enabled = pagerState.currentPage > 0,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                            }
                        },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.NavigateBefore,
                            contentDescription = null,
                            tint = if (pagerState.currentPage > 0) Color.White else Color.White.copy(alpha = 0.35f),
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.6f),
                ) {
                    IconButton(
                        enabled = pagerState.currentPage < images.lastIndex,
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.NavigateNext,
                            contentDescription = null,
                            tint = if (pagerState.currentPage < images.lastIndex) Color.White else Color.White.copy(alpha = 0.35f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortDialog(
    current: ArchiveSort,
    onSelectField: (ArchiveSortField) -> Unit,
    onToggleDirection: () -> Unit,
    onFoldersFirst: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val fields = listOf(
        ArchiveSortField.NAME to "Name",
        ArchiveSortField.SIZE to "Size",
        ArchiveSortField.DATE to "Date modified",
        ArchiveSortField.TYPE to "Type",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                fields.forEach { (field, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(selected = current.field == field, role = Role.RadioButton, onClick = { onSelectField(field) })
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current.field == field, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp).weight(1f))
                        if (current.field == field) {
                            Text(
                                if (current.ascending) "A → Z" else "Z → A",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onToggleDirection).padding(horizontal = 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Order", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(
                        if (current.ascending) "Ascending" else "Descending",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Folders first", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = current.foldersFirst, onCheckedChange = onFoldersFirst)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok), style = MaterialTheme.typography.labelLarge) } },
    )
}

@Composable
private fun SelectModeDialog(
    hasSelection: Boolean,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onClear: () -> Unit,
    onSelectByType: (ArchiveSelectionType) -> Unit,
    onDismiss: () -> Unit,
) {
    val typeOptions = listOf(
        ArchiveSelectionType.IMAGES to "Images",
        ArchiveSelectionType.FOLDERS to "Folders",
        ArchiveSelectionType.FILES to "Files",
        ArchiveSelectionType.VIDEOS to "Videos",
        ArchiveSelectionType.AUDIO to "Audio",
        ArchiveSelectionType.DOCUMENTS to "Documents",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SelectRow("Select all", onSelectAll)
                SelectRow("Invert selection", onInvert)
                if (hasSelection) {
                    SelectRow("Clear selection", onClear)
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(
                    "By type",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
                typeOptions.forEach { (type, label) ->
                    SelectRow(label) { onSelectByType(type) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel), style = MaterialTheme.typography.labelLarge) } },
    )
}

@Composable
private fun SelectRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PropertiesDialog(
    props: ArchiveProperties,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sizeText = Formatter.formatFileSize(context, props.size)
    val compressedText = if (props.compressedSize >= 0L) {
        val formatted = Formatter.formatFileSize(context, props.compressedSize)
        val ratio = props.compressionRatioPercent
        if (ratio != null) "$formatted ($ratio% saved)" else formatted
    } else {
        "—"
    }
    val dateText = if (props.time >= FIRST_REAL_TIME) {
        val d = Date(props.time)
        "${DateFormat.getMediumDateFormat(context).format(d)} ${DateFormat.getTimeFormat(context).format(d)}"
    } else {
        "—"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Properties", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PropertyLine("Name", props.name)
                PropertyLine("Path", props.path.ifEmpty { "/" }, mono = true)
                PropertyLine("Type", if (props.isDirectory) "Folder" else props.mimeType)
                PropertyLine("Size", sizeText)
                PropertyLine("Compressed", compressedText)
                if (props.isDirectory || props.fileCount > 1) {
                    PropertyLine("Contents", "${props.fileCount} files")
                }
                PropertyLine("Modified", dateText)
                PropertyLine("Encryption", if (props.encrypted) "Encrypted" else "None")
                PropertyLine("Method", if (props.stored) "Stored (uncompressed)" else "Compressed")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok), style = MaterialTheme.typography.labelLarge) } },
    )
}

@Composable
private fun PropertyLine(label: String, value: String, mono: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun UpRow(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val parentLabel = stringResource(R.string.archive_parent_folder)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = parentLabel, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ArrowUpward, contentDescription = null, tint = colors.onSurfaceVariant)
        }
        Text("..", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
    }
}

private const val FIRST_REAL_TIME = 378_691_200_000L

private val videoExtensions = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v")

private fun isVideoEntryName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase(Locale.ROOT) in videoExtensions

private fun ArchiveEntry.toFileItem(localPath: String? = null) = FileItem(
    name = name,
    path = localPath ?: path,
    isDirectory = isDirectory,
    size = size.coerceAtLeast(0),
    lastModified = if (time < FIRST_REAL_TIME) 0 else time,
    isHidden = false,
    canRead = true,
    canWrite = false,
)

@Composable
private fun ModifiedDialog(
    modified: List<OpenedEntry>,
    canUpdate: Boolean,
    onUpdate: () -> Unit,
    onDiscard: () -> Unit,
    onIgnore: () -> Unit,
    onLocate: (File) -> Unit,
) {
    if (!canUpdate) {
        AlertDialog(
            onDismissRequest = onIgnore,
            title = { Text(stringResource(R.string.archive_cant_update_title)) },
            text = { Text(stringResource(R.string.archive_cant_update_text)) },
            confirmButton = { TextButton(onClick = onIgnore) { Text(stringResource(R.string.common_ok)) } },
            dismissButton = { TextButton(onClick = { onLocate(modified.first().file) }) { Text(stringResource(R.string.archive_locate_file)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.archive_update_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (modified.size == 1) {
                    Text(stringResource(R.string.archive_modified_one, modified.first().entry.substringAfterLast('/')))
                } else {
                    Text(stringResource(R.string.archive_modified_many))
                    modified.forEach {
                        Text(it.entry, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onUpdate) { Text(stringResource(R.string.archive_update)) } },
        dismissButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.common_discard)) } },
    )
}

@Composable
private fun ExtractDialog(
    archivePath: String,
    count: Int,
    otherPaneDir: String?,
    onConfirm: (dest: String, inBackground: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val parent = File(archivePath).parent ?: "/"
    val separate = File(parent, ArchiveManager.extractionFolderName(File(archivePath).name)).path
    val intoNew = stringResource(R.string.archive_into_new_folder)
    val nextTo = stringResource(R.string.archive_next_to_archive)
    val otherPane = stringResource(R.string.archive_other_pane_folder)
    val options = buildList {
        add(intoNew to separate)
        add(nextTo to parent)
        if (otherPaneDir != null && otherPaneDir != parent) add(otherPane to otherPaneDir)
    }
    var choice by remember { mutableStateOf(0) }
    var dest by remember { mutableStateOf(options[0].second) }
    var inBackground by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }

    if (showPicker) {
        val initialDir = remember(dest) {
            val f = File(dest.trim())
            when {
                f.isDirectory -> f
                f.parentFile?.isDirectory == true -> f.parentFile!!
                else -> Environment.getExternalStorageDirectory() ?: File("/")
            }
        }
        FolderPickerDialog(
            initialDir = initialDir,
            onSelect = { selectedPath ->
                dest = selectedPath
                choice = options.indexOfFirst { it.second == selectedPath }
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count == 0) stringResource(R.string.archive_extract_all) else pluralStringResource(R.plurals.archive_extract_items, count, count)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEachIndexed { i, (label, target) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(selected = choice == i, role = Role.RadioButton, onClick = { choice = i; dest = target })
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == i, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                OutlinedTextField(
                    value = dest,
                    onValueChange = {
                        dest = it
                        choice = options.indexOfFirst { opt -> opt.second == it }
                    },
                    label = { Text(stringResource(R.string.archive_extract_to)) },
                    trailingIcon = {
                        IconButton(onClick = { showPicker = true }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = stringResource(R.string.archive_extract_to))
                        }
                    },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { inBackground = !inBackground }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = inBackground, onCheckedChange = { inBackground = it })
                    Spacer(Modifier.width(6.dp))
                    Text("Extract in background", style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(dest.trim(), inBackground) }, enabled = dest.isNotBlank()) {
                Text(stringResource(R.string.archive_extract))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FolderPickerDialog(
    initialDir: File,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val storageRoot = remember { Environment.getExternalStorageDirectory()?.absolutePath ?: "/storage/emulated/0" }
    var currentDir by remember(initialDir) { mutableStateOf(initialDir) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var showNewFolder by remember { mutableStateOf(false) }

    val folders by produceState<List<File>?>(null, currentDir, refreshKey) {
        value = withContext(Dispatchers.IO) {
            currentDir.listFiles()
                ?.filter { it.isDirectory && !it.isHidden }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
        }
    }
    val parent = currentDir.parentFile
    val canGoUp = remember(currentDir, storageRoot) {
        parent != null && (currentDir.absolutePath != storageRoot || parent.listFiles() != null) && parent.canRead()
    }
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    LaunchedEffect(currentDir) { listState.scrollToItem(0) }

    if (showNewFolder) {
        InputDialog(
            title = "New folder",
            label = "Folder name",
            initial = "",
            select = InputSelection.ALL,
            onConfirm = { name ->
                val clean = name.trim()
                if (clean.isNotEmpty() && !clean.contains('/')) {
                    val created = File(currentDir, clean)
                    if (created.mkdirs() || created.isDirectory) {
                        currentDir = created
                        refreshKey++
                    }
                }
                showNewFolder = false
            },
            onDismiss = { showNewFolder = false },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.archive_extract_to), modifier = Modifier.weight(1f))
                IconButton(onClick = { showNewFolder = true }) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New folder")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = colors.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            currentDir.name.ifBlank { "/" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            currentDir.absolutePath,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis,
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp)) {
                    val items = folders
                    if (items == null) {
                        LoadingIndicator(Modifier.align(Alignment.Center))
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (canGoUp && parent != null) {
                                item(key = "..") { UpRow { currentDir = parent } }
                            }
                            if (items.isEmpty()) {
                                item(key = "empty") {
                                    Text(
                                        stringResource(R.string.archive_empty_folder),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 24.dp),
                                    )
                                }
                            }
                            items(items, key = { it.absolutePath }) { dir ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { currentDir = dir }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.secondaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Folder, contentDescription = null, tint = colors.onSecondaryContainer)
                                    }
                                    Text(
                                        dir.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(currentDir.absolutePath) }) {
                Text(stringResource(R.string.common_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

private fun decodeScaledBitmap(file: File, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    var sample = 1
    while ((w / (sample * 2)) >= maxDim && (h / (sample * 2)) >= maxDim) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.path,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )
}

private fun fileProviderUri(context: Context, file: File): Uri {
    val authorities = runCatching {
        @Suppress("DEPRECATION")
        val pkg = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PROVIDERS,
        )
        pkg.providers
            ?.filter { it.name.contains("FileProvider", ignoreCase = true) }
            ?.mapNotNull { it.authority?.split(';')?.firstOrNull() }
            .orEmpty()
    }.getOrDefault(emptyList())

    val candidates = (authorities + listOf(
        "${context.packageName}.fileprovider",
        "${context.packageName}.provider",
    )).distinct()

    for (auth in candidates) {
        runCatching { return FileProvider.getUriForFile(context, auth, file) }
    }
    throw IllegalStateException("FileProvider not configured for ${file.name}")
}

private fun copyToDir(context: Context, uri: Uri, dir: File): File? = runCatching {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    val safe = name.replace('/', '_')
    val out = File(dir, safe)
    context.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } } ?: return null
    out
}.getOrNull()
