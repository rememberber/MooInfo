import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from scripts import prepare_jdks as jdks
from scripts.classify_ci_changes import docs_only, validate_download_links, changed_paths


class OptimizeCiTest(unittest.TestCase):
    def test_docs_allowlist_and_fail_closed(self):
        self.assertTrue(docs_only(["README.md", "download_links.json", "screenshot/a.png"]))
        for paths in (None, [], ["README.md", "pom.xml"], ["src/main/resources/docs.md"],
                      ["scripts/prepare_jdks.py"], [".github/workflows/check.yml"]):
            self.assertFalse(docs_only(paths))
        self.assertIsNone(changed_paths("0"*40, "a"*40))

    def test_download_links_validate_exact_common_version(self):
        with tempfile.TemporaryDirectory() as temp:
            location = Path(temp)/"links.json"
            links = {key: "https://github.com/rememberber/MooInfo/releases/download/v1.2.3/MooInfo-1.2.3-"+suffix
                     for key, suffix in {"windows": "windows-x64.exe", "macSilicon": "mac-apple-silicon.dmg",
                                         "mac": "mac-intel.dmg", "linux": "linux-x64.deb"}.items()}
            location.write_text(json.dumps(links))
            validate_download_links(location)
            links["linux"] = links["linux"].replace("1.2.3", "1.2.4")
            location.write_text(json.dumps(links))
            with self.assertRaises(ValueError):
                validate_download_links(location)

    def test_exact_java_and_jmods_setup_and_revalidated_cache(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            home = root/"setup-java"
            (home/"bin").mkdir(parents=True)
            (home/"bin/java.exe").write_bytes(b"synthetic setup-java native executable")
            (home/"release").write_text('IMPLEMENTOR="Eclipse Adoptium"\nIMPLEMENTOR_VERSION="Temurin-25.0.4.1+1"\n'
                                       'JAVA_RUNTIME_VERSION="25.0.4.1+1-LTS"\nOS_NAME="Windows"\nOS_ARCH="amd64"\n')
            source = root/"jmods.zip"
            with zipfile.ZipFile(source, "w") as archive:
                archive.writestr("jdk-25-jmods/java.base.jmod", "fixture module")
            metadata = {"name": "jdk.zip", "link": "https://github.com/adoptium/fixture",
                        "checksum": hashlib.sha256(source.read_bytes()).hexdigest(), "size": source.stat().st_size}
            spec = jdks.TARGETS["windows-x64"]
            def download(url, dest):
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(source.read_bytes())
            self.assertEqual(jdks.ci_temurin_release(home, "25"), "jdk-25.0.4.1+1")
            with self.assertRaisesRegex(ValueError, "platform"):
                jdks.verify_setup_java_platform(home, jdks.TARGETS["mac-arm64"])
            with patch.object(jdks, "exact_jmods_metadata", return_value=metadata), patch.object(jdks, "download_file", side_effect=download) as get:
                installed = jdks.prepare_setup_java(root, "25", spec, home)
                self.assertTrue(jdks.has_jmods(installed))
                self.assertEqual(get.call_count, 1)
                self.assertEqual(json.loads((installed/".mooinfo-jdk.json").read_text())["jmodsSha256"], metadata["checksum"])
                cached = jdks.prepare_setup_java(root, "25", spec, home, cache_only=True)
                self.assertEqual(get.call_count, 1)
                cached.write_bytes(b"tampered")
                jdks.prepare_setup_java(root, "25", spec, home, cache_only=True)
                self.assertEqual(get.call_count, 2)
                cached.write_bytes(b"tampered")
                get.side_effect = lambda _, p: p.write_bytes(b"invalid new download")
                with self.assertRaisesRegex(ValueError, "SHA-256"):
                    jdks.prepare_setup_java(root, "25", spec, home, cache_only=True)
                self.assertFalse(cached.exists())


if __name__ == "__main__":
    unittest.main()
