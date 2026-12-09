package ai.pickyour.android.app.privacy

import ai.pickyour.android.app.R
import ai.pickyour.android.app.navigation.Destination
import ai.pickyour.android.app.navigation.Screen
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.android.app.navigation.ScreenAreaProvider
import ai.pickyour.android.app.navigation.ScreenHost
import ai.pickyour.android.app.ui.addTextRow
import ai.pickyour.core.privacy.CollectionConsent
import ai.pickyour.core.privacy.CollectionPurpose
import ai.pickyour.core.privacy.DataInventory
import ai.pickyour.core.privacy.DataSafetyStatement
import ai.pickyour.core.privacy.DisclosureUrls
import ai.pickyour.core.privacy.FlowKind
import ai.pickyour.core.privacy.NetworkUse
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.util.Linkify
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Seam for the PRIVACY area (Android #43): disclosures, optional-collection choices, libraries, addresses. */
object PrivacyArea : ScreenAreaProvider {
    override val area = ScreenArea.PRIVACY
    override val titleRes = R.string.area_privacy

    fun destination(): Destination = Destination(area)

    override fun create(host: ScreenHost, destination: Destination): Screen =
        PrivacyScreen(host, AppDataInventory.INVENTORY, AppDataInventory.URLS)

    /** On-screen text per first-party flow id. A test requires an entry for every enabled flow. */
    val FLOW_TEXT: Map<String, Pair<Int, Int>> = mapOf(
        "local-drafts" to (R.string.privacy_flow_local_drafts_title to R.string.privacy_flow_local_drafts_body),
        "local-preferences" to (R.string.privacy_flow_local_preferences_title to R.string.privacy_flow_local_preferences_body),
        "local-cache" to (R.string.privacy_flow_local_cache_title to R.string.privacy_flow_local_cache_body),
    )

    val PURPOSE_TEXT: Map<CollectionPurpose, Pair<Int, Int>> = mapOf(
        CollectionPurpose.USAGE_ANALYTICS to
            (R.string.privacy_purpose_usage_analytics to R.string.privacy_purpose_usage_analytics_body),
        CollectionPurpose.CRASH_REPORTS to
            (R.string.privacy_purpose_crash_reports to R.string.privacy_purpose_crash_reports_body),
    )
}

/**
 * Renders [inventory] as written; holds no state of its own beyond the status line. Choices go
 * through `host.data.collection`, so a change is stored and applied before it is acknowledged.
 */
internal class PrivacyScreen(
    private val host: ScreenHost,
    private val inventory: DataInventory,
    private val urls: DisclosureUrls,
) : Screen {
    private var status: TextView? = null

    override fun createView(parent: ViewGroup, savedState: Bundle?): View {
        val context = parent.context
        val view = LayoutInflater.from(context).inflate(R.layout.screen_privacy, parent, false)
        status = view.findViewById<TextView>(R.id.privacy_status).apply {
            // Takes no space until there is something to say (it is a polite live region).
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE }
            })
            text = savedState?.getCharSequence(KEY_STATUS)
        }

        val statement = DataSafetyStatement.from(inventory)
        view.findViewById<TextView>(R.id.privacy_summary).setText(
            if (statement.collectsOrSharesData) R.string.privacy_summary_transmits else R.string.privacy_summary_local_only)

        val onDevice = view.findViewById<LinearLayout>(R.id.privacy_on_device)
        inventory.enabledFlows.filter { it.kind == FlowKind.ON_DEVICE }.forEach { flow ->
            val (title, body) = PrivacyArea.FLOW_TEXT.getValue(flow.id)
            onDevice.addTextRow(context.getString(title), R.style.TextAppearance_PickYourAI_ItemTitle, topMargin = R.dimen.pya_space_m)
            onDevice.addTextRow(context.getString(body), R.style.TextAppearance_PickYourAI_Body)
        }

        val optional = view.findViewById<LinearLayout>(R.id.privacy_optional)
        CollectionPurpose.entries.forEach { purpose -> optional.addPurpose(purpose) }

        val libraries = view.findViewById<LinearLayout>(R.id.privacy_libraries)
        inventory.sdks.forEach { sdk ->
            val network = context.getString(when (sdk.network) {
                NetworkUse.NONE -> R.string.privacy_network_none
                NetworkUse.DISABLED_BY_CONFIGURATION -> R.string.privacy_network_disabled
                NetworkUse.TRANSMITS -> R.string.privacy_network_transmits
            })
            libraries.addTextRow(context.getString(R.string.privacy_sdk_row, sdk.coordinate, network),
                R.style.TextAppearance_PickYourAI_Mono)
        }

        val addresses = view.findViewById<LinearLayout>(R.id.privacy_addresses)
        buildList {
            add(R.string.privacy_address_privacy_policy to urls.privacyPolicy)
            add(R.string.privacy_address_support to urls.support)
            if (inventory.hasAccounts) add(R.string.privacy_address_account_deletion to urls.accountDeletion)
        }.forEach { (label, url) ->
            val value = url ?: context.getString(R.string.privacy_address_not_published)
            addresses.addTextRow(context.getString(R.string.privacy_address_row, context.getString(label), value),
                R.style.TextAppearance_PickYourAI_Body).also { if (url != null) Linkify.addLinks(it, Linkify.WEB_URLS) }
        }

        // Accounts are deferred by Android #25; account removal copy is a reviewed #42 change
        // (scripts/check_android_account_surface.py). Fail closed rather than misstate removal.
        check(!inventory.hasAccounts) { "Account inventory needs reviewed #42 removal copy" }
        view.findViewById<TextView>(R.id.privacy_removal).setText(R.string.privacy_removal_no_accounts)
        return view
    }

    override fun saveState(out: Bundle) {
        status?.text?.takeIf { it.isNotEmpty() }?.let { out.putCharSequence(KEY_STATUS, it) }
    }

    override fun destroy() {
        status = null
    }

    private fun LinearLayout.addPurpose(purpose: CollectionPurpose) {
        val (label, body) = PrivacyArea.PURPOSE_TEXT.getValue(purpose)
        val controls = host.data.collection
        if (controls.gate.isIncluded(purpose)) {
            val switch = Switch(context).apply {
                id = switchId(purpose)
                setText(label)
                setTextAppearance(R.style.TextAppearance_PickYourAI_BodyLarge)
                minHeight = resources.getDimensionPixelSize(R.dimen.pya_touch_min)
                isChecked = controls.preferences.consent(purpose) == CollectionConsent.ALLOWED
            }
            lateinit var listener: CompoundButton.OnCheckedChangeListener
            listener = CompoundButton.OnCheckedChangeListener { button, checked ->
                val consent = if (checked) CollectionConsent.ALLOWED else CollectionConsent.DECLINED
                if (controls.setConsent(purpose, consent)) {
                    val message = if (checked) R.string.privacy_purpose_allowed else R.string.privacy_purpose_declined
                    status?.text = context.getString(message, context.getString(label))
                } else {
                    // Only acknowledged choices are shown: put the switch back without re-entering.
                    status?.setText(R.string.privacy_purpose_not_saved)
                    button.setOnCheckedChangeListener(null)
                    button.isChecked = !checked
                    button.setOnCheckedChangeListener(listener)
                }
            }
            switch.setOnCheckedChangeListener(listener)
            addView(switch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = resources.getDimensionPixelSize(R.dimen.pya_space_s) })
        } else {
            addTextRow(context.getString(label), R.style.TextAppearance_PickYourAI_ItemTitle, topMargin = R.dimen.pya_space_m)
        }
        addTextRow(context.getString(body), R.style.TextAppearance_PickYourAI_Muted)
        if (!controls.gate.isIncluded(purpose)) {
            addTextRow(context.getString(R.string.privacy_purpose_not_included), R.style.TextAppearance_PickYourAI_Body)
                .id = notIncludedId(purpose)
        }
    }

    companion object {
        private const val KEY_STATUS = "privacy.status"

        /** Stable view ids so tests and accessibility services can find each control. */
        fun switchId(purpose: CollectionPurpose): Int = when (purpose) {
            CollectionPurpose.USAGE_ANALYTICS -> R.id.privacy_switch_usage_analytics
            CollectionPurpose.CRASH_REPORTS -> R.id.privacy_switch_crash_reports
        }

        fun notIncludedId(purpose: CollectionPurpose): Int = when (purpose) {
            CollectionPurpose.USAGE_ANALYTICS -> R.id.privacy_not_included_usage_analytics
            CollectionPurpose.CRASH_REPORTS -> R.id.privacy_not_included_crash_reports
        }
    }
}
