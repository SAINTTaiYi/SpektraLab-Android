#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Build the .hdiff patches and the manifest row for one release.

    python3 tools/delta-release/make_delta.py \
      --new ~/SpektraLab-apk/app/build/SpektraLab-complete.apk \
      --old ~/spk-debug/SpektraLab-1.7.8ep-arm64-v8a.apk \
      --version-code 1081 --version-name 1.7.8ez \
      --asset-base https://github.com/SAINTTaiYi/SpektraLab-Android/releases/download/v1.7.8ez \
      --out ~/spk-debug/delta/1.7.8ez

Writes `patch_<from>_to_<to>.hdiff` next to the manifest and prints the JSON.
`--post` sends the same JSON to the Worker's /admin/release (token in ADMIN_TOKEN,
never on the command line).
"""
import argparse, hashlib, json, os, re, shutil, subprocess, sys, time
from pathlib import Path

def sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for b in iter(lambda: f.read(1 << 20), b''):
            h.update(b)
    return h.hexdigest()

def version_of(apk):
    out = subprocess.check_output(['aapt', 'dump', 'badging', str(apk)], text=True)
    code = re.search(r"versionCode='(\d+)'", out)
    name = re.search(r"versionName='([^']+)'", out)
    if not code:
        raise SystemExit('no versionCode in ' + str(apk))
    return int(code.group(1)), (name.group(1) if name else '?')

def find_hdiffz(explicit):
    if explicit:
        return explicit
    if os.environ.get('HDIFFZ'):
        return os.environ['HDIFFZ']
    got = shutil.which('hdiffz')
    if got:
        return got
    guess = Path.home() / 'spk-debug/hdiff/HDiffPatch-5.1.3/hdiffz'
    if guess.is_file():
        return str(guess)
    raise SystemExit('hdiffz not found: set HDIFFZ or --hdiffz')

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--new', required=True)
    ap.add_argument('--old', action='append', default=[],
                    help='signed APK to patch from; repeat for several bases')
    ap.add_argument('--bases-dir', default='',
                    help='also use every *.apk here (newest version first)')
    ap.add_argument('--max-patches', type=int, default=30,
                    help='the Worker stores at most this many sources')
    ap.add_argument('--max-patch-mb', type=float, default=18.0,
                    help='skip a base whose patch is bigger than this')
    ap.add_argument('--max-total-patch-mb', type=float, default=80.0,
                    help='stop adding bases once the patches reach this size')
    ap.add_argument('--max-patch-fraction', type=float, default=0.90,
                    help='skip a patch bigger than this fraction of the full APK')
    ap.add_argument('--version-code', type=int, required=True)
    ap.add_argument('--version-name', required=True)
    ap.add_argument('--asset-base', required=True,
                    help='URL directory of this release\'s assets, without trailing slash')
    ap.add_argument('--full-url', default='')
    ap.add_argument('--build-date', default=time.strftime('%Y-%m-%d'))
    ap.add_argument('--summary', default='')
    ap.add_argument('--changelog-since', type=int, default=0,
                    help='first version this changelog covers; defaults to --version-code')
    ap.add_argument('--changelog', default='',
                    help='JSON file: [{"group":"fixed","title":"…","desc":"…"}]')
    ap.add_argument('--out', required=True)
    ap.add_argument('--hdiffz', default='')
    ap.add_argument('--post', default='', help='https://update.workshop.skin/admin/release')
    ap.add_argument('--cachedir', default='')
    a = ap.parse_args()

    out = Path(a.out).expanduser()
    out.mkdir(parents=True, exist_ok=True)
    new = Path(a.new).expanduser()
    if not new.is_file():
        raise SystemExit('missing new APK: ' + str(new))
    hdiffz = find_hdiffz(a.hdiffz)
    full_sha = sha256(new)
    full_size = new.stat().st_size
    # The release asset name is the versioned one, not the build machine's
    # staging name (`SpektraLab-complete.apk` lives only under app/build).
    full_url = a.full_url or (a.asset_base.rstrip('/') + '/SpektraLab-' +
                              a.version_name + '-arm64-v8a.apk')
    manual = 'https://update.workshop.skin/download'

    changelog = []
    if a.changelog:
        changelog = json.loads(Path(a.changelog).read_text())
    patches = []
    print('new %s  %d B  %s' % (new.name, full_size, full_sha))
    olds = [Path(p).expanduser() for p in a.old]
    if a.bases_dir:
        olds += sorted(Path(a.bases_dir).expanduser().glob('*.apk'))
    # **Every archived build is a possible starting point.** Newest first,
    # because the Worker keeps only a bounded number of sources and a tester is
    # far more likely to be one build behind than twenty.
    pairs, seen = [], set()
    for old in olds:
        key = str(old.resolve())
        if key in seen or not old.is_file():
            continue
        seen.add(key)
        from_code, from_name = version_of(old)
        if from_code < a.version_code:
            pairs.append((from_code, from_name, old))
    pairs.sort(key=lambda x: x[0], reverse=True)
    pairs = pairs[:max(0, a.max_patches)]
    total_patch = 0
    for from_code, from_name, old in pairs:
        patch = out / ('patch_%d_to_%d.hdiff' % (from_code, a.version_code))
        tmp = (Path(a.cachedir).expanduser() if a.cachedir else out) / (patch.name + '.tmp')
        cmd = [hdiffz, '-c-zlib-9', '-p-8', str(old), str(new), str(tmp)]
        print('running', ' '.join(cmd))
        subprocess.check_call(cmd)
        os.replace(tmp, patch)
        psize = patch.stat().st_size
        if (psize > a.max_patch_mb * 1048576.0 or
                psize > a.max_patch_fraction * full_size or
                total_patch + psize > a.max_total_patch_mb * 1048576.0):
            print('  skip %s (%d): %d B is too large for the asset budget' %
                  (from_name, from_code, psize))
            patch.unlink()
            continue
        total_patch += psize
        entry = {
            'fromVersionCode': from_code,
            'url': a.asset_base.rstrip('/') + '/' + patch.name,
            'size': patch.stat().st_size,
            'sha256': sha256(patch),
        }
        patches.append(entry)
        print('  from %s (%d) -> %s: %d B (%.2f MB, %.1f%% of full)  %s' % (
            from_name, from_code, a.version_name, entry['size'], entry['size'] / 1048576.0,
            100.0 * entry['size'] / max(1, full_size), entry['sha256'][:16]))

    body = {
        'versionCode': a.version_code,
        'versionName': a.version_name,
        'buildDate': a.build_date,
        'summary': a.summary,
        # **What the row's changelog starts at.** The Worker concatenates every
        # row whose `changelog_since` is newer than the caller's version, so a
        # release that bundles twenty versions says 1072 here and a one-line
        # release says its own code. Leave it out and the default (the code)
        # is right for a normal release.
        'changelogSince': a.changelog_since or a.version_code,
        'manualUrl': manual,
        'changelog': changelog,
        'full': {'url': full_url, 'size': full_size, 'sha256': full_sha},
        'patches': patches,
    }
    text = json.dumps(body, ensure_ascii=False, indent=2)
    (out / 'release.json').write_text(text + '\n', encoding='utf-8')
    print(text)

    if a.post:
        token = os.environ.get('ADMIN_TOKEN', '')
        if not token:
            raise SystemExit('ADMIN_TOKEN is empty; refusing to POST')
        import urllib.request
        req = urllib.request.Request(a.post, data=text.encode('utf-8'),
                                     headers={'content-type': 'application/json',
                                              'authorization': 'Bearer ' + token})
        with urllib.request.urlopen(req, timeout=20) as r:
            print('POST', r.status, r.read().decode('utf-8', 'replace'))

if __name__ == '__main__':
    main()
