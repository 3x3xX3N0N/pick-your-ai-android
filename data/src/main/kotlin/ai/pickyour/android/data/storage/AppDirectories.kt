package ai.pickyour.android.data.storage

import android.content.Context
import java.nio.file.Path

/** App-private locations handed to the :core JVM filesystem adapters. */
interface AppDirectories {
    /** Root of the canonical draft/revision store. */
    val drafts: Path

    /** Disposable data the platform may clear. */
    val cache: Path

    /** Admitted frozen-contract documents (#21 storage boundary). Defaults beside [drafts]. */
    val contracts: Path get() = drafts.resolveSibling("contracts")
}

/**
 * Uses no-backup app storage: backup is disabled for the app and drafts must not be
 * restored onto another device without an accepted migration/sync decision.
 */
class AndroidAppDirectories(context: Context) : AppDirectories {
    override val drafts: Path = context.noBackupFilesDir.toPath().resolve("drafts")
    override val cache: Path = context.cacheDir.toPath().resolve("pya")
    override val contracts: Path = context.noBackupFilesDir.toPath().resolve("contracts")
}
