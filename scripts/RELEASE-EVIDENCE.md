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
