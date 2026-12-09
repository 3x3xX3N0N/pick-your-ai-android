package ai.pickyour.core.contracts

import ai.pickyour.core.importing.JsonInputLimits
import ai.pickyour.core.importing.JsonRejection
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Outcome of reading a stored document; [Missing] is not a failure and never a default value. */
sealed interface ContractStoreRead<out T> {
    data object Missing : ContractStoreRead<Nothing>
    data class Read<T>(val admission: ContractAdmission<T>) : ContractStoreRead<T>
}

/**
 * Durable store for self-versioned frozen-v1 documents, keyed by document type and a local key.
 *
 * Storage boundary rules:
 * - A write admits the exact bytes first (recording the caller's origin) and persists those
 *   original bytes only when admitted; decimal strings, key order and spelling are unchanged.
 * - Every read re-admits the stored bytes with [ContractBoundarySource.STORAGE]. A tampered,
 *   truncated or other-version file is an explicit rejection, never a silent fallback or delete.
 * - Writes go to a temporary sibling and are moved into place, so an interrupted write leaves
 *   the previous document intact.
 *
 * Selection is excluded: it has no schema_version and is stored only inside its enclosing Build.
 * JVM filesystem adapter; Android supplies an app-private root. Call off the UI thread.
 */
class ContractDocumentStore(
    private val root: Path,
    private val boundary: ContractBoundary = ContractBoundary(),
    private val limits: JsonInputLimits = JsonInputLimits(),
) {
    fun <T> put(type: ContractDocumentType<T>, key: String, input: InputStream, origin: ContractBoundarySource):
        ContractAdmission<T> {
        val target = path(type, key)
        val bytes = readBounded(input) ?: return ContractAdmission.Rejected(
            type.document, origin, ContractBoundaryProblem.INVALID_INPUT, JsonRejection.LIMIT_EXCEEDED,
        )
        val admission = boundary.admit(type, bytes.inputStream(), origin)
        if (admission is ContractAdmission.Admitted) write(target, bytes)
        return admission
    }

    fun <T> get(type: ContractDocumentType<T>, key: String): ContractStoreRead<T> {
        val bytes = try {
            Files.newInputStream(path(type, key)).use { readBounded(it) }
        } catch (_: NoSuchFileException) {
            return ContractStoreRead.Missing
        } ?: return ContractStoreRead.Read(ContractAdmission.Rejected(
            type.document, ContractBoundarySource.STORAGE, ContractBoundaryProblem.INVALID_INPUT,
            JsonRejection.LIMIT_EXCEEDED,
        ))
        return ContractStoreRead.Read(boundary.admit(type, bytes.inputStream(), ContractBoundarySource.STORAGE))
    }

    /** Exact stored bytes, for export and integrity comparison. Does not admit them. */
    fun rawBytes(type: ContractDocumentType<*>, key: String): ByteArray? = try {
        Files.readAllBytes(path(type, key))
    } catch (_: NoSuchFileException) {
        null
    }

    fun keys(type: ContractDocumentType<*>): List<String> {
        val directory = root.resolve(type.document.schemaName)
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.list(directory).use { paths ->
            paths.map { it.fileName.toString() }.filter { it.endsWith(SUFFIX) }
                .map { it.removeSuffix(SUFFIX) }.filter(KEY::matches).sorted().toList()
        }
    }

    private fun path(type: ContractDocumentType<*>, key: String): Path {
        require(type.carriesVersion) { "Selection is stored only inside its enclosing Build" }
        require(KEY.matches(key)) { "Store keys are local identifiers: [A-Za-z0-9][A-Za-z0-9._-]{0,127}" }
        return root.resolve(type.document.schemaName).resolve(key + SUFFIX)
    }

    private fun readBounded(input: InputStream): ByteArray? {
        val bytes = input.readNBytes(limits.maxBytes + 1)
        return if (bytes.size > limits.maxBytes) null else bytes
    }

    private fun write(target: Path, bytes: ByteArray) {
        Files.createDirectories(target.parent)
        val temporary = Files.createTempFile(target.parent, ".pending-", ".tmp")
        try {
            Files.write(temporary, bytes)
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (failure: IOException) {
            Files.deleteIfExists(temporary)
            throw failure
        }
    }

    private companion object {
        const val SUFFIX = ".json"
        val KEY = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
    }
}
