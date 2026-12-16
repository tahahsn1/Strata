package dev.cluvex.strata.core.archive

import dev.cluvex.strata.R
import dev.cluvex.strata.core.i18n.tr
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File
import java.io.IOException

object ZipEditor {

    fun isEncrypted(zip: File): Boolean = runCatching {
        ZipFile(zip).use { it.isEncrypted }
    }.getOrDefault(false)

    fun putAll(
        zip: File,
        contents: Map<String, File>,
        password: CharArray? = null,
        encryptNewFiles: Boolean = password != null && password.isNotEmpty(),
    ) {
        if (contents.isEmpty()) return
        val normalizedContents = LinkedHashMap<String, File>(contents.size)
        for ((entry, file) in contents) {
            val clean = safeNormalize(entry)
            require(clean.isNotEmpty()) { "Empty archive entry name" }
            normalizedContents[clean] = file
        }

        if (encryptNewFiles && (password == null || password.isEmpty())) {
            throw PasswordRequiredException(zip.name)
        }

        withZip(zip, password) { z ->
            val methods = normalizedContents.keys.associateWith { entry ->
                val existing = z.getFileHeader(entry)
                existing?.compressionMethod?.takeIf { it != CompressionMethod.AES_INTERNAL_ONLY }
                    ?: defaultMethod(entry)
            }
            val replaced = normalizedContents.keys.filter { z.getFileHeader(it) != null }
            if (replaced.isNotEmpty()) {
                z.removeFiles(replaced)
            }
            for ((entry, file) in normalizedContents) {
                z.addFile(
                    file,
                    params(
                        entry = entry,
                        method = methods.getValue(entry),
                        encrypt = encryptNewFiles,
                        lastModified = file.lastModified(),
                    ),
                )
            }
        }
    }

    fun put(
        zip: File,
        entry: String,
        content: File,
        password: CharArray? = null,
        encryptNewFiles: Boolean = password != null && password.isNotEmpty(),
    ) = putAll(
        zip = zip,
        contents = mapOf(safeNormalize(entry) to content),
        password = password,
        encryptNewFiles = encryptNewFiles,
    )

    fun delete(
        zip: File,
        paths: Collection<String>,
        password: CharArray? = null,
    ): Int = withZip(zip, password) { z ->
        val names = matching(z, paths)
        if (names.isNotEmpty()) z.removeFiles(names)
        names.size
    }

    fun rename(
        zip: File,
        path: String,
        newPath: String,
        password: CharArray? = null,
    ) {
        val from = safeNormalize(path)
        val to = safeNormalize(newPath)
        require(from.isNotEmpty() && to.isNotEmpty()) { "Empty name" }
        if (from == to) return

        withZip(zip, password) { z ->
            val names = z.fileHeaders.map { it.fileName }
            if (names.any { ArchiveTree.normalize(it) == to || ArchiveTree.normalize(it).startsWith("$to/") }) {
                throw IOException(tr(R.string.common_already_exists, to.substringAfterLast('/')))
            }
            val map = LinkedHashMap<String, String>()
            for (name in names) {
                val clean = ArchiveTree.normalize(name)
                when {
                    clean == from -> map[name] = if (name.endsWith("/")) "$to/" else to
                    clean.startsWith("$from/") -> map[name] = to + clean.removePrefix(from) + if (name.endsWith("/")) "/" else ""
                }
            }
            if (map.isEmpty()) throw IOException(tr(R.string.archive_not_in_archive, from))
            z.renameFiles(map)
        }
    }

    fun add(
        zip: File,
        sources: List<File>,
        intoDir: String,
        password: CharArray? = null,
        encryptNewFiles: Boolean = password != null && password.isNotEmpty(),
    ) {
        val dir = safeNormalize(intoDir)
        val contents = LinkedHashMap<String, File>()
        for (src in sources) {
            val root = src.parentFile ?: continue
            src.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = safeNormalize(f.relativeTo(root).invariantSeparatorsPath)
                if (rel.isNotEmpty()) {
                    contents[if (dir.isEmpty()) rel else "$dir/$rel"] = f
                }
            }
        }
        putAll(
            zip = zip,
            contents = contents,
            password = password,
            encryptNewFiles = encryptNewFiles,
        )
    }

    fun defaultMethod(entry: String): CompressionMethod {
        val name = ArchiveTree.normalize(entry)
        return if (name == "resources.arsc" || name.endsWith(".so")) CompressionMethod.STORE else CompressionMethod.DEFLATE
    }

    private fun params(
        entry: String,
        method: CompressionMethod,
        encrypt: Boolean,
        lastModified: Long,
    ) = ZipParameters().apply {
        fileNameInZip = entry
        compressionMethod = method
        isOverrideExistingFilesInZip = true
        if (lastModified > 0L) {
            lastModifiedFileTime = lastModified
        }
        if (encrypt) {
            isEncryptFiles = true
            encryptionMethod = EncryptionMethod.AES
            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
        }
    }

    private fun matching(z: ZipFile, paths: Collection<String>): List<String> {
        val wanted = paths.map(ArchiveTree::normalize).filter { it.isNotEmpty() }
        return z.fileHeaders.map { it.fileName }.filter { name ->
            val clean = ArchiveTree.normalize(name)
            wanted.any { clean == it || clean.startsWith("$it/") }
        }
    }

    private fun safeNormalize(path: String): String {
        val normalized = ArchiveTree.normalize(path)
        if (normalized.isEmpty()) return ""
        require(normalized.split('/').none { it == ".." }) { "Invalid archive path: $path" }
        return normalized
    }

    private fun openZip(zip: File, password: CharArray?): ZipFile =
        if (password != null && password.isNotEmpty()) ZipFile(zip, password) else ZipFile(zip)

    private inline fun <T> withZip(zip: File, password: CharArray?, block: (ZipFile) -> T): T =
        try {
            openZip(zip, password).use { z ->
                checkEditable(z)
                block(z)
            }
        } catch (e: ZipException) {
            when (e.type) {
                ZipException.Type.WRONG_PASSWORD -> throw WrongPasswordException(zip.name)
                else -> throw IOException(e.message ?: "ZIP edit failed", e)
            }
        }

    private fun checkEditable(z: ZipFile) {
        if (z.isSplitArchive) throw IOException(tr(R.string.archive_split_not_editable))
    }
}
