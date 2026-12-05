import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { copyFileSync, lstatSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';

const [source, target, version, sha, tag] = process.argv.slice(2);
const build = /^0\.1\.([1-9][0-9]{0,4})$/.exec(version)?.[1];
if (!build || Number(build) > 65534 || !/^[a-f0-9]{40}$/.test(sha) || tag !== `v${version}`) throw Error('Invalid release identity');
const git=(...args)=>execFileSync('git',['--no-replace-objects',...args],{encoding:'utf8'}).trim();
if (git('rev-parse','HEAD') !== sha || git('rev-parse','--is-shallow-repository') !== 'false' || git('rev-list','--count',sha) !== build) throw Error('Release does not match Git history');

const download = `copycat-${version}.apk`;
const checksum = `${download}.sha256`;
if (readdirSync(source).sort().join(',') !== `build.json,${download}`) throw Error('Unexpected Android build inventory');
const apk = resolve(source, download);
const info = join(source,'build.json');
if (![apk,info].every(file=>lstatSync(file).isFile())) throw Error('Invalid Android build file');
const manifest = JSON.parse(readFileSync(info,'utf8'));
const digest = createHash('sha256').update(readFileSync(apk)).digest('hex');
if (manifest.version !== version || manifest.sourceSha !== sha || manifest.sha256 !== digest) throw Error('Android build source or digest mismatch');

const tools = join(process.env.ANDROID_HOME, 'build-tools', '36.0.0');
const win = process.platform === 'win32';
const badging = execFileSync(join(tools,win?'aapt.exe':'aapt'),['dump','badging',apk],{encoding:'utf8'});
const expected = `package: name='org.everyonesoftware.copycat' versionCode='${build}' versionName='${version}'`;
if (!badging.split(/\r?\n/).some(line=>line.startsWith(expected+' '))) throw Error('APK package or version mismatch');
const args = ['verify','--print-certs',apk];
const cert = win
  ? execFileSync('bash',['-c','"$(cygpath -u "$1")" "${@:2}"','bash',join(tools,'apksigner.bat'),...args],{encoding:'utf8'})
  : execFileSync(join(tools,'apksigner'),args,{encoding:'utf8'});
const signers = [...cert.matchAll(/^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})\s*$/gmi)].map(x=>x[1].toLowerCase());
if (signers.length !== 1 || signers[0] !== 'e5449b83afe663769bc6c7553c2f95087a892430b853cfca296ef6db1d517353') throw Error('APK signer does not match Copycat signing identity');
copyFileSync(apk,join(target,download));
writeFileSync(join(target,checksum),`${digest}  ${download}\n`,{flag:'wx'});
console.log(JSON.stringify({download,checksum}));