# Contributing Guide

This repository houses specification templates and service design documents for the Ski Shop E‑Commerce Platform.
Changes MUST preserve governance priorities:

Security > Data Integrity > Availability > Performance > Feature Velocity.

---

## 1. Workflow Overview

1. Fork or create a feature branch (`docs/<topic>` or `spec/<service>-<change>`).
2. Make focused changes (one conceptual change per PR).
3. Run markdown lint locally before pushing.
4. Keep appendices DRY: edit shared fragments first.
5. Provide rationale in PR description (Why, What, Impact, Backward Compatibility).
6. Obtain at least one reviewer sign-off for governance or security impacting changes.

---

## 2. Directory Structure (Docs-Focused)

| Path | Purpose |
|------|---------|
| `design-docs/` | Concrete service specs (e.g., Authentication, User Management) |
| `template/` | Base templates + shared appendix fragments |
| `template/appendices-common.md` | Canonical detailed appendix guidance (A–H) |
| `template/appendix-author-checklist.md` | Completion checklist for authors |
| `CONTRIBUTING.md` | This contribution guide |

---

## 3. Appendix Editing Rules

| Rule | Description |
|------|-------------|
| Single Source | Edit `template/appendices-common.md` for substantive guidance changes. |
| Template References | Only brief notes live inside each template’s Appendix sections. |
| Checklist Sync | If guidance meaningfully changes, reflect acceptance criteria in `appendix-author-checklist.md`. |
| PR Rationale | Explain why a change is needed (bug, clarity, governance update, new policy). |
| No Drift | Avoid copying large blocks from common fragment into a service spec. |

---

## 4. Markdown Lint & Style

We enforce consistency via `markdownlint` (GitHub Action + local). Key rules:

- Line length soft limit: 140 (`MD013`).
- Headings increment by one level (`MD001`).
- No duplicate headings (`MD024` / `MD025`).
- Blank lines around headings & lists (`MD022`, `MD032`).
- HTML allowed where necessary (rule `MD033` disabled selectively for diagrams or comment placeholders).

### Local Lint Setup

```bash
# Install once (Node 18+ recommended)
npm install --save-dev markdownlint-cli

# Run lint
npx markdownlint '**/*.md'

# Run with config (auto-detected if file present)

```

### Auto-Fix (Safe Subset)

```bash
npx markdownlint '**/*.md' --fix
```

---

## 5. Making Changes to Service Specs

1. Confirm the section exists in the template; if not, propose adding it there first.
2. Update spec file under `design-docs/`.
3. If adding new cross-cutting rules → update `00-CONVENTIONS.md`.
4. If introducing a new decision with alternatives → add or update an ADR (`ADR-XXXX` + index).
5. Validate no broken heading hierarchy or duplication after edits.

---

## 6. ADR (Architecture Decision Record) Process

| Step | Action |
|------|--------|
| Draft | Create `ADR-<seq>-<kebab-title>.md` with Status = Proposed |
| Review | Solicit feedback (pros/cons / risks) |
| Accept | Change Status to Accepted; reference implementation tasks |
| Supersede | New ADR references old via “Supersedes” / old gets Status = Superseded |

---

## 7. Common PR Checklist

- [ ] Scope limited to one logical change
- [ ] Updated shared appendix (if applicable)
- [ ] Checklist aligned with guidance changes
- [ ] No duplicated guidance text in service spec
- [ ] Markdown lint passes locally
- [ ] ADR updated/added (if new design decision)
- [ ] Risk or governance implications documented

---

## 8. Backward Compatibility & Governance

When changing any contract examples, ensure semantics remain backward compatible (additive only). Breaking changes must:

- Justify impact & migration strategy
- Provide deprecation timeline
- Update templates and checklist

---

## 9. Security & Privacy Notes

- Never commit secrets or raw PII.
- Redaction / hashing rules must align with `00-CONVENTIONS.md`.
- If adding sensitive fields, update classification tables & threat matrix guidance.

---

## 10. Incident or Runbook Enhancements

If adding operational runbooks (e.g., DLQ triage):

- Use consistent headings (Purpose, Detection, Triage Steps, Decision Tree, Replay Procedure, Communication, Closure).
- Reference metrics & thresholds using naming conventions.

---

## 11. Versioning of Templates

- Avoid renaming core template file names without justification.
- Major structural shifts require an ADR.

---

## 12. Local Validation Script (Optional)

Add a shell alias or script:

```bash
#!/usr/bin/env bash
set -euo pipefail
npx markdownlint .
```

---

## 13. Questions / Proposals

Open a GitHub Issue labeled `proposal` or `governance` before large-scale restructuring.

---

Happy documenting! Keep things DRY, auditable, and operationally actionable.
