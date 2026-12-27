"""Isolation regressions for the native smoke harness; no Java or display required."""
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
import os
import tempfile
import unittest
from unittest.mock import patch

from scripts import native_ui_smoke as smoke


class NativeSmokeIsolationTest(unittest.TestCase):
    def test_env_does_not_inherit_credentials_or_update_stage(self):
        fake_secrets = {
            "GH_TOKEN": "fake-token",
            "JAVA_TOOL_OPTIONS": "-Duser.home=/not-fixture",
            "MOOINFO_OTA_UPDATE_STAGE": "/not-fixture",
            "HTTPS_PROXY": "https://test.invalid",
            "HOME": "/not-fixture",
        }
        with tempfile.TemporaryDirectory() as directory, patch.dict(os.environ, fake_secrets):
            base = Path(directory)
            env = smoke.fixture_env(base, base / "fake-jdk" / "bin" / "java")
            for key in ("GH_TOKEN", "JAVA_TOOL_OPTIONS", "MOOINFO_OTA_UPDATE_STAGE", "HTTPS_PROXY"):
                self.assertNotIn(key, env)
            self.assertEqual(env["HOME"], str(base / "home"))
            self.assertEqual(env["USERPROFILE"], env["HOME"])
            self.assertEqual(env["MOOINFO_NATIVE_UI_FIXTURE"], smoke.MARKER)

    def test_child_uses_fixture_profile_and_suppresses_raw_host_output(self):
        seen = []

        class MockChild:
            returncode = 0

            def communicate(self, timeout):
                return ("REAL_HOST_OR_ENV_DATA_NOT_FOR_OUTPUT\n"
                        "MOOINFO_UI_SMOKE_OK theme=light,pages=11\n"), None

        def fake_popen(cmd, **kwargs):
            base = kwargs["cwd"]
            env = kwargs["env"]
            self.assertEqual(env["HOME"], str(base / "home"))
            self.assertIn("-Duser.home=" + env["HOME"], cmd)
            self.assertIn("-Djava.awt.headless=false", cmd)
            config = Path(env["HOME"], ".MooInfo", "config", "config.setting").read_text(encoding="utf-8")
            self.assertIn("autoCheckUpdate=false", config)
            self.assertIn("autoDownloadUpdate=false", config)
            self.assertIn("beforeVersion=1.2.0", config)
            self.assertIn("theme=Flat Light", config)
            self.assertEqual(Path(env["HOME"], ".mooinfo-ui-fixture").read_text(encoding="utf-8"), smoke.MARKER)
            seen.append(True)
            return MockChild()

        out = StringIO()
        with patch.object(smoke.subprocess, "Popen", side_effect=fake_popen), redirect_stdout(out):
            smoke.run_theme("light", "fake-classpath", Path("fake-jdk/bin/java"), "1.2.0", 2)
        self.assertEqual(seen, [True])
        self.assertIn("MOOINFO_UI_SMOKE_OK", out.getvalue())
        self.assertNotIn("REAL_HOST", out.getvalue())


if __name__ == "__main__":
    unittest.main()
