---
name: minicbs-verify
description: Add MiniCBS-specific implementation and evidence checks when verifying an OpenSpec change; use alongside OpenSpec's built-in verify workflow.
---

# MiniCBS verification supplement

Use this skill with `$openspec-verify-change` when verifying a MiniCBS feature. It supplements OpenSpec's change selection, artifact status, generic completeness/correctness/coherence review, and verification report; it does not replace or repeat that workflow. Do not archive the change as part of this skill.

## Review the active change

Read the active change's proposal, specification deltas, design, and tasks. Use the selected change and artifact paths established by the OpenSpec verify workflow rather than guessing paths. If an artifact is missing, unreadable, or has no usable requirements, record that limitation and do not infer that its requirements passed.

For every applicable requirement, map:

- The requirement and relevant scenario.
- The implementation evidence, with file and symbol or line references.
- The verification evidence, including test name or command and its actual result.
- A status: **Passed**, **Failed**, **Partially verified**, or **Unverified**.

Keep these statuses distinct. A code path that appears to implement a requirement is not test evidence. Do not mark a requirement passed unless the relevant behavior has actually been exercised or otherwise has direct verification evidence.

## Run relevant tests

Inspect the Maven configuration and existing test layout, then run the relevant unit and integration tests for the changed behavior. Use the project Maven wrapper and its platform-appropriate command. Start or configure PostgreSQL only when the selected integration tests require it, following the repository's local setup and keeping credentials out of command output and reports.

Report the exact test command, scope, and observed result. If a test cannot run, fails, or covers only part of a requirement, mark the affected requirement accordingly and explain why. Never describe a test as passed unless it was executed and passed.

## Conditional MiniCBS checks

Apply these checks only when the change touches the corresponding area.

- **Database changes:** inspect Liquibase changesets and entity mappings; check constraints and schema expectations against PostgreSQL; run relevant migration and persistence verification against PostgreSQL where available. Report any migration path or schema state that was not exercised. Do not run a migration against a shared or valuable database as an unapproved verification shortcut.
- **REST APIs:** exercise applicable success, validation failure, not-found/conflict, and boundary inputs. Check HTTP status, response body, and error shape against the approved contract. Include security behavior when it is part of the requirement.
- **Financial transaction behavior:** where deposits, withdrawals, transfers, ledger entries, reversals, or related reliability controls are in scope, check atomic rollback after failure, concurrent updates, duplicate/idempotent requests, debit-credit ledger balance and integrity, and relevant audit/status outcomes. State which scenarios were executed and which remain unverified. Do not require these checks for unrelated features.

## Regression and change review

Inspect the actual Git state and diff, including staged and unstaged changes. Review new untracked files directly because ordinary `git diff` does not show them. Check that the changes stay within the approved scope and look for regressions in affected behavior and existing tests. Do not treat generated files or test output as proof of correctness.

Verification is review-only. Do not edit implementation code, tests, or approved OpenSpec artifacts merely to make a check pass or improve the report. If you find a defect or a test/requirement mismatch, explain the evidence and proposed correction first; wait for authorization or a separate implementation request before changing it.

## Report MiniCBS evidence

Alongside OpenSpec's own verification report, list requirements separately under **Passed**, **Failed**, **Partially verified**, and **Unverified**, with concise implementation and verification evidence for each. Include test commands and actual results, conditional checks that were relevant, regressions or scope concerns found, and any gaps that prevented verification. Keep an unexecuted test, inferred behavior, or missing evidence out of the Passed category.
