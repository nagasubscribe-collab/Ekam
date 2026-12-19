# Security Policy

## Supported releases

Security fixes are developed against the current supported Ekam release line. Until the first
stable 1.0.0 release is published, `main` is the supported development and validation target.
The previously published prototype 1.0.0 packages are superseded and are not the supported
release line. Do not assume a stable release or security-support commitment until publication
is announced in the repository release notes.

## Reporting a vulnerability

Please do not report security vulnerabilities in public issues. If GitHub's private vulnerability reporting is enabled for this repository, use it. Otherwise,
contact the maintainers privately and request a secure reporting path before public disclosure. Include the affected module and version, impact,
reproduction steps, and any suggested mitigation. Do not include real credentials, tokens, or
private user data in a report.

The maintainers will acknowledge reports, assess severity and affected versions, and coordinate
a fix and disclosure timeline with the reporter.

## Dependency hygiene

Ekam uses automated dependency update proposals for Gradle dependencies and GitHub Actions.
Dependency updates are reviewed and validated through the repository's CI before merge.
