package ai.pickyour.android.app.privacy

import ai.pickyour.android.data.AndroidDataGraph
import ai.pickyour.android.data.privacy.CollectionControls
import ai.pickyour.core.privacy.BuildObservation
import ai.pickyour.core.privacy.DisclosureReview
import ai.pickyour.core.privacy.FindingCode
import ai.pickyour.core.privacy.FlowKind
import ai.pickyour.core.privacy.ReviewFinding
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The #43 release review, run against this build: the locked runtime classpath and the merged
 * manifest must match [AppDataInventory], and the prepared Data safety answers must equal the
 * derived ones. Release variants are disabled, so the debug runtime classpath stands in until a
 * release classpath exists; then the review switches to it automatically.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PrivacyReleaseReviewTest {
    private fun moduleFile(name: String): File =
        listOf(File(name), File("app", name)).first { it.isFile }

    private fun runtimeArtifacts(): Set<String> {
        val entries = moduleFile("gradle.lockfile").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") && "=" in it }
            .map { line -> line.substringBefore('=') to line.substringAfter('=').split(',').toSet() }
        val configuration = if (entries.any { "releaseRuntimeClasspath" in it.second }) "releaseRuntimeClasspath"
            else "debugRuntimeClasspath"
        return entries.filter { configuration in it.second }
            .map { it.first.split(':').take(2).joinToString(":") }.toSet()
    }

    private fun requestedPermissions(): Set<String> {
        val context = RuntimeEnvironment.getApplication()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        return info.requestedPermissions?.toSet() ?: emptySet()
    }

    private fun observation() = BuildObservation(runtimeArtifacts(), requestedPermissions())

    @Test fun everyRuntimeLibraryIsInventoriedAndNoneIsStale() {
        val observed = runtimeArtifacts()
        assertTrue("lockfile has runtime artifacts", observed.isNotEmpty())
        assertEquals(observed, AppDataInventory.SDKS.map { it.coordinate }.toSet())
    }

    @Test fun mergedManifestRequestsNoNetworkPermission() {
        assertFalse(DisclosureReview.INTERNET in requestedPermissions())
    }

    @Test fun preparedDataSafetyAnswersEqualTheDerivedOnes() {
        assertEquals(AppDataInventory.STATEMENT.declaration(), AppDataInventory.PREPARED_DECLARATION)
        assertFalse(AppDataInventory.STATEMENT.collectsOrSharesData)
    }

    @Test fun releaseReviewIsBlockedOnlyByTheUnpublishedPrivacyAndSupportAddresses() {
        val findings = DisclosureReview.review(AppDataInventory.INVENTORY, AppDataInventory.PREPARED_DECLARATION,
            observation(), AppDataInventory.URLS)
        assertEquals(listOf(ReviewFinding(FindingCode.URL_MISSING, "privacyPolicy"),
            ReviewFinding(FindingCode.URL_MISSING, "support")), findings)
    }

    @Test fun optionalPurposesWiredInDataMatchTheInventory() {
        assertEquals(AppDataInventory.INVENTORY.includedPurposes, CollectionControls.INCLUDED_IN_BUILD)
        assertEquals(CollectionControls.INCLUDED_IN_BUILD,
            AndroidDataGraph(RuntimeEnvironment.getApplication()).collection.gate.included)
    }

    @Test fun everyEnabledFlowIsShownOnTheScreen() {
        val enabled = AppDataInventory.INVENTORY.enabledFlows.filterNot { it.isCollection }
        // The screen has a section for on-device flows only; a transfer flow needs a new section first.
        assertTrue(enabled.all { it.kind == FlowKind.ON_DEVICE })
        assertEquals(enabled.map { it.id }.toSet(), PrivacyArea.FLOW_TEXT.keys)
        assertTrue(AppDataInventory.INVENTORY.includedPurposes.all { it in PrivacyArea.PURPOSE_TEXT })
    }

    @Test fun disclosureDocumentCarriesTheCurrentDerivedStatement() {
        val doc = listOf(File("../docs/PRIVACY_DISCLOSURES.md"), File("docs/PRIVACY_DISCLOSURES.md"))
            .first { it.isFile }.readText()
        assertTrue("docs/PRIVACY_DISCLOSURES.md must contain the rendered statement verbatim",
            doc.contains("```text\n" + AppDataInventory.STATEMENT.render() + "\n```"))
        AppDataInventory.SDKS.forEach { assertTrue(it.coordinate, doc.contains("`${it.coordinate}`")) }
        AppDataInventory.FLOWS.forEach { assertTrue(it.id, doc.contains("`${it.id}`")) }
    }
}
