package ai.pickyour.core.privacy

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class PrivacyInventoryTest {
    private val drafts = DataFlow("local-drafts", DisclosureReview.FIRST_PARTY, setOf(DataCategory.APP_ACTIVITY),
        FlowKind.ON_DEVICE, "this device", "Keep plans", "Until deleted", enabledInBuild = true)
    private val share = DataFlow("diagnostic-share", DisclosureReview.FIRST_PARTY,
        setOf(DataCategory.APP_INFO_AND_PERFORMANCE), FlowKind.USER_INITIATED_TRANSFER, "app the user picks",
        "Support", "Receiver's policy", enabledInBuild = true)
    private fun analytics(enabled: Boolean, optional: CollectionPurpose? = CollectionPurpose.USAGE_ANALYTICS,
                          encrypted: Boolean = true, shared: Boolean = false) =
        DataFlow("usage-analytics", "com.example.synthetic:analytics", setOf(DataCategory.APP_ACTIVITY,
            DataCategory.DEVICE_OR_OTHER_IDS), FlowKind.AUTOMATIC_TRANSMISSION, "synthetic processor",
            "Usage statistics", "90 days (synthetic)", enabledInBuild = enabled, optionalPurpose = optional,
            sharedWithThirdParty = shared, encryptedInTransit = encrypted)
    private val stdlib = SdkEntry("org.jetbrains.kotlin:kotlin-stdlib", "Kotlin runtime", NetworkUse.NONE)
    private val analyticsSdk = SdkEntry("com.example.synthetic:analytics", "Analytics", NetworkUse.TRANSMITS)

    private fun inventory(vararg flows: DataFlow, sdks: List<SdkEntry> = listOf(stdlib), accounts: Boolean = false) =
        DataInventory(flows.toList(), sdks, accounts)

    private val goodUrls = DisclosureUrls("https://example.invalid/privacy", "https://example.invalid/support")

    private fun review(inventory: DataInventory, declared: DeclaredDataSafety =
        DataSafetyStatement.from(inventory).declaration(), artifacts: Set<String> = inventory.sdks.map { it.coordinate }.toSet(),
                       permissions: Set<String> = emptySet(), urls: DisclosureUrls = goodUrls) =
        DisclosureReview.review(inventory, declared, BuildObservation(artifacts, permissions), urls)

    @Test fun `local-only inventory declares no collection and lists on-device and user-initiated flows separately`() {
        val statement = DataSafetyStatement.from(inventory(drafts, share, analytics(enabled = false)))
        assertFalse(statement.collectsOrSharesData)
        assertEquals(emptySet<DataCategory>(), statement.collected)
        assertNull(statement.encryptedInTransit)
        assertNull(statement.accountDeletionRequired)
        assertEquals(listOf("local-drafts", "diagnostic-share"), statement.notCollected.map { it.id })
        assertEquals("""
            Collects or shares user data: no
            Collected categories: none
            Shared categories: none
            Optional categories (user choice): none
            Encrypted in transit: not applicable
            Account deletion: not applicable (no accounts)
            Not declared as collection:
            - local-drafts: processed only on the device
            - diagnostic-share: user-initiated transfer to a destination the user picks
        """.trimIndent(), statement.render())
    }

    @Test fun `an enabled automatic transmission can never be declared as no collection`() {
        val statement = DataSafetyStatement.from(inventory(drafts, analytics(enabled = true, shared = true),
            sdks = listOf(stdlib, analyticsSdk), accounts = true))
        assertTrue(statement.collectsOrSharesData)
        assertEquals(setOf(DataCategory.APP_ACTIVITY, DataCategory.DEVICE_OR_OTHER_IDS), statement.collected)
        assertEquals(statement.collected, statement.shared)
        assertEquals(statement.collected, statement.optional)
        assertEquals(true, statement.encryptedInTransit)
        assertEquals(true, statement.accountDeletionRequired)
        assertTrue(statement.render().startsWith("Collects or shares user data: yes"))
    }

    @Test fun `review passes only a fully reconciled build`() {
        assertEquals(emptyList<ReviewFinding>(), review(inventory(drafts, share, analytics(enabled = false))))
    }

    @Test fun `review flags undeclared and stale SDKs`() {
        val findings = review(inventory(drafts), artifacts = setOf("com.example.synthetic:new-sdk"))
        assertEquals(listOf(ReviewFinding(FindingCode.UNDECLARED_SDK, "com.example.synthetic:new-sdk"),
            ReviewFinding(FindingCode.STALE_SDK_ENTRY, "org.jetbrains.kotlin:kotlin-stdlib")), findings)
    }

    @Test fun `review rejects a no-collection declaration while an SDK transmits`() {
        val inv = inventory(drafts, analytics(enabled = true), sdks = listOf(stdlib, analyticsSdk))
        val findings = review(inv, declared = DeclaredDataSafety(false, emptySet(), emptySet()),
            permissions = setOf(DisclosureReview.INTERNET))
        assertEquals(listOf(ReviewFinding(FindingCode.DECLARATION_MISMATCH, "collectsOrSharesData"),
            ReviewFinding(FindingCode.DECLARATION_MISMATCH, "collected")), findings)
    }

    @Test fun `review flags a transmitting SDK with no disclosed flow and a disabled flow whose SDK is packaged`() {
        val inv = inventory(drafts, analytics(enabled = false), sdks = listOf(stdlib, analyticsSdk))
        assertEquals(listOf(ReviewFinding(FindingCode.SDK_TRANSMITS_WITHOUT_FLOW, analyticsSdk.coordinate),
            ReviewFinding(FindingCode.DISABLED_FLOW_SOURCE_PACKAGED, "usage-analytics")), review(inv))
    }

    @Test fun `review flags an enabled flow whose SDK is not packaged and collection without a user control`() {
        val inv = inventory(analytics(enabled = true, optional = null))
        assertEquals(listOf(ReviewFinding(FindingCode.FLOW_SOURCE_MISSING, "usage-analytics"),
            ReviewFinding(FindingCode.UNCONTROLLED_COLLECTION, "usage-analytics")),
            review(inv, permissions = setOf(DisclosureReview.INTERNET)))
    }

    @Test fun `review flags a network permission no disclosed flow explains`() {
        assertEquals(listOf(ReviewFinding(FindingCode.NETWORK_PERMISSION_WITHOUT_FLOW, DisclosureReview.INTERNET)),
            review(inventory(drafts), permissions = setOf(DisclosureReview.INTERNET)))
    }

    @Test fun `review requires https privacy and support addresses and a deletion address only with accounts`() {
        assertEquals(listOf(ReviewFinding(FindingCode.URL_MISSING, "privacyPolicy"),
            ReviewFinding(FindingCode.URL_NOT_HTTPS, "support")),
            review(inventory(drafts), urls = DisclosureUrls(null, "http://example.invalid/support")))
        assertEquals(listOf(ReviewFinding(FindingCode.URL_MISSING, "accountDeletion")),
            review(inventory(drafts, accounts = true)))
        assertEquals(listOf(ReviewFinding(FindingCode.URL_NOT_HTTPS, "privacyPolicy")),
            review(inventory(drafts), urls = goodUrls.copy(privacyPolicy = "https://")))
    }

    @Test fun `inventory rejects duplicates, malformed coordinates and shared on-device flows`() {
        assertThrows<IllegalArgumentException> { inventory(drafts, drafts) }
        assertThrows<IllegalArgumentException> { inventory(drafts, sdks = listOf(stdlib, stdlib)) }
        assertThrows<IllegalArgumentException> { SdkEntry("kotlin-stdlib:2.1.20:jar", "x", NetworkUse.NONE) }
        assertThrows<IllegalArgumentException> { drafts.copy(sharedWithThirdParty = true) }
        assertEquals(setOf(CollectionPurpose.USAGE_ANALYTICS),
            inventory(analytics(enabled = true), analytics(false).copy(id = "off", optionalPurpose = CollectionPurpose.CRASH_REPORTS))
                .includedPurposes)
    }
}
