import sys, zipfile

# Rebuild the APK zip: keep all entries, but store assets/images/* with DEFLATE
# compression so Android AssetManager reads them via inflate (robust), and add
# the freshly compiled classes.dex.
base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
zin = zipfile.ZipFile(base, 'r')
zout = zipfile.ZipFile(out, 'w')
n_img = 0
for zi in zin.infolist():
    data = zin.read(zi.filename)
    if zi.filename.startswith('assets/'):
        zout.writestr(zi.filename, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=6)
        n_img += 1
    else:
        zout.writestr(zi.filename, data, compress_type=zi.compress_type)
with open(dex, 'rb') as f:
    dexdata = f.read()
zout.writestr('classes.dex', dexdata, compress_type=zipfile.ZIP_DEFLATED, compresslevel=6)
zout.close()
zin.close()
print('packed %s  images(deflate)=%d  dex=%d' % (out, n_img, len(dexdata)))
