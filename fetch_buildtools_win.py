import urllib.request, re, os, sys, hashlib, zipfile, shutil

HERE = os.path.dirname(os.path.abspath(__file__))
TOOL = os.path.join(HERE, 'toolchain')
SDK = os.path.join(TOOL, 'sdk')
PKGS = os.path.join(TOOL, 'pkgs')
os.makedirs(PKGS, exist_ok=True)

REPO = 'https://dl.google.com/android/repository/repository2-1.xml'
HOST = 'https://dl.google.com/android/repository/'
xml = urllib.request.urlopen(urllib.request.Request(REPO, headers={'User-Agent': 'Mozilla/5.0'}), timeout=60).read().decode('utf-8', 'replace')

m = re.search(r'<remotePackage path="build-tools;34\.0\.0"(.*?)</remotePackage>', xml, re.S)
body = m.group(1)
chosen = None
for am in re.finditer(r'<archive>(.*?)</archive>', body, re.S):
    ab = am.group(1)
    host = re.search(r'<host-os>([^<]+)</host-os>', ab)
    if host and host.group(1) == 'windows':
        url = re.search(r'<url>([^<]+)</url>', ab).group(1)
        sha = re.search(r'<checksum[^>]*>([^<]+)</checksum>', ab).group(1)
        sz = int(re.search(r'<size>(\d+)</size>', ab).group(1))
        chosen = (url, sha, sz)
        break
print('windows build-tools archive:', chosen)
if not chosen:
    print('no windows archive found'); sys.exit(1)

url, sha, sz = chosen
fn = url.split('/')[-1]
dst = os.path.join(PKGS, fn)
def sha1(fp):
    h = hashlib.sha1()
    with open(fp, 'rb') as f:
        for b in iter(lambda: f.read(1 << 20), b''):
            h.update(b)
    return h.hexdigest()
if not (os.path.exists(dst) and sha1(dst) == sha):
    print('downloading', fn, sz / 1e6, 'MB')
    with urllib.request.urlopen(urllib.request.Request(HOST + url, headers={'User-Agent': 'Mozilla/5.0'}), timeout=300) as r, open(dst, 'wb') as f:
        while True:
            b = r.read(1 << 20)
            if not b: break
            f.write(b)
    assert sha1(dst) == sha, 'sha1 mismatch'
print('ok', fn, os.path.getsize(dst))

tmp = os.path.join(PKGS, '_bt_win')
if os.path.exists(tmp): shutil.rmtree(tmp)
os.makedirs(tmp)
with zipfile.ZipFile(dst) as z: z.extractall(tmp)
top = os.listdir(tmp)
inner = os.path.join(tmp, top[0]) if len(top) == 1 and os.path.isdir(os.path.join(tmp, top[0])) else tmp
dest = os.path.join(SDK, 'build-tools', '34.0.0')
if os.path.exists(dest): shutil.rmtree(dest)
shutil.move(inner, dest)
shutil.rmtree(tmp, ignore_errors=True)
print('installed build-tools ->', dest)
for exe in ['aapt2.exe', 'd8.bat', 'zipalign.exe', 'apksigner.bat', 'lib\\d8.jar']:
    p = os.path.join(dest, exe)
    print(('OK  ' if os.path.exists(p) else 'MISS'), exe)
