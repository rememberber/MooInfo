// Java-only Ed25519 signature, bound to the reviewed public trust anchor in the packaged client.
import {createPrivateKey,createPublicKey,createHash,sign,verify} from 'node:crypto';
import {createReadStream} from 'node:fs';
import {stat,writeFile,readFile} from 'node:fs/promises';
import {join} from 'node:path';
const [directory,tag,commit]=process.argv.slice(2);
const keyId='mooinfo-java-ota-v1',publicKey=(await readFile(new URL('../src/main/resources/restart-update-public-key.txt',import.meta.url),'utf8')).trim();
if(!publicKey)throw Error('Configure the independently reviewed Java Info public trust anchor before publishing');
if(!directory||!/^v[0-9]+\.[0-9]+\.[0-9]+$/.test(tag||'')||!/^[0-9a-f]{40}$/.test(commit||''))throw Error('Invalid Info release identity');
if(process.env.MOOINFO_OTA_SIGNING_KEY_ID!==keyId)throw Error('Wrong official signing key ID');
const secret=createPrivateKey({key:Buffer.from(process.env.MOOINFO_OTA_SIGNING_KEY_PKCS8_BASE64||'','base64'),format:'der',type:'pkcs8'});
const pub=createPublicKey(secret);
if(secret.asymmetricKeyType!=='ed25519'||pub.export({format:'der',type:'spki'}).toString('base64')!==publicKey)throw Error('Info pinned key mismatch');
let lines=['repository=rememberber/MooInfo',`tag=${tag}`,`commit=${commit}`,`keyId=${keyId}`];
for(const platform of ['mac-apple-silicon','mac-intel','windows-x64','linux-x64']){
  const name=`MooInfo-${tag.slice(1)}-restart-update-${platform}.zip`,path=join(directory,name),info=await stat(path);
  if(!info.isFile()||info.size<1||info.size>1024**3)throw Error('Missing/oversize Info OTA asset '+name);
  const hash=createHash('sha256');for await(const chunk of createReadStream(path))hash.update(chunk);
  lines.push(`${platform}\t${name}\t${info.size}\t${hash.digest('hex')}`);
}
const body=Buffer.from(lines.join('\n')+'\n','ascii'),message=Buffer.concat([Buffer.from('mooinfo-restart-update-v1\n','ascii'),body]),sig=sign(null,message,secret);
if(sig.length!==64||!verify(null,message,pub,sig))throw Error('Info signature self-check failed');
await writeFile(join(directory,'restart-update-manifest.txt'),body,{flag:'wx'});
await writeFile(join(directory,'restart-update-manifest.txt.sig'),sig,{flag:'wx'});
console.log('Signed exact four Info update archives for '+tag);
