package ai.pickyour.android.data

import ai.pickyour.android.data.storage.AppDirectories
import ai.pickyour.core.contracts.ContractAdmission
import ai.pickyour.core.contracts.ContractBoundaryProblem
import ai.pickyour.core.contracts.ContractBoundarySource
import ai.pickyour.core.contracts.ContractDocumentType
import ai.pickyour.core.contracts.ContractStoreRead
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ContractStoreWiringTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** Synthetic frozen example, read from the frozen package without copying it. */
    private val pricebook: ByteArray
        get() = File(System.getProperty("user.dir"), "../contracts/v1/examples/pricebook.json").readBytes()

    @Test fun contractDocumentsLiveInNoBackupAppStorage() {
        val directories = AndroidDataGraph(context).directories
        assertTrue(directories.contracts.startsWith(context.noBackupFilesDir.toPath()))
    }

    @Test fun storeAdmitsWritesAndRevalidatesReadsAcrossGraphInstances() {
        val written = AndroidDataGraph(context).contractStore()
            .put(ContractDocumentType.PRICEBOOK, "synthetic-prices-1", pricebook.inputStream(), ContractBoundarySource.NETWORK)
        assertTrue(written is ContractAdmission.Admitted)
        val read = AndroidDataGraph(context).contractStore().get(ContractDocumentType.PRICEBOOK, "synthetic-prices-1")
        val admission = (read as ContractStoreRead.Read).admission as ContractAdmission.Admitted
        assertEquals(ContractBoundarySource.STORAGE, admission.source)
    }

    @Test fun otherVersionWritesAreRejectedAndNotStored() {
        val store = AndroidDataGraph(context).contractStore()
        val future = String(pricebook).replace("\"schema_version\": \"1.0.0\"", "\"schema_version\": \"2.0.0\"")
        val rejected = store.put(ContractDocumentType.PRICEBOOK, "future", future.byteInputStream(), ContractBoundarySource.IMPORT)
        assertEquals(ContractBoundaryProblem.UNSUPPORTED_VERSION, (rejected as ContractAdmission.Rejected).problem)
        assertEquals(ContractStoreRead.Missing, store.get(ContractDocumentType.PRICEBOOK, "future"))
    }

    @Test fun customDirectoriesDefaultTheContractRootBesideDrafts() {
        val root: Path = Files.createTempDirectory("pya-data-test")
        val directories = object : AppDirectories {
            override val drafts: Path = root.resolve("drafts")
            override val cache: Path = root.resolve("cache")
        }
        assertEquals(root.resolve("contracts"), directories.contracts)
    }
}
