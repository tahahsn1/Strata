package dev.cluvex.strata.core.archive

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.cluvex.strata.core.fs.FsUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

class ArchiveSession(
    val archivePath: String,
    baseCacheDir: File,
) {
    private val passwordLock = Any()
    private var password: CharArray? = null

    private val ioMutex = Mutex()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<File>>()

    val cacheRoot: File = File(baseCacheDir, "archive/${digest(archivePath)}")
    val filesDir: File = File(cacheRoot, "files")
    val thumbsDir: File = File(cacheRoot, ".thumbs")

    fun hasPassword(): Boolean = synchronized(passwordLock) {
        password != null && password!!.isNotEmpty()
    }

    fun passwordCopy(): CharArray? = synchronized(passwordLock) {
        password?.copyOf()
    }

    fun setPassword(newPassword: CharArray?) = synchronized(passwordLock) {
        password?.fill('\u0000')
        password = newPassword?.takeIf { it.isNotEmpty() }?.copyOf()
    }

    fun clearPassword() = synchronized(passwordLock) {
        password?.fill('\u0000')
        password = null
    }

    fun cachedFile(entryPath: String): File? {
        val clean = ArchiveTree.normalize(entryPath)
        val f = File(filesDir, clean)
        return if (f.isFile && f.length() > 0L) f else null
    }

    fun cachedThumbnail(entryPath: String): File? {
        val clean = ArchiveTree.normalize(entryPath)
        val thumb = File(thumbsDir, "${digest(clean)}.jpg")
        return if (thumb.isFile && thumb.length() > 0L) thumb else null
    }

    suspend fun <T> withWriteLock(block: suspend () -> T): T = ioMutex.withLock {
        block()
    }

    suspend fun materializeFile(entryPath: String): File {
        val clean = ArchiveTree.normalize(entryPath)
        cachedFile(clean)?.let { return it }

        while (true) {
            val existing = inFlight[clean]
            if (existing != null) {
                try {
                    return existing.await()
                } catch (_: CancellationException) {
                    cachedFile(clean)?.let { return it }
                    continue
                }
            }

            val deferred = CompletableDeferred<File>()
            if (inFlight.putIfAbsent(clean, deferred) != null) continue

            try {
                val extracted = withContext(Dispatchers.IO) {
                    ioMutex.withLock {
                        cachedFile(clean)?.let { return@withLock it }
                        filesDir.mkdirs()
                        try {
                            ArchiveManager.extract(
                                archivePath = archivePath,
                                destDir = filesDir.path,
                                password = passwordCopy(),
                                selection = ArchiveSelection(setOf(clean)),
                            ).collect { }
                        } catch (e: WrongPasswordException) {
                            clearPassword()
                            throw e
                        }
                        val target = File(filesDir, clean)
                        if (!target.isFile) {
                            throw IOException("Failed to extract entry: $clean")
                        }
                        target
                    }
                }
                deferred.complete(extracted)
                return extracted
            } catch (e: Throwable) {
                deferred.completeExceptionally(e)
                throw e
            } finally {
                inFlight.remove(clean, deferred)
            }
        }
    }

    suspend fun extractBatch(entryPaths: Set<String>): Map<String, File> {
        val cleanPaths = entryPaths.map(ArchiveTree::normalize).filter { it.isNotEmpty() }
        if (cleanPaths.isEmpty()) return emptyMap()

        val result = LinkedHashMap<String, File>()
        val missing = LinkedHashSet<String>()
        for (p in cleanPaths) {
            val cached = cachedFile(p)
            if (cached != null) result[p] = cached else missing.add(p)
        }
        if (missing.isEmpty()) return result

        val registered = LinkedHashMap<String, CompletableDeferred<File>>()
        val toExtract = LinkedHashSet<String>()
        for (p in missing) {
            val d = CompletableDeferred<File>()
            if (inFlight.putIfAbsent(p, d) == null) {
                registered[p] = d
                toExtract.add(p)
            }
        }

        if (toExtract.isNotEmpty()) {
            try {
                withContext(Dispatchers.IO) {
                    ioMutex.withLock {
                        filesDir.mkdirs()
                        try {
                            ArchiveManager.extract(
                                archivePath = archivePath,
                                destDir = filesDir.path,
                                password = passwordCopy(),
                                selection = ArchiveSelection(toExtract),
                            ).collect { }
                        } catch (e: WrongPasswordException) {
                            clearPassword()
                            throw e
                        }
                    }
                }
                for ((p, d) in registered) {
                    val f = File(filesDir, p)
                    if (f.isFile && f.length() > 0L) {
                        result[p] = f
                        d.complete(f)
                    } else {
                        d.completeExceptionally(IOException("Entry not extracted: $p"))
                    }
                }
            } catch (e: Throwable) {
                for ((_, d) in registered) d.completeExceptionally(e)
                throw e
            } finally {
                for ((p, d) in registered) inFlight.remove(p, d)
            }
        }

        return result
    }

    suspend fun getOrCreateThumbnail(entryPath: String, maxSizePx: Int = 256): File? {
        val clean = ArchiveTree.normalize(entryPath)
        cachedThumbnail(clean)?.let { return it }
        val source = cachedFile(clean) ?: return null
        return withContext(Dispatchers.IO) {
            generateLightweightThumbnail(source, clean, maxSizePx)
        }
    }

    fun generateLightweightThumbnail(source: File, entryPath: String, maxSizePx: Int = 256): File {
        val clean = ArchiveTree.normalize(entryPath)
        val target = File(thumbsDir, "${digest(clean)}.jpg")
        if (target.isFile && target.length() > 0L) return target

        return runCatching {
            thumbsDir.mkdirs()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.path, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return source

            var sample = 1
            while ((w / (sample * 2)) >= maxSizePx && (h / (sample * 2)) >= maxSizePx) {
                sample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = BitmapFactory.decodeFile(source.path, opts) ?: return source
            val tmp = File(thumbsDir, "${digest(clean)}.tmp")
            try {
                FileOutputStream(tmp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
                }
                if (tmp.renameTo(target)) target else source
            } finally {
                bitmap.recycle()
                if (tmp.exists()) tmp.delete()
            }
        }.getOrDefault(source)
    }

    fun invalidateCache() {
        runCatching { FsUtil.deleteRecursively(filesDir) }
        runCatching { FsUtil.deleteRecursively(thumbsDir) }
    }

    fun close() {
        clearPassword()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        runCatching { FsUtil.deleteRecursively(cacheRoot) }
    }

    companion object {
        fun digest(text: String): String =
            MessageDigest.getInstance("SHA-1")
                .digest(text.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(16)
    }
}
