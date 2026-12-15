import os
from PIL import Image, ImageChops, ImageDraw

AND = r'C:\Users\unknown\Documents\deepseek-harness\default-workspace\maimai-offline\android'
ATT = r'C:\Users\unknown\.dsh\attachments\v1\objects\5d\5ddaf48c8187e1c4163041fb022b05285ea2e9eec36f9a3254e02c3d49dd35cc'
res = os.path.join(AND, 'app', 'src', 'main', 'res', 'mipmap-xxxhdpi')
os.makedirs(res, exist_ok=True)

src = ATT if os.path.exists(ATT) else os.path.join(AND, '..', 'images', 'dsng_8694s3rf4n.jpg')
print('using source:', src, 'exists', os.path.exists(src))

im = Image.open(src).convert('RGB')
W, H = im.size
print('source size', im.size)

# auto-crop near-white borders
bg = Image.new('RGB', im.size, (255, 255, 255))
diff = ImageChops.difference(im, bg)
bbox = diff.getbbox()
if bbox:
    pad = int(min(W, H) * 0.03)
    l = max(0, bbox[0] - pad); t = max(0, bbox[1] - pad)
    r = min(W, bbox[2] + pad); b = min(H, bbox[3] + pad)
    im = im.crop((l, t, r, b))
    print('cropped', (l, t, r, b), '->', im.size)

# square canvas with white bg
w, h = im.size
side = max(w, h)
canvas = Image.new('RGB', (side, side), (255, 255, 255))
canvas.paste(im, ((side - w) // 2, (side - h) // 2))

S = 432
sq = canvas.resize((S, S), Image.LANCZOS)
dst_sq = os.path.join(res, 'ic_launcher.png')
sq.save(dst_sq, 'PNG')
print('wrote', dst_sq, os.path.getsize(dst_sq))

# round version
mask = Image.new('L', (S, S), 0)
d = ImageDraw.Draw(mask)
d.ellipse([0, 0, S - 1, S - 1], fill=255)
round_img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
round_img.paste(sq, (0, 0), mask)
dst_rd = os.path.join(res, 'ic_launcher_round.png')
round_img.save(dst_rd, 'PNG')
print('wrote', dst_rd, os.path.getsize(dst_rd))
