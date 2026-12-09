package ai.pickyour.core.privacy

/**
 * Google Play Data safety data-type categories (Android #43). Only the category level is
 * modelled; the Play form's individual data types are chosen when a category applies.
 */
enum class DataCategory(val label: String) {
    LOCATION("Location"),
    PERSONAL_INFO("Personal info"),
    FINANCIAL_INFO("Financial info"),
    HEALTH_AND_FITNESS("Health and fitness"),
    MESSAGES("Messages"),
    PHOTOS_AND_VIDEOS("Photos and videos"),
    AUDIO_FILES("Audio files"),
    FILES_AND_DOCS("Files and docs"),
    CALENDAR("Calendar"),
    CONTACTS("Contacts"),
    APP_ACTIVITY("App activity"),
    WEB_BROWSING("Web browsing"),
    APP_INFO_AND_PERFORMANCE("App info and performance"),
    DEVICE_OR_OTHER_IDS("Device or other IDs"),
}

/** Where a flow's data goes. Only [AUTOMATIC_TRANSMISSION] is collection by the developer. */
enum class FlowKind {
    /** Processed and stored only on the device. */
    ON_DEVICE,

    /** The user deliberately sends a shown payload to a destination they pick, each time. */
    USER_INITIATED_TRANSFER,

    /** The app or an SDK sends data off the device without a per-send user action. */
    AUTOMATIC_TRANSMISSION,
}

/** Optional collection purposes that need the user's choice before anything is recorded. */
enum class CollectionPurpose(val key: String) {
    USAGE_ANALYTICS("usage_analytics"),
    CRASH_REPORTS("crash_reports");

    companion object {
        fun fromKey(key: String?): CollectionPurpose? = entries.firstOrNull { it.key == key }
    }
}

/**
 * One first-party or SDK data flow. [enabledInBuild] false records a flow the inventory knows
 * about but that the build does not contain (for example a deferred analytics SDK).
 */
data class DataFlow(
    val id: String,
    val source: String,
    val categories: Set<DataCategory>,
    val kind: FlowKind,
    val recipient: String,
    val purpose: String,
    val retention: String,
    val enabledInBuild: Boolean,
    val optionalPurpose: CollectionPurpose? = null,
    val sharedWithThirdParty: Boolean = false,
    val encryptedInTransit: Boolean = false,
) {
    init {
        require(id.isNotBlank() && source.isNotBlank()) { "A flow needs an id and a source" }
        require(kind != FlowKind.ON_DEVICE || !sharedWithThirdParty) { "On-device flow $id cannot be shared" }
    }

    /** Leaves the device without a per-send user action while enabled: Play "collection". */
    val isCollection: Boolean get() = enabledInBuild && kind == FlowKind.AUTOMATIC_TRANSMISSION
}

/** Network behavior of a runtime library as packaged and configured by the app. */
enum class NetworkUse { NONE, DISABLED_BY_CONFIGURATION, TRANSMITS }

/** One runtime artifact (`group:name`, no version) on the release runtime classpath. */
data class SdkEntry(
    val coordinate: String,
    val role: String,
    val network: NetworkUse,
    val note: String = "",
) {
    init { require(COORDINATE.matches(coordinate)) { "Expected group:name, got $coordinate" } }

    private companion object {
        val COORDINATE = Regex("[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+")
    }
}

/** Public web addresses a store listing needs. Null means not published; never guessed. */
data class DisclosureUrls(
    val privacyPolicy: String? = null,
    val support: String? = null,
    val accountDeletion: String? = null,
)

/** The complete first-party and SDK collection map for one app build. */
data class DataInventory(
    val flows: List<DataFlow>,
    val sdks: List<SdkEntry>,
    val hasAccounts: Boolean,
) {
    init {
        require(flows.map { it.id }.toSet().size == flows.size) { "Duplicate flow id" }
        require(sdks.map { it.coordinate }.toSet().size == sdks.size) { "Duplicate SDK entry" }
    }

    val enabledFlows: List<DataFlow> get() = flows.filter { it.enabledInBuild }

    /** Optional purposes this build actually contains a sink for. */
    val includedPurposes: Set<CollectionPurpose>
        get() = enabledFlows.mapNotNull { it.optionalPurpose }.toSet()

    fun flow(id: String): DataFlow? = flows.firstOrNull { it.id == id }
}
