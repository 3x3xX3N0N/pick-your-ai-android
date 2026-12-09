# Deployment and monitoring plan summary and export

Mirror prototype for [Android #52](https://github.com/Pick-Your-AI/pick-your-ai-android/issues/52).
It extends the reference guides in [DEPLOYMENT_PLANNING_GUIDES.md](DEPLOYMENT_PLANNING_GUIDES.md)
with a build-specific planning summary and a redacted export. It is planning only: nothing is
provisioned, deployed or activated, and no credential is read.

## Where it lives

| Piece | Location |
| --- | --- |
| Per-mode reference text, edition and sources | `core/.../planning/DeploymentPlanGuidance.kt` |
| Plan input, plan and planner | `core/.../planning/DeploymentPlan.kt` |
| Redaction boundary and text/JSON export | `core/.../planning/DeploymentPlanExport.kt` |
| Native rendering and share hand-off | `app/.../summary/DeploymentPlanView.kt` |

`DeploymentPlanView` is not wired into `SummaryArea`; the build summary screen (Android #113)
embeds it and supplies the share action.

## Inputs

`DeploymentPlanInput` takes the draft content, the deployment mode (resolved by the caller from
the catalog `deployment_mode` spec; `null` means unknown), readiness findings
(`PlanFinding.of(DraftRuleFinding)`), the declared cost coverage and caller limitations. No mode is
inferred from provider names or partial drafts.

## What every plan contains

- Mode guidance: meaning, external prerequisites, monitoring to establish and monitoring
  limitations for API, managed, self-hosted and hybrid, plus a "not selected" plan.
- Build-specific prerequisites: shared data-handling and pre-traffic review, and each failed
  readiness rule.
- Unresolved operational decisions: missing mode, deployment target, environment, monitoring stack
  or cost policy; disabled planning selections; unresolved optional tiers; unknown rules; partial or
  unknown cost coverage.
- Credentials to obtain separately, per mode, plus recorded monitoring credential and approval
  references (named, never exported).
- Actions requiring later authorization (provision, deploy, traffic, monitoring activation, and
  where applicable reserve capacity, enforce a hard spend cap, approve). Each is a label with the
  status "Not performed by this app - requires separate authorization; no command is provided".
- Readiness findings verbatim, cost coverage (unknown shows "Unknown - not measured yet"), and
  limitations.
- Edition: Android planning guide 1, frozen configuration contract 1.0.0, and the exact research
  sources listed in DEPLOYMENT_PLANNING_GUIDES.md.

## Redaction boundary

Exports (`DeploymentPlanExport.text` and `.json`, format `pya.android.deployment-plan-export/1`)
reproduce the recorded planning selections (kind, catalog item and version, role, enabled) and only
these settings fields from frozen contract 1.0.0:

| Kind | Exported fields |
| --- | --- |
| deployment_target | environment, replicas_min, replicas_max, region |
| monitoring_stack | sample_rate, retention_days |
| cost_policy | monthly_budget_amount, per_request_budget_amount, enforce_hard_cap, notify_at_pct |
| guardrail | enforcement, failure_action |
| evaluation_suite | minimum_score, gate_required, dataset_size |

Withheld with a reason: `credential_ref`, `approval_ticket`, any other field, and any exported string
that looks like a credential. Never copied: draft objective, context and primary model, selection
notes and extensions. Credential-like spans in caller text (limitations, finding messages) become
`[withheld]`. The plan object itself never holds a withheld value.

## Evidence

Local JVM and Robolectric tests only: `DeploymentPlanTest` (`:core`) and `DeploymentPlanViewTest`
(`:app`). No emulator, device, or store evidence is claimed. The receiving record
`docs/delivery/android/work-packages/13.05.md` in Pick-Your-AI/pickyour.ai remains the intended
acceptance location.
