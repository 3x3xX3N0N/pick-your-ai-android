package ai.pickyour.core.planning

import ai.pickyour.core.invalidation.DeploymentMode
import java.util.Collections

/** One exact accepted source file consumed by the reference guidance. */
data class PlanSource(val name: String, val commit: String, val blob: String)

/**
 * Reference edition used by every plan. It interprets frozen configuration contract 1.0.0 and does
 * not describe a successor contract, telemetry schema or readiness verdict.
 */
object PlanEdition {
    const val GUIDE = "Android planning guide 1"
    const val CONTRACT = "1.0.0"
    const val EXPORT_FORMAT = "pya.android.deployment-plan-export"
    const val EXPORT_VERSION = 1
    private const val COMMIT = "17924a4143ac6ca7db0725a04f5f41c4ce1f35ac"
    val sources: List<PlanSource> = Collections.unmodifiableList(listOf(
        PlanSource("research/T6-deployment-operations/deployment.md", COMMIT, "08c3dacf4ce574071a4ce88a13509be42ace5f38"),
        PlanSource("research/T6-deployment-operations/monitoring.md", COMMIT, "c56f0ca430629a01620d3988933e4b1c5891e910"),
    ))
}

/** Source-bound reference text for one mode. Nothing here is computed applicability or an executed step. */
class ModeGuidance internal constructor(
    val meaning: String,
    prerequisites: List<String>,
    monitoring: List<String>,
    limitations: List<String>,
    credentials: List<String>,
) {
    val prerequisites: List<String> = Collections.unmodifiableList(prerequisites.toList())
    val monitoring: List<String> = Collections.unmodifiableList(monitoring.toList())
    val limitations: List<String> = Collections.unmodifiableList(limitations.toList())
    val credentials: List<String> = Collections.unmodifiableList(credentials.toList())
}

object DeploymentPlanGuidance {
    /** Applies to every mode, and to a plan whose mode is not selected yet. */
    val shared: List<String> = Collections.unmodifiableList(listOf(
        "Before protected data is uploaded, stored or sent, review applicable terms and data handling, " +
            "including effective retention, content capture and sink region.",
        "Before traffic, review measured quality, complete cost coverage, alert ownership and recovery.",
    ))

    /** Decodes the frozen catalog deployment_mode spec value; anything else stays unknown (null). */
    fun mode(encoded: String?): DeploymentMode? = when (encoded) {
        "api" -> DeploymentMode.API
        "managed" -> DeploymentMode.MANAGED
        "self_hosted" -> DeploymentMode.SELF_HOSTED
        "hybrid" -> DeploymentMode.HYBRID
        else -> null
    }

    fun label(mode: DeploymentMode?): String = when (mode) {
        DeploymentMode.API -> "API"
        DeploymentMode.MANAGED -> "managed"
        DeploymentMode.SELF_HOSTED -> "self-hosted"
        DeploymentMode.HYBRID -> "hybrid"
        null -> "not selected"
    }

    fun forMode(mode: DeploymentMode?): ModeGuidance = when (mode) {
        DeploymentMode.API -> ModeGuidance(
            "Provider-operated shared serving",
            listOf(
                "Confirm the exact offering, model version, region, access and retention controls.",
                "Prepare a least-privilege runtime identity outside this app.",
                "Shared serving can still require account or model-access setup and a deployment object.",
                "Record the served identity, source dates and supported rollback path; check quotas and required features before traffic.",
            ),
            listOf(
                "Measure client latency, errors, rate limits and usage.",
                "Bind eligible provider signals to the actual API, account and configuration.",
                "Verify alert delivery and telemetry-pipeline failure behavior.",
                "Reconcile request-level cost observations with later billing.",
            ),
            listOf(
                "Provider-internal memory, queues and capacity can be unavailable.",
                "A telemetry convention alone does not prove instrumentation.",
                "Billing can arrive late; a recorded budget preference does not install or enforce a spend stop.",
            ),
            listOf("Provider account and a least-privilege runtime credential for the exact offering."),
        )
        DeploymentMode.MANAGED -> ModeGuidance(
            "Provider-operated dedicated or reserved serving",
            listOf(
                "Confirm the actual offering, account, model and deployment version, region, capacity, quotas and access controls.",
                "Prepare runtime identity and required approvals separately.",
                "Qualify endpoint readiness, traffic changes and recovery for that platform.",
                "Reserved-capacity steps require an actual reservation, with its own conditions and cost coverage.",
            ),
            listOf(
                "Combine client latency, errors and usage with the endpoint, health and capacity signals the platform actually exposes.",
                "Retain each signal definition, scope and version; validate the collector and alert route.",
                "Confirm effective logging, retention and content-capture settings.",
            ),
            listOf(
                "A provider name or deployment label supplies no internal hardware, queue or usable-capacity evidence.",
                "Unavailable signals remain unknown.",
                "Rollback capacity and charges depend on the actual offering; a managed label alone establishes neither.",
            ),
            listOf("Platform account, endpoint runtime identity and any approval the platform requires."),
        )
        DeploymentMode.SELF_HOSTED -> ModeGuidance(
            "User-operated serving",
            listOf(
                "Record the actual CPU or device, host-memory and storage arrangement.",
                "Pin the image digest, weights revision, runtime arguments and dependencies.",
                "Check access boundaries, runtime support, startup and health on that target.",
                "Measure the intended workload before cutover and retain the previous artifacts with a rehearsed recovery path.",
            ),
            listOf(
                "Establish client, engine and host observations, using only signals supported by the exact runtime.",
                "Check metric names, units, versions and collector health.",
                "Measure readiness, latency, errors and applicable queue or memory behavior; test the alert route and telemetry failures.",
            ),
            listOf(
                "The Android device is not assumed to be the serving target.",
                "Catalog hardware facts alone do not establish calibrated capacity or throughput.",
                "An exporter or endpoint can exist without qualified measurements.",
                "Single-host and clustered recovery need their own supported mechanics and evidence.",
            ),
            listOf("Host access, image registry access and model-weights download access."),
        )
        DeploymentMode.HYBRID -> ModeGuidance(
            "Compose the actual serving-component plans",
            listOf(
                "Classify each serving component by its operator and capacity, then retain its applicable API, managed or self-hosted steps.",
                "Review the real connections, exact versions, identity boundaries, data movement, region, routing and recovery.",
                "Multiple API providers alone do not make a build hybrid.",
            ),
            listOf(
                "Preserve observations for each component and the connections between them.",
                "Bind client traces, latency, errors, usage and cost coverage to their actual sources and scopes.",
                "Qualify content capture and telemetry failure handling across every boundary; missing signals remain visible.",
            ),
            listOf(
                "One component cannot clear another component of its requirements.",
                "A whole-build label cannot suppress an applicable local check or invent access to provider internals.",
                "Actual applicability and readiness require separate reviewed evidence.",
            ),
            listOf("Each component's credentials under its own mode, plus credentials for the connections between components."),
        )
        null -> ModeGuidance(
            "Deployment mode not selected",
            listOf("Select a deployment mode. No mode is inferred from provider names, sample selections or a partial draft."),
            listOf("Monitoring signals depend on the deployment mode and cannot be planned until one is selected."),
            listOf("Without a deployment mode, signal availability and coverage are Unknown - not measured yet."),
            listOf("Determined once a deployment mode is selected."),
        )
    }
}
