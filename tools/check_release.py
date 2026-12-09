#!/usr/bin/env python3
"""Refuse duplicate/downgrade releases or changes to the permanent signing key."""
import json, os, subprocess, tempfile
from pathlib import Path

def gh(*args): return subprocess.check_output(['gh', *args], text=True)

def check_previous(current, previous):
    if int(previous['versionCode']) >= int(current['versionCode']):
        raise ValueError('Increase versionCode before publishing')
    if previous['signingCertSha256'] != current['signingCertSha256']:
        raise ValueError('Signing key changed: restore the original Harmon key')

if __name__ == '__main__':
    current = json.loads(Path('dist/android.json').read_text())
    repo = os.environ['GH_REPO']
    info=json.loads(gh('api',f'repos/{repo}'))
    if info['private'] or info.get('fork') or info.get('archived'):
        raise ValueError('Create a separate, public, non-fork Harmon repository')
    releases=json.loads(gh('release','list','--limit','100','--json','tagName,isDraft,isPrerelease,isLatest'))
    tag='v'+current['versionName']
    if any(r['tagName']==tag for r in releases): raise ValueError('Release tag already exists; use a new version')
    published=[r for r in releases if not r['isDraft']]
    if published:
        latest=next((r for r in published if r['isLatest']),None)
        if not latest: raise ValueError('No latest release; check repository release settings')
        with tempfile.TemporaryDirectory() as tmp:
            gh('release','download',latest['tagName'],'--pattern','android.json','--dir',tmp)
            check_previous(current,json.loads((Path(tmp)/'android.json').read_text()))
    print('Release repository, version and signing continuity verified')
