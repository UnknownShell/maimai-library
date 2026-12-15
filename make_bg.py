from PIL import Image
import os

AND = r'C:\Users\unknown\Documents\deepseek-harness\default-workspace\maimai-offline\android'
ATT = r'C:\Users\unknown\.dsh\attachments\v1\objects\00\0021227eba00a64acaeb4f601e1ea632d636fb5eef8d4cfbd21b4e23595a207f'
assets = os.path.join(AND, 'app', 'src', 'main', 'assets')
os.makedirs(assets, exist_ok=True)

im = Image.open(ATT).convert('RGB')
w, h = im.size
print('source', im.size)
im.thumbnail((1440, 1900), Image.LANCZOS)
dst = os.path.join(assets, 'bg_prism.jpg')
im.save(dst, 'JPEG', quality=85, optimize=True)
print('wrote', dst, os.path.getsize(dst), 'dims', im.size)
