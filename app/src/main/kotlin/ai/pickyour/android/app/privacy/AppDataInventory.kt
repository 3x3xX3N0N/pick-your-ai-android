package ai.pickyour.android.app.privacy

import ai.pickyour.core.privacy.CollectionPurpose
import ai.pickyour.core.privacy.DataCategory
import ai.pickyour.core.privacy.DataFlow
import ai.pickyour.core.privacy.DataInventory
import ai.pickyour.core.privacy.DataSafetyStatement
import ai.pickyour.core.privacy.DeclaredDataSafety
import ai.pickyour.core.privacy.DisclosureReview.FIRST_PARTY
import ai.pickyour.core.privacy.DisclosureUrls
import ai.pickyour.core.privacy.FlowKind
import ai.pickyour.core.privacy.NetworkUse
import ai.pickyour.core.privacy.SdkEntry

/**
 * The collection map of this app build (Android #43), from source: what :app/:data store, and
 * every artifact on the runtime classpath. `PrivacyReleaseReviewTest` fails when the build's
 * locked runtime artifacts or merged-manifest permissions drift from this record, so change it
 * together with any dependency, permission, storage or network change.
 */
object AppDataInventory {
    private const val UNSELECTED = "unselected"

    val FLOWS = listOf(
        DataFlow("local-drafts", FIRST_PARTY, setOf(DataCategory.APP_ACTIVITY), FlowKind.ON_DEVICE,
            recipient = "This device: app-private no-backup storage (DataGraph.draftStore)",
            purpose = "Keep the user's build plans and their revisions",
            retention = "Until the plan is deleted or the app's storage is cleared",
            enabledInBuild = true),
        DataFlow("local-preferences", FIRST_PARTY, setOf(DataCategory.APP_ACTIVITY), FlowKind.ON_DEVICE,
            recipient = "This device: app-private SharedPreferences pya_settings and pya_privacy",
            purpose = "Remember the theme and optional-collection choices",
            retention = "Until changed or the app's storage is cleared",
            enabledInBuild = true),
        DataFlow("local-cache", FIRST_PARTY, setOf(DataCategory.APP_ACTIVITY), FlowKind.ON_DEVICE,
            recipient = "This device: app cache directory",
            purpose = "Temporary working files",
            retention = "Android may clear it at any time; removed when the app's storage is cleared",
            enabledInBuild = true),
        DataFlow("usage-analytics", UNSELECTED, setOf(DataCategory.APP_ACTIVITY), FlowKind.AUTOMATIC_TRANSMISSION,
            recipient = "None: no analytics service is selected (#25 defers it)",
            purpose = "Usage statistics", retention = "Not applicable while disabled",
            enabledInBuild = false, optionalPurpose = CollectionPurpose.USAGE_ANALYTICS),
        DataFlow("crash-reports", UNSELECTED, setOf(DataCategory.APP_INFO_AND_PERFORMANCE), FlowKind.AUTOMATIC_TRANSMISSION,
            recipient = "None: no crash-reporting service is selected (#25 defers it)",
            purpose = "Automatic crash reports", retention = "Not applicable while disabled",
            enabledInBuild = false, optionalPurpose = CollectionPurpose.CRASH_REPORTS),
    )

    private val JSON = "Reads bundled JSON contracts and fixtures"

    val SDKS = listOf(
        SdkEntry("com.ethlo.time:itu", "Date-time parsing for schema validation", NetworkUse.NONE),
        SdkEntry("com.fasterxml.jackson.core:jackson-annotations", JSON, NetworkUse.NONE),
        SdkEntry("com.fasterxml.jackson.core:jackson-core", JSON, NetworkUse.NONE),
        SdkEntry("com.fasterxml.jackson.core:jackson-databind", JSON, NetworkUse.NONE),
        SdkEntry("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml", "YAML support pulled in by the validator",
            NetworkUse.NONE),
        SdkEntry("com.fasterxml.jackson:jackson-bom", "Version alignment only; no code", NetworkUse.NONE),
        SdkEntry("com.networknt:json-schema-validator", "Validates contract JSON against bundled schemas",
            NetworkUse.DISABLED_BY_CONFIGURATION,
            "Can load remote \$ref schemas; KnownAnswerSchema clears its schema loaders and resolves only " +
                "bundled schemas, and the app requests no INTERNET permission"),
        SdkEntry("org.jetbrains.kotlin:kotlin-stdlib", "Kotlin runtime", NetworkUse.NONE),
        SdkEntry("org.jetbrains:annotations", "Compile-time annotations", NetworkUse.NONE),
        SdkEntry("org.slf4j:slf4j-api", "Logging facade used by the validator", NetworkUse.NONE,
            "No logging provider is packaged, so log calls are discarded"),
        SdkEntry("org.yaml:snakeyaml", "YAML parser pulled in by the validator", NetworkUse.NONE),
    )

    val INVENTORY = DataInventory(FLOWS, SDKS, hasAccounts = false)

    val STATEMENT: DataSafetyStatement get() = DataSafetyStatement.from(INVENTORY)

    /**
     * The prepared Play Data safety answers (not submitted: no Play Console access exists).
     * The release review compares them with [STATEMENT].
     */
    val PREPARED_DECLARATION = DeclaredDataSafety(collectsOrSharesData = false, collected = emptySet(),
        shared = emptySet())

    /** No privacy-policy, support or deletion address is published yet; never guessed. */
    val URLS = DisclosureUrls(privacyPolicy = null, support = null, accountDeletion = null)
}
