import urllib.request, re, os, sys, hashlib, zipfile, shutil

TOOL = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'toolchain')
SDK = os.path.join(TOOL, 'sdk')
PKGS = os.path.join(TOOL, 'pkgs')
os.makedirs(PKGS, exist_ok=True)

REPO = 'https://dl.google.com/android/repository/repository2-1.xml'
HOST = 'https://dl.google.com/android/repository/'

print('Fetching repository manifest...')
xml = urllib.request.urlopen(urllib.request.Request(REPO, headers={'User-Agent': 'Mozilla/5.0'}), timeout=60).read().decode('utf-8', 'replace')

# Common channel remote packages
want = {'platforms;android-34': None, 'build-tools;34.0.0': None}
# split by remotePackage blocks
for m in re.finditer(r'<remotePackage path="([^"]+)"(.*?)</remotePackage>', xml, re.S):
    path, body = m.group(1), m.group(2)
    if path in want and want[path] is None:
        # find first <archive> in channel 0 complete
        am = re.search(r'<archive>.*?</archive>', body, re.S)
        if not am:
            continue
        ablock = am.group(0)
        um = re.search(r'<url>([^<]+)</url>', ablock)
        cm = re.search(r'<checksum[^>]*>([^<]+)</checksum>', ablock)
        szm = re.search(r'<size>(\d+)</size>', ablock)
        want[path] = {'url': um.group(1) if um else None,
                      'sha1': cm.group(1) if cm else None,
                      'size': int(szm.group(1)) if szm else 0}

print('Resolved:', want)
for p, info in want.items():
    if not info or not info['url']:
        print('!! could not resolve', p); sys.exit(1)

def sha1(fp):
    h = hashlib.sha1()
    with open(fp, 'rb') as f:
        for b in iter(lambda: f.read(1 << 20), b''):
            h.update(b)
    return h.hexdigest()

def dl(p, info):
    fn = info['url'].split('/')[-1]
    dst = os.path.join(PKGS, fn)
    if os.path.exists(dst) and (not info['sha1'] or sha1(dst) == info['sha1']):
        print('skip', fn); return dst
    print('download', fn, info['size'] / 1e6, 'MB')
    url = HOST + info['url']
    with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'}), timeout=300) as r, open(dst, 'wb') as f:
        got = 0
        while True:
            b = r.read(1 << 20)
            if not b: break
            f.write(b); got += len(b)
    if info['sha1'] and sha1(dst) != info['sha1']:
        print('!! sha1 mismatch for', fn); sys.exit(1)
    print('ok', fn, os.path.getsize(dst))
    return dst

def extract(zf, dest):
    if os.path.exists(dest): shutil.rmtree(dest)
    os.makedirs(dest)
    with zipfile.ZipFile(zf) as z:
        z.extractall(dest)

for p, info in want.items():
    zf = dl(p, info)
    tmp = os.path.join(PKGS, '_ex_' + os.path.basename(zf))
    extract(zf, tmp)
    top = os.listdir(tmp)
    inner = os.path.join(tmp, top[0]) if len(top) == 1 and os.path.isdir(os.path.join(tmp, top[0])) else tmp
    if p.startswith('platforms;'):
        dest = os.path.join(SDK, 'platforms', p.split(';')[1])
    else:
        dest = os.path.join(SDK, 'build-tools', p.split(';')[1])
    if os.path.exists(dest): shutil.rmtree(dest)
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    shutil.move(inner, dest)
    shutil.rmtree(tmp, ignore_errors=True)
    print('installed ->', dest, '| contents:', os.listdir(dest)[:6])

print('DONE')
print('platforms:', os.listdir(os.path.join(SDK, 'platforms')))
print('build-tools:', os.listdir(os.path.join(SDK, 'build-tools')))
