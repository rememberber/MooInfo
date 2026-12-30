# CI release verification and compact review

The tag-triggered Build installers workflow builds each of the four native
candidates once. The existing platform package verifier remains mandatory
(including the native macOS signature and DMG checks). After those checks the
native job seals each file with its byte length, SHA-256 and SHA-512, product,
version, platform, exact GitHub commit/run/attempt, and publishes candidate
evidence alongside the artifacts.

The release job downloads the same-run candidates, validates the immutable
artifact IDs/digests against the run API, checks candidate evidence hashes and
every payload hash, and refuses mixed source commits, run attempts, missing
platforms, duplicated names or altered bytes. It signs the original independent
MooInfo OTA manifest and checks the pinned public key without the signing secret.
The draft release remains unpublished unless every GitHub release asset name,
size and SHA-256 matches the verified payload. SHA-512 is verified within CI
against the native candidate, not supplied by GitHub's asset metadata.

The compact Actions artifact `release-evidence` contains
`release-evidence.json` with candidate source identity, artifact IDs/digests,
verification results, published asset IDs and both hashes. The download-link job
consumes and checks only this compact file. A regular release review can inspect
the workflow and this file without downloading installers to a local Mac.
Download real binaries only for anomaly investigation, explicit spot checks, or
authorized local ARM acceptance fallback; that fallback is not hosted CI.
The evidence file is a CI report, not a standalone externally signed
attestation; the existing OTA manifest is independently signed.

A retry that mixes run attempts is deliberately refused. Rerun all jobs to
produce a coherent new candidate attempt. Existing public tags/releases are
never replaced automatically.

## Measured CI improvements

The previous cache stored both downloaded and expanded JDKs (roughly 396–447
MB per platform), and was scoped to each release tag. Later tags cannot restore
earlier tag-only caches. Packaging now reuses the native Temurin JDK installed
by setup-java, verifies its exact vendor release/OS/architecture, and downloads
or restores only the matching vendor JMOD archive. Both fresh and restored
JMOD bytes must match official Adoptium release metadata (size and SHA-256).
A Linux-only cache-warmer populates per-target cross-OS caches on the default
branch when the preparation workflow changes, or manually before another
release. Cache keys bind target and exact JDK release; bump the schema version
if archive layout changes. A cache miss downloads only matching JMODs; it does
not re-download the native JDK.

For README/screenshots/Pages configuration/static download-link changes, Check
MooInfo classifies the complete Git diff against an explicit allowlist and
validates the download-link JSON. Known docs-only changes avoid the three
native runners and Maven tests. Unknown/mixed diffs and manual dispatches
still run the full suite; release tag CI independently runs full updater tests
and all native package checks. Existing pages and files are not added to the
allowlist merely because they have a Markdown extension.

The v1.2.2 hosted timings measured Windows JDK prep 51s + cache save 31s,
Linux JDK prep 43s, Intel package build 121s + OTA archive 24s, release upload
and validation 78s. Docs-only checks spent up to 15 minutes waiting for a
canceled ARM runner. The release now avoids the full repeated link-job
download as well. These are measured previous-run durations, not claims about
unmeasured new hosted runtimes; actual future runs will quantify improvement.
The native package creation, compression, signing, updater extraction and
release upload itself remain mandatory.

Manual all-platform builds on independent CI branches verify the same exact
run artifact identities and candidate payload hashes through an unsigned
preflight job. Its compact `unsigned-candidate-evidence` artifact contains
only the verified native candidate report. It deliberately does not claim that
an OTA manifest was signed, a public asset verified, or that a release exists.
Only a real tag push can invoke the existing signing/publication jobs. Those
jobs alone have the required write permissions.
