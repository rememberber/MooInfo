import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from scripts import release_evidence as evidence
from scripts.generate_download_links import main as links


class ReleaseEvidenceTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.env = patch.dict(os.environ, {"GITHUB_REPOSITORY": evidence.REPOSITORY, "GITHUB_SHA": "a"*40,
            "GITHUB_RUN_ID": "123", "GITHUB_RUN_ATTEMPT": "1", "GITHUB_OUTPUT": str(self.root/"github-output")})
        self.env.start()
        self.addCleanup(self.env.stop)
        self.candidates = self.root/"candidates"
        self.candidates.mkdir()
        self.bindings = {}
        api = []
        for i, platform in enumerate(evidence.PLATFORMS, 1):
            directory = self.candidates/platform
            directory.mkdir()
            for name in evidence.required_names("1.2.3", platform):
                (directory/name).write_bytes(name.encode())
            evidence.candidate(directory, "v1.2.3", platform)
            digest = "sha256:"+str(i)*64
            self.bindings[platform] = [str(i), digest, evidence.hash_file(directory/evidence.MANIFEST)["sha256"]]
            api.append({"id": i, "name": platform, "expired": False, "digest": digest,
                        "workflow_run": {"id": 123, "head_sha": "a"*40}})
        self.api = self.root/"artifact-api.json"
        evidence.write(self.api, {"artifacts": api})
        self.output = self.root/"upload"
        self.report = self.root/"candidate-report.json"

    def assemble(self):
        evidence.assemble(self.candidates, self.output, "v1.2.3", self.api, json.dumps(self.bindings), self.report)

    def test_exact_candidate(self):
        self.assemble()
        report = evidence.read(self.report)
        self.assertEqual(len(report["candidates"]), 4)
        self.assertEqual(len(list(self.output.iterdir())), 8)
        self.assertEqual(report["commit"], "a"*40)

    def test_tampered_payload_rejected(self):
        file = next(p for p in (self.candidates/"mac-intel").iterdir() if p.suffix == ".dmg")
        file.write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "SHA-256/SHA-512"):
            self.assemble()

    def test_wrong_source_rejected(self):
        api = evidence.read(self.api)
        api["artifacts"][0]["workflow_run"]["head_sha"] = "b"*40
        evidence.write(self.api, api)
        with self.assertRaisesRegex(ValueError, "Wrong artifact source"):
            self.assemble()

    def test_wrong_digest_rejected(self):
        self.bindings["mac-intel"][1] = "sha256:"+"f"*64
        with self.assertRaisesRegex(ValueError, "metadata mismatch"):
            self.assemble()

    def test_wrong_attempt_rejected(self):
        with patch.dict(os.environ, {"GITHUB_RUN_ATTEMPT": "2"}):
            with self.assertRaisesRegex(ValueError, "identity or attempt"):
                self.assemble()

    def test_published_digests_and_compact_links(self):
        self.assemble()
        manifest = ["repository="+evidence.REPOSITORY, "tag=v1.2.3", "commit="+"a"*40, "keyId=mooinfo-java-ota-v1"]
        for p in evidence.PLATFORMS:
            r = evidence.hash_file(self.output/f"MooInfo-1.2.3-restart-update-{p}.zip")
            manifest.append(f"{p}\t{r['name']}\t{r['size']}\t{r['sha256']}")
        (self.output/"restart-update-manifest.txt").write_text("\n".join(manifest)+"\n")
        (self.output/"restart-update-manifest.txt.sig").write_bytes(b"fake signature")
        published = []
        for i, p in enumerate(self.output.iterdir(), 1):
            r = evidence.hash_file(p)
            published.append({"name": r["name"], "id": str(i), "size": r["size"], "digest": "sha256:"+r["sha256"]})
        meta = self.root/"published.json"
        evidence.write(meta, {"assets": published})
        compact = self.root/"release-evidence.json"
        # Separate pinned-signature check must run; the real script is exercised
        # in the Node fixture below and in the actual release runner.
        with patch.object(evidence.subprocess, "run") as verify:
            evidence.verify_published(self.output, self.report, meta, compact)
            verify.assert_called_once()
        output = self.root/"links.json"
        links(["--release-evidence", str(compact), "--tag", "v1.2.3", "--output", str(output)])
        self.assertEqual(len(evidence.read(output)), 4)
        published[0]["digest"] = "sha256:"+"a"*64
        evidence.write(meta, {"assets": published})
        with patch.object(evidence.subprocess, "run"):
            with self.assertRaisesRegex(ValueError, "Published asset metadata mismatch"):
                evidence.verify_published(self.output, self.report, meta, compact)

    def test_pinned_signature_verifier_accepts_and_rejects(self):
        import shutil, subprocess
        if not shutil.which("node"):
            self.skipTest("Node unavailable")
        fixture = self.root/"fixture"
        (fixture/"scripts").mkdir(parents=True)
        (fixture/"src/main/resources").mkdir(parents=True)
        shutil.copy(Path(evidence.__file__).with_name("verify_restart_update.mjs"), fixture/"scripts")
        subprocess.run(["node", "--input-type=module", "-e", """
import {generateKeyPairSync,sign} from 'node:crypto';
import {writeFileSync} from 'node:fs';
const {privateKey,publicKey}=generateKeyPairSync('ed25519');
const body=Buffer.from('fixture');
writeFileSync('src/main/resources/restart-update-public-key.txt',publicKey.export({format:'der',type:'spki'}).toString('base64'));
writeFileSync('restart-update-manifest.txt',body);
writeFileSync('restart-update-manifest.txt.sig',sign(null,Buffer.concat([Buffer.from('mooinfo-restart-update-v1\\n'),body]),privateKey));
"""], cwd=fixture, check=True)
        cmd = ["node", str(fixture/"scripts/verify_restart_update.mjs"), str(fixture)]
        subprocess.run(cmd, check=True)
        (fixture/"restart-update-manifest.txt").write_bytes(b"tampered")
        self.assertNotEqual(subprocess.run(cmd, capture_output=True).returncode, 0)


if __name__ == "__main__":
    unittest.main()
