# GitHub Actions architecture

Ekam keeps pull-request validation, on-demand developer artifacts, documentation deployment, and release publication separate.

## Workflows

| Workflow | Trigger | Responsibility |
| --- | --- | --- |
| `ci.yml` | Pull requests, pushes to `main`, manual | Parallel core/JVM, Android platform, Showcase, standalone Todo, and architecture checks. Manual runs also execute the optional actor performance baseline. The `CI summary (required)` job is the aggregate branch-protection check. |
| `codeql.yml` | Pull requests, pushes to `main`, weekly schedule | CodeQL analysis for Kotlin and Java. This is a separate security workflow, not part of the required CI summary. |
| `dependency-review.yml` | Pull requests | Fails on high-severity dependency changes introduced by a pull request. |
| `dependency-submission.yml` | Same-repository pull requests, pushes to `main` | Resolves the Gradle dependency graph and submits it to GitHub so Dependabot alerts can cover transitive dependencies. Fork PRs skip submission because GitHub withholds the required write permission. Requires the repository's Dependency Graph and Dependabot alerts settings to be enabled. |
| `demo-artifacts.yml` | Manual | Builds unsigned/debug Showcase and Todo APKs for developer testing. |
| `studio-build.yml` | Manual or called by release | Packages Studio for Linux, macOS Apple Silicon, macOS Intel, and Windows. Studio tests run in CI, not in this packaging workflow. |
| `pages.yml` | Documentation changes on `main`, manual | Builds and deploys the static documentation site. Deployments are never cancelled mid-flight. |
| `release.yml` | Version tag push | Verifies the candidate, builds Android and Studio assets, publishes libraries once, then creates the GitHub Release. |

The old independent tag-triggered package and release-artifact workflows have been removed. A version tag therefore has one release orchestrator and one package-publishing job.

## Pull-request policy

- Keep `CI summary (required)` as the required build/test status check in branch protection.
- Also require `CodeQL / Analyze Kotlin and Java` and `Dependency review / Review dependency vulnerabilities` after their first successful runs; these are separate workflows and are not included in the CI summary.
- The dependency-submission workflow must complete before the dependency-review action can evaluate the current trusted PR snapshot.
- Core, platform, Showcase, sample, and architecture jobs run independently so failures are easier to locate.
- Only superseded CI runs for the same pull request/ref are cancelled.
- Studio native installers are not built for pull requests.
- The actor performance benchmark is opt-in through a manual CI run; it does not slow ordinary PR validation or block the required summary.
- CodeQL and dependency review run independently from the aggregate CI summary.
- Gradle dependency refresh is not forced on every CI run; the Gradle action cache remains useful.

## Release protection setup

Before publishing a real release, configure a GitHub Environment named **`github-packages`**:

1. Open **Settings → Environments → github-packages**.
2. Add required reviewers (release maintainers) and enable prevention of self-review if appropriate.
3. Restrict deployment branches/tags to the repository's release-tag policy.
4. Ensure package publishing secrets (`SIGNING_KEY`, `SIGNING_KEY_ID`, and `SIGNING_PASSWORD`) are configured only where required.

The workflow references this environment, but required reviewers and branch restrictions are repository settings and must be configured by a repository administrator. Without those protection rules, the environment name alone does not create an approval gate.

The release job graph is intentionally ordered:

`verify → (Android assets + Studio packages) → package publication → GitHub Release`

A failed verification or failed artifact build prevents package publication. A failed package publication prevents the GitHub Release from being created. Package registries do not provide a multi-artifact transaction, so an infrastructure failure partway through Gradle publication may still leave some artifacts published; use immutable version tags and do not reuse a partially published version.

## Operating rules

- Do not create release tags until the release candidate is approved.
- Do not cancel an in-progress release.
- Manual Studio and demo builds are safe for development and do not publish packages.
- Keep workflow permissions minimal and add write permissions only to the job that needs them.
- All third-party actions in these workflows are pinned to full commit SHAs. Dependabot checks for upstream action updates weekly; review and merge those updates deliberately.
