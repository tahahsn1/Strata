package dev.cluvex.strata.core.archive

import dev.cluvex.strata.R
import dev.cluvex.strata.core.fs.FileAccess
import dev.cluvex.strata.core.fs.FsUtil
import dev.cluvex.strata.core.fs.LocalFileAccess
import dev.cluvex.strata.core.fs.OpProgress
import dev.cluvex.strata.core.i18n.tr
import dev.cluvex.strata.core.model.FileItem
import dev.cluvex.strata.core.nativebridge.NativeBridge
import dev.cluvex.strata.core.nativebridge.RarSink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import net.lingala.zip4j.ZipFile as Zip4jFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.io.inputstream.ZipInputStream as Zip4jInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.StrataAesDecoder
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections

data class ArchiveSelection(val paths: Set<String>, val base: String = "") {
    private val clean = paths.map(ArchiveTree::normalize).filter { it.isNotEmpty() }
    private val cleanBase = ArchiveTree.normalize(base)

    fun target(entryName: String): String? {
        val name = ArchiveTree.normalize(entryName)
        if (name.isEmpty()) return null
        val selected = clean.isEmpty() || clean.any { name == it || name.startsWith("$it/") }
        if (!selected) return null
        if (cleanBase.isEmpty()) return name
        return if (name.startsWith("$cleanBase/")) name.removePrefix("$cleanBase/") else null
    }
}

class PasswordRequiredException(val archiveName: String) : IOException(tr(R.string.archive_password_required, archiveName))

class WrongPasswordException(val archiveName: String) : IOException(tr(R.string.archive_wrong_password))

object ArchiveManager {

    private const val IO_BUFFER_SIZE = 128 * 1024

    init {
        StrataAesDecoder.install()
    }

    private val tarballSuffixes = listOf(".tar.gz", ".tgz", ".tar.bz2", ".tbz2", ".tar.xz", ".txz", ".tar.zst", ".tar.zstd", ".tar.lz4", ".tar")
    private val zipSuffixes = listOf(".zip", ".jar", ".apk", ".apks", ".xapk", ".apkm", ".war", ".aar")
    private val singleSuffixes = listOf(".gz", ".bz2", ".xz", ".zst", ".zstd", ".lz4")

    fun isExtractable(name: String): Boolean {
        val n = name.lowercase()
        return zipSuffixes.any { n.endsWith(it) } ||
            n.endsWith(".7z") ||
            RarArchive.isRar(n) ||
            tarballSuffixes.any { n.endsWith(it) } ||
            singleSuffixes.any { n.endsWith(it) }
    }

    fun extractionFolderName(archiveName: String): String {
        val n = archiveName
        if (RarArchive.isRar(n)) return RarArchive.baseName(n).ifEmpty { "archive" }
        val suffix = (tarballSuffixes + zipSuffixes + singleSuffixes + ".7z")
            .firstOrNull { n.lowercase().endsWith(it) }
        return if (suffix != null) n.dropLast(suffix.length).ifEmpty { "archive" } else "${n}_extracted"
    }

    fun verifyPassword(
        archivePath: String,
        password: CharArray,
        from: FileAccess = LocalFileAccess,
    ) {
        val file = from.file(archivePath)
        if (password.isEmpty()) throw PasswordRequiredException(file.name)
        val name = file.name.lowercase()
        when {
            zipSuffixes.any { name.endsWith(it) } -> verifyZipPassword(file, password, from)
            name.endsWith(".7z") -> verifySevenZPassword(file, password, from)
            RarArchive.isRar(name) -> {
                val readable = RarArchive.readable(file, from)
                try {
                    RarArchive.list(readable.path, password, file.name)
                } finally {
                    readable.cleanup()
                }
            }
        }
    }

    fun extract(
        archivePath: String,
        destDir: String,
        from: FileAccess = LocalFileAccess,
        to: FileAccess = LocalFileAccess,
        password: CharArray? = null,
        selection: ArchiveSelection? = null,
    ): Flow<OpProgress> = flow {
        val file = from.file(archivePath)
        val name = file.name.lowercase()
        val dest = to.file(destDir)
        val createdDest = !FsUtil.exists(dest, to)
        if (!dest.isDirectory && !dest.mkdirs()) throw IOException(tr(R.string.archive_cannot_create, dest.name))
        val out = Output(dest, to, selection)
        val pw = password?.takeIf { it.isNotEmpty() }
        val spaceCheck: (Long) -> Unit = { requiredBytes ->
            if (to === LocalFileAccess && requiredBytes > 0L) {
                ensureFreeSpace(dest, requiredBytes)
            }
        }
        val count = try {
            when {
                zipSuffixes.any { name.endsWith(it) } -> extractZip(file, from, out, pw, spaceCheck)
                name.endsWith(".7z") -> extractSevenZ(file, from, out, pw, selection == null)
                RarArchive.isRar(name) -> extractRar(file, from, out, pw, spaceCheck)
                tarballSuffixes.any { name.endsWith(it) } -> extractTar(file, name, from, out)
                singleSuffixes.any { name.endsWith(it) } -> extractSingle(file, name, from, out)
                else -> throw IllegalArgumentException(tr(R.string.archive_unsupported, file.name))
            }
        } catch (e: Throwable) {
            val retryable = e is PasswordRequiredException || e is WrongPasswordException || e is CancellationException
            if (createdDest && retryable) runCatching { FsUtil.deleteRecursively(dest, to) }
            throw if (e is DestinationException) IOException(e.message, e.cause) else e
        }
        emit(OpProgress.Finished(count, emptyList(), created = listOf(dest.absolutePath)))
    }.flowOn(Dispatchers.IO)

    fun createZip(
        items: List<FileItem>,
        destZipPath: String,
        from: FileAccess = LocalFileAccess,
        to: FileAccess = LocalFileAccess,
    ): Flow<OpProgress> = ArchiveCreator.create(items, destZipPath, ArchiveOptions(ArchiveFormat.ZIP), from, to)

    private fun ensureFreeSpace(dest: File, requiredBytes: Long) {
        var probe: File? = dest
        while (probe != null && !probe.exists()) {
            probe = probe.parentFile
        }
        val usable = probe?.usableSpace ?: return
        if (usable > 0L && requiredBytes > usable) {
            throw IOException("Not enough free space in destination")
        }
    }

    private fun verifyZipPassword(file: File, password: CharArray, from: FileAccess) {
        if (file.canRead()) {
            Zip4jFile(file, password).use { z ->
                val sample = try {
                    z.fileHeaders.firstOrNull { !it.isDirectory && it.isEncrypted }
                } catch (e: ZipException) {
                    throw mapZipException(e, file.name, encrypted = true)
                } ?: return
                try {
                    z.getInputStream(sample).use { input ->
                        val buf = ByteArray(4096)
                        input.read(buf)
                    }
                } catch (e: ZipException) {
                    throw mapZipException(e, file.name, encrypted = true)
                } catch (_: IOException) {
                    throw WrongPasswordException(file.name)
                }
            }
        } else {
            try {
                Zip4jInputStream(from.openInput(file).buffered(), password).use { zin ->
                    while (true) {
                        val entry = zin.nextEntry ?: break
                        if (!entry.isDirectory) {
                            val buf = ByteArray(4096)
                            zin.read(buf)
                            break
                        }
                    }
                }
            } catch (_: IOException) {
                throw WrongPasswordException(file.name)
            }
        }
    }

    private fun verifySevenZPassword(file: File, password: CharArray, from: FileAccess) {
        try {
            SevenZFile.builder()
                .setSeekableByteChannel(from.openReadChannel(file))
                .setPassword(password)
                .get().use { sevenZ ->
                    val entry = sevenZ.nextEntry
                    if (entry != null && !entry.isDirectory && entry.hasStream()) {
                        val buf = ByteArray(4096)
                        sevenZ.read(buf)
                    }
                }
        } catch (_: org.apache.commons.compress.PasswordRequiredException) {
            throw PasswordRequiredException(file.name)
        } catch (_: IOException) {
            throw WrongPasswordException(file.name)
        }
    }

    private class Output(dest: File, private val access: FileAccess, private val selection: ArchiveSelection? = null) {
        private val base: File = dest.canonicalFile
        private val basePath: String = base.path

        fun map(entryName: String): String? = if (selection == null) entryName else selection.target(entryName)

        fun child(entryName: String): File {
            val out = access.child(base, entryName)
            val canonical = out.canonicalPath
            if (canonical != basePath && !canonical.startsWith(basePath.trimEnd(File.separatorChar) + File.separator)) {
                throw SecurityException(tr(R.string.archive_path_traversal, entryName))
            }
            return out
        }

        fun dir(entryName: String) {
            val name = map(entryName) ?: return
            child(name).mkdirs()
        }

        inner class Opened(private val file: File, private val stream: OutputStream) {
            fun write(bytes: ByteArray, length: Int) {
                try {
                    stream.write(bytes, 0, length)
                } catch (e: IOException) {
                    throw DestinationException(e)
                }
            }

            fun close() = runCatching { stream.close() }

            fun discard() {
                close()
                runCatching { FsUtil.deleteRecursively(file, access) }
            }
        }

        fun openEntry(entryName: String): Opened? {
            val name = map(entryName) ?: return null
            val out = child(name)
            out.parentFile?.let { if (!it.isDirectory) it.mkdirs() }
            val stream = try {
                access.openOutput(out)
            } catch (e: IOException) {
                throw DestinationException(e)
            }
            return Opened(out, stream)
        }

        fun write(entryName: String, input: InputStream, ensureActive: () -> Unit = {}) {
            val name = map(entryName) ?: return
            val out = child(name)
            out.parentFile?.let { if (!it.isDirectory) it.mkdirs() }
            val stream = try {
                access.openOutput(out)
            } catch (e: IOException) {
                throw DestinationException(e)
            }
            try {
                stream.use { o ->
                    val buf = ByteArray(IO_BUFFER_SIZE)
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        try {
                            o.write(buf, 0, n)
                        } catch (e: IOException) {
                            throw DestinationException(e)
                        }
                    }
                }
            } catch (e: Throwable) {
                runCatching { FsUtil.deleteRecursively(out, access) }
                throw e
            }
        }
    }

    private class DestinationException(cause: IOException) : IOException(cause.message, cause)

    private fun mapZipException(e: ZipException, archiveName: String, encrypted: Boolean): Exception = when (e.type) {
        ZipException.Type.WRONG_PASSWORD -> WrongPasswordException(archiveName)
        ZipException.Type.CHECKSUM_MISMATCH -> if (encrypted) WrongPasswordException(archiveName) else IOException(e.message, e)
        else -> IOException(e.message, e)
    }

    private suspend fun FlowCollector<OpProgress>.extractZip(
        file: File,
        from: FileAccess,
        out: Output,
        password: CharArray?,
        checkSpace: (Long) -> Unit,
    ): Int {
        if (file.canRead()) {
            return extractZipLocal(file, out, password, checkSpace)
        }
        return extractZipStreaming(file, from, out, password, checkSpace)
    }

    private suspend fun FlowCollector<OpProgress>.extractZipLocal(
        file: File,
        out: Output,
        password: CharArray?,
        checkSpace: (Long) -> Unit,
    ): Int {
        val job = currentCoroutineContext()[Job]
        val checkActive = { job?.ensureActive() ?: Unit }
        val zip = if (password != null) Zip4jFile(file, password) else Zip4jFile(file)
        return zip.use { z ->
            val allHeaders = try {
                z.fileHeaders
            } catch (e: ZipException) {
                throw mapZipException(e, file.name, encrypted = password != null)
            }
            val matched = allHeaders.filter { out.map(it.fileName) != null }
            if (matched.isEmpty()) return@use 0

            val needsPassword = matched.any { it.isEncrypted }
            if (needsPassword && password == null) {
                throw PasswordRequiredException(file.name)
            }

            val requiredBytes = matched.sumOf { if (it.isDirectory) 0L else it.uncompressedSize.coerceAtLeast(0L) }
            checkSpace(requiredBytes)

            val total = matched.size
            var count = 0
            for (header in matched) {
                checkActive()
                emit(OpProgress.Running(header.fileName, count.toLong(), total.toLong(), count, total))
                if (header.isDirectory) {
                    out.dir(header.fileName)
                } else {
                    try {
                        z.getInputStream(header).use { input ->
                            out.write(header.fileName, input, checkActive)
                        }
                    } catch (e: DestinationException) {
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ZipException) {
                        throw mapZipException(e, file.name, encrypted = header.isEncrypted)
                    } catch (e: IOException) {
                        if (header.isEncrypted) throw WrongPasswordException(file.name)
                        throw e
                    }
                }
                count++
            }
            count
        }
    }

    private suspend fun FlowCollector<OpProgress>.extractZipStreaming(
        file: File,
        from: FileAccess,
        out: Output,
        password: CharArray?,
        checkSpace: (Long) -> Unit,
    ): Int {
        val job = currentCoroutineContext()[Job]
        val checkActive = { job?.ensureActive() ?: Unit }
        val encrypted: Boolean
        val total: Int
        ZipFile.builder().setSeekableByteChannel(from.openReadChannel(file)).get().use { zip ->
            val matched = Collections.list(zip.entries).filter { out.map(it.name) != null }
            total = matched.size
            if (total == 0) return 0
            val requiredBytes = matched.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }
            checkSpace(requiredBytes)
            encrypted = matched.any { it.generalPurposeBit.usesEncryption() }
            if (!encrypted) {
                matched.forEachIndexed { i, entry ->
                    checkActive()
                    emit(OpProgress.Running(entry.name, i.toLong(), total.toLong(), i, total))
                    if (entry.isDirectory) {
                        out.dir(entry.name)
                    } else {
                        zip.getInputStream(entry).use { out.write(entry.name, it, checkActive) }
                    }
                }
            }
        }
        if (!encrypted) return total
        if (password == null) throw PasswordRequiredException(file.name)
        return try {
            Zip4jInputStream(from.openInput(file).buffered(IO_BUFFER_SIZE), password).use { zin ->
                var count = 0
                while (true) {
                    val entry = zin.nextEntry ?: break
                    checkActive()
                    if (out.map(entry.fileName) == null) continue
                    emit(OpProgress.Running(entry.fileName, count.toLong(), total.toLong(), count, total))
                    if (entry.isDirectory) out.dir(entry.fileName) else out.write(entry.fileName, zin, checkActive)
                    count++
                }
                count
            }
        } catch (e: DestinationException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw WrongPasswordException(file.name)
        }
    }

    private suspend fun FlowCollector<OpProgress>.extractRar(
        file: File,
        from: FileAccess,
        out: Output,
        password: CharArray?,
        checkSpace: (Long) -> Unit,
    ): Int {
        val readable = RarArchive.readable(file, from)
        try {
            val headers = RarArchive.list(readable.path, password, file.name)
            val pw = password?.let(::String)
            val matchedHeaders = headers.filter { out.map(RarArchive.normalize(it.name)) != null }
            val encrypted = matchedHeaders.any { it.encrypted }
            if (pw == null && encrypted) throw PasswordRequiredException(file.name)
            val requiredBytes = matchedHeaders.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }
            checkSpace(requiredBytes)
            matchedHeaders.filter { it.isDirectory }.forEach { out.dir(RarArchive.normalize(it.name)) }
            val total = matchedHeaders.count { !it.isDirectory }
            return coroutineScope {
                val events = Channel<OpProgress>(Channel.CONFLATED)
                val worker = async(Dispatchers.IO) {
                    val job = coroutineContext[Job]
                    var done = 0
                    var current: Output.Opened? = null
                    val sink = object : RarSink {
                        override fun begin(name: String, size: Long, flags: Int): Boolean {
                            job?.ensureActive()
                            val entry = RarArchive.normalize(name)
                            current = out.openEntry(entry) ?: return false
                            events.trySend(OpProgress.Running(entry, done.toLong(), total.toLong(), done, total))
                            return true
                        }

                        override fun write(buffer: ByteArray, length: Int): Boolean {
                            job?.ensureActive()
                            current?.write(buffer, length)
                            return true
                        }

                        override fun end(ok: Boolean) {
                            val c = current ?: return
                            current = null
                            if (ok) {
                                c.close()
                                done++
                            } else {
                                c.discard()
                            }
                        }
                    }
                    try {
                        val code = NativeBridge.rarStream(readable.path, pw, sink)
                        if (code != 0) throw RarArchive.failure(code, file.name, pw != null, encrypted)
                        done
                    } finally {
                        current?.discard()
                        events.close()
                    }
                }
                for (e in events) emit(e)
                worker.await()
            }
        } finally {
            readable.cleanup()
        }
    }

    private suspend fun FlowCollector<OpProgress>.extractSevenZ(
        file: File,
        from: FileAccess,
        out: Output,
        password: CharArray?,
        clearKeysOnFinish: Boolean,
    ): Int = try {
        readSevenZ(file, from, out, password)
    } catch (e: org.apache.commons.compress.PasswordRequiredException) {
        throw PasswordRequiredException(file.name)
    } catch (e: IOException) {
        if (password != null && e !is DestinationException) throw WrongPasswordException(file.name)
        throw e
    } finally {
        if (clearKeysOnFinish) SevenZKeys.clear()
    }

    private suspend fun FlowCollector<OpProgress>.readSevenZ(
        file: File,
        from: FileAccess,
        out: Output,
        password: CharArray?,
    ): Int {
        val job = currentCoroutineContext()[Job]
        val checkActive = { job?.ensureActive() ?: Unit }
        return SevenZFile.builder()
            .setSeekableByteChannel(from.openReadChannel(file))
            .apply { if (password != null) setPassword(password) }
            .get().use { sevenZ ->
                val current = object : InputStream() {
                    override fun read(): Int = sevenZ.read()
                    override fun read(b: ByteArray, off: Int, len: Int): Int = sevenZ.read(b, off, len)
                }
                var count = 0
                var entry = sevenZ.nextEntry
                while (entry != null) {
                    checkActive()
                    if (out.map(entry.name) != null) {
                        emit(OpProgress.Running(entry.name, count.toLong(), -1, count, -1))
                        if (entry.isDirectory) out.dir(entry.name) else out.write(entry.name, current, checkActive)
                        count++
                    }
                    entry = sevenZ.nextEntry
                }
                count
            }
    }

    private suspend fun FlowCollector<OpProgress>.extractTar(
        file: File,
        name: String,
        from: FileAccess,
        out: Output,
    ): Int {
        val job = currentCoroutineContext()[Job]
        val checkActive = { job?.ensureActive() ?: Unit }
        return from.openInput(file).buffered(IO_BUFFER_SIZE).use { raw ->
            compressorFor(name, raw).use { decompressed ->
                TarArchiveInputStream(decompressed).use { tar ->
                    var count = 0
                    var entry = tar.nextEntry
                    while (entry != null) {
                        checkActive()
                        if (out.map(entry.name) != null) {
                            emit(OpProgress.Running(entry.name, count.toLong(), -1, count, -1))
                            if (entry.isDirectory) out.dir(entry.name) else out.write(entry.name, tar, checkActive)
                            count++
                        }
                        entry = tar.nextEntry
                    }
                    count
                }
            }
        }
    }

    private suspend fun FlowCollector<OpProgress>.extractSingle(
        file: File,
        name: String,
        from: FileAccess,
        out: Output,
    ): Int {
        val job = currentCoroutineContext()[Job]
        val checkActive = { job?.ensureActive() ?: Unit }
        val suffix = singleSuffixes.first { name.endsWith(it) }
        val outName = file.name.dropLast(suffix.length).ifEmpty { "${file.name}.out" }
        emit(OpProgress.Running(outName, 0, 1, 0, 1))
        from.openInput(file).buffered(IO_BUFFER_SIZE).use { raw ->
            compressorFor(name, raw).use { input -> out.write(outName, input, checkActive) }
        }
        return 1
    }

    private fun compressorFor(name: String, input: InputStream): InputStream = when {
        name.endsWith(".gz") || name.endsWith(".tgz") -> GzipCompressorInputStream(input)
        name.endsWith(".bz2") || name.endsWith(".tbz2") -> BZip2CompressorInputStream(input)
        name.endsWith(".xz") || name.endsWith(".txz") -> XZCompressorInputStream(input)
        name.endsWith(".zst") || name.endsWith(".zstd") -> ZstdCompressorInputStream(input)
        name.endsWith(".lz4") -> FramedLZ4CompressorInputStream(input)
        else -> input
    }
}
