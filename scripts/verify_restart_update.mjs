// Verify the exact signed OTA manifest using only the client's pinned public key.
import {createPublicKey, verify} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import {join} from 'node:path';
const [directory] = process.argv.slice(2);
const pinned = (await readFile(new URL('../src/main/resources/restart-update-public-key.txt', import.meta.url), 'utf8')).trim();
const key = createPublicKey({key: Buffer.from(pinned, 'base64'), format: 'der', type: 'spki'});
const body = await readFile(join(directory, 'restart-update-manifest.txt'));
const sig = await readFile(join(directory, 'restart-update-manifest.txt.sig'));
if (key.asymmetricKeyType !== 'ed25519' || sig.length !== 64 ||
    !verify(null, Buffer.concat([Buffer.from('mooinfo-restart-update-v1\n','ascii'), body]), key, sig)) {
  throw Error('Pinned Info OTA manifest signature verification failed');
}
console.log('Verified exact signed OTA manifest using pinned public key');
