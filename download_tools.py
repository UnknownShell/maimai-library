import urllib.request, os, sys, time

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'toolchain')
os.makedirs(ROOT, exist_ok=True)

TARGETS = [
    ('jdk17.zip',
     'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse?project=jdk'),
    ('cmdline-tools.zip',
     'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip'),
]

def download(name, url):
    dst = os.path.join(ROOT, name)
    if os.path.exists(dst) and os.path.getsize(dst) > 1_000_000:
        print(f'[skip] {name} exists {os.path.getsize(dst):,} bytes', flush=True)
        return
    t0 = time.time()
    req = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'})
    with urllib.request.urlopen(req, timeout=120) as r, open(dst, 'wb') as f:
        total = int(r.headers.get('Content-Length') or 0)
        got = 0
        last = 0
        while True:
            chunk = r.read(1024 * 256)
            if not chunk:
                break
            f.write(chunk)
            got += len(chunk)
            if got - last > 20_000_000 or (total and got == total):
                print(f'  {name}: {got/1e6:.1f}/{total/1e6:.1f} MB  {time.time()-t0:.0f}s', flush=True)
                last = got
    print(f'[done] {name} {os.path.getsize(dst):,} bytes in {time.time()-t0:.0f}s', flush=True)

for name, url in TARGETS:
    try:
        download(name, url)
    except Exception as e:
        print(f'[ERROR] {name}: {e}', flush=True)
        sys.exit(1)
print('ALL DOWNLOADS COMPLETE', flush=True)
