import os
import tempfile
import unittest
import zipfile
import shutil
import subprocess
from pathlib import Path
from scripts.package_restart_update import find_root, safe_path, write_archive
from scripts.generate_download_links import build_links

class InfoPackageTest(unittest.TestCase):
    def test_layout_preserves_mode_and_file_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            base=Path(directory);root=base/'MooInfo';root.mkdir();file=root/'MooInfo';file.write_bytes(b'launcher');file.chmod(0o755)
            (root/'restart-update.identity').write_text('MooInfo\n1.1.7\nlinux-x64\n')
            jar=root/'MooInfo-1.1.7-runnable.jar';jar.write_bytes(b'fixture jar')
            out=base/'update.zip';write_archive(root,out,'1.1.7','linux-x64')
            with zipfile.ZipFile(out) as z:
                self.assertEqual(z.read('app/MooInfo'), b'launcher')
                self.assertIn('version=1.1.7',z.read('layout.tsv').decode())
                self.assertEqual(z.read('app/MooInfo-1.1.7-runnable.jar'),b'fixture jar')
                if os.name != 'nt': self.assertIn('f\t755\tMooInfo\n',z.read('layout.tsv').decode())
    def test_unsafe_archive_names_and_external_link(self):
        for name in ('../outside','C:/outside','a\\b','a/CON','a/../b','a\tfile'):
            with self.assertRaises(ValueError):safe_path(name)
        if os.name != 'nt':
            with tempfile.TemporaryDirectory() as directory:
                base=Path(directory);root=base/'root';root.mkdir();outside=base/'outside';outside.write_text('keep');(root/'link').symlink_to(outside)
                with self.assertRaises(ValueError):write_archive(root,base/'archive.zip','1.1.7','linux-x64')
                self.assertEqual(outside.read_text(),'keep')
    def test_old_download_links_never_select_new_ota(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d);(p/'MooInfo-1.1.7-mac-apple-silicon-restart-update-extra.zip').touch();(p/'MooInfo-1.1.7-mac-apple-silicon.dmg').touch()
            links=build_links(p,'v1.1.7');self.assertTrue(links['macSilicon'].endswith('.dmg'))
            (p/'MooInfo-1.1.7-mac-apple-silicon.dmg').unlink();self.assertEqual(build_links(p,'v1.1.7'),{})
    def test_ota_packaging_keeps_versioned_jar_separate(self):
        from xml.etree import ElementTree as ET
        root = ET.parse(Path(__file__).resolve().parents[1] / "pom.xml").getroot()
        ns = {"m": "http://maven.apache.org/POM/4.0.0"}
        for profile_id, config in (("windows-x64", "winConfig"), ("linux-x64", "linuxConfig")):
            with self.subTest(profile=profile_id):
                profiles = [p for p in root.findall("m:profiles/m:profile", ns) if p.findtext("m:id", namespaces=ns) == profile_id]
                self.assertEqual(len(profiles), 1)
                self.assertEqual(profiles[0].findtext(f".//m:configuration/m:{config}/m:wrapJar", namespaces=ns), "false")

    @unittest.skipUnless(shutil.which("node"), "Node is required for the signing-tool test")
    def test_signer_requires_reviewed_matching_key_and_all_four_assets(self):
        # Test-only ephemeral keypair exists inside a temporary fixture process, never the repo or a release.
        with tempfile.TemporaryDirectory() as d:
            base=Path(d)
            (base/"scripts").mkdir()
            (base/"src/main/resources").mkdir(parents=True)
            (base/"assets").mkdir()
            shutil.copy2(Path(__file__).with_name("sign_restart_update.mjs"),base/"scripts")
            script = """
import {generateKeyPairSync,verify} from 'node:crypto';
import {existsSync,readFileSync,writeFileSync,unlinkSync} from 'node:fs';
import {spawnSync} from 'node:child_process';
import {join} from 'node:path';
import assert from 'node:assert/strict';
const root=process.argv[1], dir=join(root,'assets'), pub=join(root,'src/main/resources/restart-update-public-key.txt');
const keys=generateKeyPairSync('ed25519'), other=generateKeyPairSync('ed25519');
const env={...process.env,MOOINFO_OTA_SIGNING_KEY_ID:'mooinfo-java-ota-v1',MOOINFO_OTA_SIGNING_KEY_PKCS8_BASE64:keys.privateKey.export({format:'der',type:'pkcs8'}).toString('base64')};
const run=()=>spawnSync(process.execPath,[join(root,'scripts/sign_restart_update.mjs'),dir,'v1.1.7','a'.repeat(40)],{env}).status;
writeFileSync(pub,'');assert.notEqual(run(),0);
writeFileSync(pub,other.publicKey.export({format:'der',type:'spki'}).toString('base64'));assert.notEqual(run(),0);
writeFileSync(pub,keys.publicKey.export({format:'der',type:'spki'}).toString('base64'));
for(const platform of ['mac-apple-silicon','mac-intel','windows-x64'])writeFileSync(join(dir,'MooInfo-1.1.7-restart-update-'+platform+'.zip'),platform);
assert.notEqual(run(),0);assert.equal(existsSync(join(dir,'restart-update-manifest.txt')),false);
writeFileSync(join(dir,'MooInfo-1.1.7-restart-update-linux-x64.zip'),'linux fixture');
assert.equal(run(),0);
const body=readFileSync(join(dir,'restart-update-manifest.txt')),sig=readFileSync(join(dir,'restart-update-manifest.txt.sig'));
assert.equal(verify(null,Buffer.concat([Buffer.from('mooinfo-restart-update-v1\\n'),body]),keys.publicKey,sig),true);
assert.notEqual(run(),0); // immutable outputs cannot be replaced
"""
            subprocess.run(["node","--input-type=module","-e",script,str(base)],check=True)
    def test_unique_native_image(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d);app=root/'MooInfo'/'MooInfo.app';app.mkdir(parents=True);self.assertEqual(find_root(root,'mac-apple-silicon'),app)
            (root/'MooInfo.app').mkdir();self.assertRaises(ValueError,find_root,root,'mac-apple-silicon')

if __name__=='__main__': unittest.main()
