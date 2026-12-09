package ai.pickyour.core.privacy

/** What a release review observed in the candidate build. */
data class BuildObservation(
    /** `group:name` of every runtime classpath artifact, versions stripped. */
    val runtimeArtifacts: Set<String>,
    /** Permissions in the merged manifest. */
    val requestedPermissions: Set<String>,
)

enum class FindingCode {
    UNDECLARED_SDK,
    STALE_SDK_ENTRY,
    SDK_TRANSMITS_WITHOUT_FLOW,
    FLOW_SOURCE_MISSING,
    DISABLED_FLOW_SOURCE_PACKAGED,
    NETWORK_PERMISSION_WITHOUT_FLOW,
    UNCONTROLLED_COLLECTION,
    DECLARATION_MISMATCH,
    URL_MISSING,
    URL_NOT_HTTPS,
}

data class ReviewFinding(val code: FindingCode, val subject: String)

/**
 * Release review (Android #43): reconciles the candidate's runtime SDKs and permissions with the
 * inventory, the declared Data safety answers with the derived ones, and checks the required
 * public addresses. Every finding blocks release; an empty result is the only pass.
 */
object DisclosureReview {
    const val FIRST_PARTY = "first-party"
    const val INTERNET = "android.permission.INTERNET"

    fun review(
        inventory: DataInventory,
        declared: DeclaredDataSafety,
        observed: BuildObservation,
        urls: DisclosureUrls,
    ): List<ReviewFinding> = buildList {
        val listed = inventory.sdks.associateBy { it.coordinate }
        observed.runtimeArtifacts.filterNot { it in listed }.sorted()
            .forEach { add(ReviewFinding(FindingCode.UNDECLARED_SDK, it)) }
        listed.keys.filterNot { it in observed.runtimeArtifacts }.sorted()
            .forEach { add(ReviewFinding(FindingCode.STALE_SDK_ENTRY, it)) }

        val collecting = inventory.flows.filter { it.isCollection }
        inventory.sdks.filter { it.network == NetworkUse.TRANSMITS }
            .filterNot { sdk -> collecting.any { it.source == sdk.coordinate } }
            .forEach { add(ReviewFinding(FindingCode.SDK_TRANSMITS_WITHOUT_FLOW, it.coordinate)) }
        inventory.flows.filter { it.source != FIRST_PARTY }.forEach { flow ->
            val packaged = flow.source in observed.runtimeArtifacts
            if (flow.enabledInBuild && !packaged) add(ReviewFinding(FindingCode.FLOW_SOURCE_MISSING, flow.id))
            if (!flow.enabledInBuild && packaged) add(ReviewFinding(FindingCode.DISABLED_FLOW_SOURCE_PACKAGED, flow.id))
        }
        if (INTERNET in observed.requestedPermissions && collecting.isEmpty()) {
            add(ReviewFinding(FindingCode.NETWORK_PERMISSION_WITHOUT_FLOW, INTERNET))
        }
        collecting.filter { it.optionalPurpose == null }
            .forEach { add(ReviewFinding(FindingCode.UNCONTROLLED_COLLECTION, it.id)) }

        val derived = DataSafetyStatement.from(inventory).declaration()
        if (derived.collectsOrSharesData != declared.collectsOrSharesData) {
            add(ReviewFinding(FindingCode.DECLARATION_MISMATCH, "collectsOrSharesData"))
        }
        if (derived.collected != declared.collected) add(ReviewFinding(FindingCode.DECLARATION_MISMATCH, "collected"))
        if (derived.shared != declared.shared) add(ReviewFinding(FindingCode.DECLARATION_MISMATCH, "shared"))

        checkUrl("privacyPolicy", urls.privacyPolicy)
        checkUrl("support", urls.support)
        if (inventory.hasAccounts) checkUrl("accountDeletion", urls.accountDeletion)
    }

    private fun MutableList<ReviewFinding>.checkUrl(name: String, value: String?) {
        when {
            value.isNullOrBlank() -> add(ReviewFinding(FindingCode.URL_MISSING, name))
            !value.startsWith("https://") || value.length <= "https://".length ->
                add(ReviewFinding(FindingCode.URL_NOT_HTTPS, name))
        }
    }
}
