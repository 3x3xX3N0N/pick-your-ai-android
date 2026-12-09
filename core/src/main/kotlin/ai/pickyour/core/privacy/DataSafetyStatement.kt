package ai.pickyour.core.privacy

/**
 * The Play Data safety answers an inventory implies. Derived, never typed by hand: a build
 * with any enabled automatic transmission cannot produce "no data collected".
 */
data class DataSafetyStatement(
    val collected: Set<DataCategory>,
    val shared: Set<DataCategory>,
    val optional: Set<DataCategory>,
    /** Null when nothing is collected, so the question does not apply. */
    val encryptedInTransit: Boolean?,
    /** Null when the app has no accounts, so the account-deletion question does not apply. */
    val accountDeletionRequired: Boolean?,
    val notCollected: List<DataFlow>,
) {
    val collectsOrSharesData: Boolean get() = collected.isNotEmpty() || shared.isNotEmpty()

    /** Plain text for the release review record and docs; stable line order. */
    fun render(): String = buildList {
        add("Collects or shares user data: ${yesNo(collectsOrSharesData)}")
        add("Collected categories: ${names(collected)}")
        add("Shared categories: ${names(shared)}")
        add("Optional categories (user choice): ${names(optional)}")
        add("Encrypted in transit: ${encryptedInTransit?.let(::yesNo) ?: "not applicable"}")
        add("Account deletion: ${accountDeletionRequired?.let { "required" } ?: "not applicable (no accounts)"}")
        add("Not declared as collection:")
        notCollected.forEach { add("- ${it.id}: ${describe(it.kind)}") }
    }.joinToString("\n")

    /** The subset a reviewer records as entered in Play Console, for [DisclosureReview]. */
    fun declaration(): DeclaredDataSafety = DeclaredDataSafety(collectsOrSharesData, collected, shared)

    companion object {
        fun from(inventory: DataInventory): DataSafetyStatement {
            val collection = inventory.flows.filter { it.isCollection }
            return DataSafetyStatement(
                collected = collection.flatMapTo(sortedSetOf()) { it.categories },
                shared = collection.filter { it.sharedWithThirdParty }.flatMapTo(sortedSetOf()) { it.categories },
                optional = collection.filter { it.optionalPurpose != null }.flatMapTo(sortedSetOf()) { it.categories },
                encryptedInTransit = if (collection.isEmpty()) null else collection.all { it.encryptedInTransit },
                accountDeletionRequired = if (inventory.hasAccounts) true else null,
                notCollected = inventory.enabledFlows.filterNot { it.isCollection },
            )
        }

        private fun yesNo(value: Boolean) = if (value) "yes" else "no"

        private fun names(categories: Set<DataCategory>) =
            if (categories.isEmpty()) "none" else categories.sorted().joinToString(", ") { it.label }

        private fun describe(kind: FlowKind) = when (kind) {
            FlowKind.ON_DEVICE -> "processed only on the device"
            FlowKind.USER_INITIATED_TRANSFER -> "user-initiated transfer to a destination the user picks"
            FlowKind.AUTOMATIC_TRANSMISSION -> "automatic transmission"
        }
    }
}

/** What was actually entered (or prepared) for the Play Data safety form. */
data class DeclaredDataSafety(
    val collectsOrSharesData: Boolean,
    val collected: Set<DataCategory>,
    val shared: Set<DataCategory>,
)
