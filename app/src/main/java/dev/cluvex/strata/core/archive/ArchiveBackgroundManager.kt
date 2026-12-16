package dev.cluvex.strata.core.archive

import dev.cluvex.strata.core.fs.FileAccess
import dev.cluvex.strata.core.fs.LocalFileAccess
import dev.cluvex.strata.core.fs.OpProgress
import dev.cluvex.strata.core.model.FileItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class ArchiveTaskKind {
    EXTRACT,
    CREATE,
    CREATE_EACH,
}

enum class ArchiveTaskStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class ArchiveBackgroundTask(
    val id: String,
    val kind: ArchiveTaskKind,
    val title: String,
    val targetPath: String,
    val status: ArchiveTaskStatus = ArchiveTaskStatus.RUNNING,
    val currentName: String = "",
    val doneFiles: Int = 0,
    val totalFiles: Int = -1,
    val doneBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val createdPaths: List<String> = emptyList(),
    val failedItems: List<String> = emptyList(),
    val errorMessage: String? = null,
) {
    val isActive: Boolean get() = status == ArchiveTaskStatus.RUNNING

    val progressFraction: Float?
        get() = when {
            totalFiles > 0 -> (doneFiles.toFloat() / totalFiles.toFloat()).coerceIn(0f, 1f)
            totalBytes > 0L -> (doneBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> null
        }
}

object ArchiveBackgroundManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _tasks = MutableStateFlow<List<ArchiveBackgroundTask>>(emptyList())
    val tasks: StateFlow<List<ArchiveBackgroundTask>> = _tasks.asStateFlow()

    val hasActiveTasks: Boolean
        get() = _tasks.value.any { it.isActive }

    fun enqueueExtract(
        archivePath: String,
        destDir: String,
        title: String = File(archivePath).name,
        from: FileAccess = LocalFileAccess,
        to: FileAccess = LocalFileAccess,
        password: CharArray? = null,
        selection: ArchiveSelection? = null,
        onComplete: ((ArchiveBackgroundTask) -> Unit)? = null,
    ): String {
        val pwCopy = password?.copyOf()
        return launchTask(
            kind = ArchiveTaskKind.EXTRACT,
            title = title,
            targetPath = destDir,
            flowProvider = {
                ArchiveManager.extract(
                    archivePath = archivePath,
                    destDir = destDir,
                    from = from,
                    to = to,
                    password = pwCopy,
                    selection = selection,
                )
            },
            onCleanup = { pwCopy?.fill('\u0000') },
            onComplete = onComplete,
        )
    }

    fun enqueueCreate(
        items: List<FileItem>,
        destPath: String,
        options: ArchiveOptions = ArchiveOptions(),
        from: FileAccess = LocalFileAccess,
        to: FileAccess = LocalFileAccess,
        onComplete: ((ArchiveBackgroundTask) -> Unit)? = null,
    ): String {
        val safeOptions = options.copy(password = options.password?.copyOf())
        return launchTask(
            kind = ArchiveTaskKind.CREATE,
            title = File(destPath).name,
            targetPath = destPath,
            flowProvider = {
                ArchiveCreator.create(
                    items = items,
                    destPath = destPath,
                    options = safeOptions,
                    from = from,
                    to = to,
                )
            },
            onCleanup = { safeOptions.wipePassword() },
            onComplete = onComplete,
        )
    }

    fun enqueueCreateEach(
        items: List<FileItem>,
        destDir: String,
        options: ArchiveOptions = ArchiveOptions(),
        from: FileAccess = LocalFileAccess,
        to: FileAccess = LocalFileAccess,
        onComplete: ((ArchiveBackgroundTask) -> Unit)? = null,
    ): String {
        val safeOptions = options.copy(password = options.password?.copyOf())
        return launchTask(
            kind = ArchiveTaskKind.CREATE_EACH,
            title = File(destDir).name.ifEmpty { destDir },
            targetPath = destDir,
            flowProvider = {
                ArchiveCreator.createEach(
                    items = items,
                    destDir = destDir,
                    options = safeOptions,
                    from = from,
                    to = to,
                )
            },
            onCleanup = { safeOptions.wipePassword() },
            onComplete = onComplete,
        )
    }

    fun cancel(taskId: String) {
        jobs.remove(taskId)?.cancel()
        updateTask(taskId) { task ->
            if (task.isActive) task.copy(status = ArchiveTaskStatus.CANCELLED) else task
        }
    }

    fun dismiss(taskId: String) {
        if (jobs.containsKey(taskId)) return
        _tasks.update { list -> list.filterNot { it.id == taskId } }
    }

    fun clearFinished() {
        _tasks.update { list -> list.filter { it.isActive } }
    }

    private fun launchTask(
        kind: ArchiveTaskKind,
        title: String,
        targetPath: String,
        flowProvider: () -> Flow<OpProgress>,
        onCleanup: () -> Unit,
        onComplete: ((ArchiveBackgroundTask) -> Unit)?,
    ): String {
        val id = UUID.randomUUID().toString()
        val initial = ArchiveBackgroundTask(
            id = id,
            kind = kind,
            title = title,
            targetPath = targetPath,
        )
        _tasks.update { listOf(initial) + it }

        val job = scope.launch {
            try {
                flowProvider().collect { progress ->
                    when (progress) {
                        is OpProgress.Running -> updateTask(id) { task ->
                            task.copy(
                                currentName = progress.currentName,
                                doneBytes = progress.doneBytes,
                                totalBytes = progress.totalBytes,
                                doneFiles = progress.doneFiles,
                                totalFiles = progress.totalFiles,
                            )
                        }

                        is OpProgress.Finished -> updateTask(id) { task ->
                            val finalStatus = if (progress.failed.isNotEmpty() && progress.okCount == 0) {
                                ArchiveTaskStatus.FAILED
                            } else {
                                ArchiveTaskStatus.COMPLETED
                            }
                            task.copy(
                                status = finalStatus,
                                doneFiles = progress.okCount,
                                totalFiles = progress.okCount.coerceAtLeast(task.totalFiles),
                                createdPaths = progress.created,
                                failedItems = progress.failed,
                                errorMessage = progress.failed.firstOrNull(),
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                updateTask(id) { task ->
                    task.copy(status = ArchiveTaskStatus.CANCELLED)
                }
            } catch (e: Throwable) {
                updateTask(id) { task ->
                    task.copy(
                        status = ArchiveTaskStatus.FAILED,
                        errorMessage = e.message ?: e::class.java.simpleName,
                    )
                }
            } finally {
                onCleanup()
                jobs.remove(id)
                _tasks.value.firstOrNull { it.id == id }?.let { finished ->
                    onComplete?.invoke(finished)
                }
            }
        }
        jobs[id] = job
        return id
    }

    private fun updateTask(taskId: String, transform: (ArchiveBackgroundTask) -> ArchiveBackgroundTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }
}
