#!/usr/bin/env python3
"""Generate an immutable-version release feed from the built and signed APK."""
import argparse, hashlib, json, re, subprocess, shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

def metadata(root=ROOT):
    gradle = (root / 'app/build.gradle.kts').read_text()
    def get(name, pattern):
        match = re.search(r'^\s*' + name + r'\s*=\s*' + pattern, gradle, re.M)
        if not match:
            raise ValueError('Missing ' + name)
        return match.group(1)
    version = get('versionName', r'"([0-9]+\.[0-9]+\.[0-9]+)"')
    code = int(get('versionCode', r'(\d+)'))
    min_sdk = int(get('minSdk', r'(\d+)'))
    # Support both integer and explicit major/minor Android SDK DSL.
    match = re.search(r'(?m)^\s*compileSdk\s*=\s*(\d+)\b', gradle)
    if match:
        sdk = int(match.group(1))
    else:
        sdk = int(get('version', r'release\((\d+)\)'))
    app_id = get('applicationId', r'"([a-zA-Z0-9_.]+)"')
    if app_id != 'com.gaganatha.harmon' or not 0 < code < 2100000000:
        raise ValueError('Invalid Harmon application ID/version')
    notes = json.loads((root/'app/src/main/assets/changelog.json').read_text())[0]
    if notes['version'] != version or not notes['items']:
        raise ValueError('Update changelog.json for this version first')
    return version, code, min_sdk, sdk, app_id, notes

def valid_repo(repo):
    return bool(re.fullmatch(r'[A-Za-z0-9-]+/[A-Za-z0-9_.-]+', repo)) and repo.split('/')[1] not in ('.','..') and repo.lower() != 'flinnzee/hidara-android'

def feed(repo, apk, cert, root=ROOT):
    if not valid_repo(repo): raise ValueError('Use a separate Harmon repository')
    version, code, min_sdk, _, _, notes = metadata(root)
    if not re.fullmatch(r'[0-9a-f]{64}', cert): raise ValueError('Invalid certificate fingerprint')
    size = apk.stat().st_size
    if not 0 < size <= 512*1024*1024: raise ValueError('Invalid APK size')
    with apk.open('rb') as stream: digest = hashlib.file_digest(stream, 'sha256').hexdigest()
    return {'versionCode': code, 'versionName': version, 'date': notes['date'],
            'apk': f'https://github.com/{repo}/releases/download/v{version}/Harmon-{version}.apk',
            'size': size, 'sha256': digest, 'minSdk': min_sdk, 'beta': True,
            'signingCertSha256': cert, 'notes': notes['items']}

def validate_min_sdk(badging, expected):
    values = re.findall(r"(?m)^(?:sdkVersion|minSdkVersion):[ \t]*'([^'\r\n]+)'[ \t]*$", badging)
    if not values or set(values) != {str(expected)}:
        raise ValueError(f'Unexpected minSdk: expected {expected}, found {values}')
    print(f'APK minSdk verified: {expected}')

def main():
    p=argparse.ArgumentParser(); p.add_argument('--metadata',action='store_true'); p.add_argument('--repo'); p.add_argument('--apk',type=Path); p.add_argument('--build-tools',type=Path); p.add_argument('--out',type=Path,default=ROOT/'dist'); a=p.parse_args()
    version,code,min_sdk,sdk,app_id,notes=metadata()
    if a.metadata:
        print(f'version={version}\ncode={code}\nsdk={sdk}'); return
    if not a.apk or not a.build_tools or not a.repo: p.error('--repo, --apk and --build-tools are required')
    badging=subprocess.check_output([str(a.build_tools/'aapt2'),'dump','badging',str(a.apk)],text=True)
    package=next(line for line in badging.splitlines() if line.startswith('package:'))
    for expected in (f"name='{app_id}'", f"versionCode='{code}'", f"versionName='{version}'"):
        if expected not in package: raise ValueError('Unexpected APK metadata: '+package)
    validate_min_sdk(badging, min_sdk)
    signing=subprocess.check_output([str(a.build_tools/'apksigner'),'verify','--print-certs',str(a.apk)],text=True)
    certs=re.findall(r'Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})',signing)
    if len(certs)!=1: raise ValueError('Expected exactly one signing certificate')
    data=feed(a.repo,a.apk,certs[0].lower())
    a.out.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(a.apk,a.out/f'Harmon-{version}.apk')
    (a.out/'android.json').write_text(json.dumps(data,indent=2)+'\n')
    (a.out/'release-notes.md').write_text(f'# Harmon {version} beta\n\n'+ '\n'.join(f"- **{n['title']}** — {n.get('text','')}" for n in notes['items'])+'\n\nIndependent GPLv3 fork. The matching source is attached automatically by GitHub as the release tag archive.\n')

if __name__=='__main__': main()
