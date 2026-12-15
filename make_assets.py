import json, os, sys
from PIL import Image

AND = os.path.dirname(os.path.abspath(__file__))          # .../maimai-offline/android
ROOT = os.path.dirname(AND)                               # .../maimai-offline
SRC_IMG = os.path.join(ROOT, 'images')
ASSETS = os.path.join(AND, 'app', 'src', 'main', 'assets')
IMG_OUT = os.path.join(ASSETS, 'images')
os.makedirs(IMG_OUT, exist_ok=True)

dx = json.load(open(os.path.join(ROOT, 'data', 'dxdata.json'), encoding='utf-8'))

def loc(d, *pref):
    if not isinstance(d, dict):
        return d if isinstance(d, str) else ''
    for k in pref:
        if d.get(k):
            return d[k]
    for v in d.values():
        if v:
            return v
    return ''

# lookup maps
diff_map = {d['difficulty']: d for d in dx['difficulties']}
type_map = {t['type']: t for t in dx['types']}
ver_map = {v['version']: v for v in dx['versions']}
ver_order = {v['version']: i for i, v in enumerate(dx['versions'])}
server_map = {s['id']: s for s in dx['servers']}
tag_map = {}
for t in dx.get('tags', []):
    tag_map[t['id']] = t
group_map = {g['id']: g for g in dx.get('tagGroups', [])}

def ver_abbr(v):
    x = ver_map.get(v)
    return x['abbr'] if x and x.get('abbr') else v

def tag_rel(tid):
    t = tag_map.get(tid)
    if not t:
        return None
    g = group_map.get(t.get('group_id'), {})
    return {'n': loc(t.get('localized_name'), 'zh-Hans', 'en', 'ja'), 'c': g.get('color') or '#7b88ab'}

alias_map = {}
for a in dx.get('aliases', []):
    alias_map.setdefault(a['song_id'], []).append(a['name'])

tagmap = {}
song_tags = {}
for ts in dx.get('tagSongs', []):
    tagmap.setdefault((ts['song_id'], ts['sheet_id']), []).append(ts['tag_id'])
    song_tags.setdefault(ts['song_id'], set()).add(ts['tag_id'])

def notes_str(nc):
    if not nc:
        return '—'
    def g(k): return nc.get(k)
    parts = [g('tap'), g('hold'), g('slide')]
    if nc.get('touch') is not None:
        parts.append(nc.get('touch'))
    parts.append(g('break'))
    if all(v is None for v in parts) and nc.get('total') is None:
        return '—'
    s = ' / '.join('-' if v is None else str(v) for v in parts)
    return s + ' · 总 ' + ('-' if nc.get('total') is None else str(nc.get('total')))

songs = []
for s in dx['songs']:
    sheets = []
    for sh in s['sheets']:
        d = diff_map.get(sh.get('difficulty'), {})
        ty = type_map.get(sh.get('type'), {})
        mv = sh.get('multiverInternalLevelValue')
        if isinstance(mv, dict) and mv:
            mv_sorted = sorted(mv.items(), key=lambda kv: ver_order.get(kv[0], 999))
            mv_list = [f"{ver_abbr(k)} {v}" for k, v in mv_sorted]
        else:
            mv_list = []
        srv = [server_map.get(x, {}).get('name', x) for x in (sh.get('serverIds') or [])]
        tags = [tag_rel(tid) for tid in tagmap.get((s['id'], sh.get('id')), [])]
        tags = [t for t in tags if t]
        sheets.append({
            'id': sh.get('internalId'),
            'type': ty.get('abbr') or sh.get('type'),
            'typeName': ty.get('name') or '',
            'diff': d.get('name') or sh.get('difficulty'),
            'color': d.get('color') or '#8695b8',
            'level': sh.get('level'),
            'internal': sh.get('internalLevelValue'),
            'designer': sh.get('noteDesigner'),
            'notes': notes_str(sh.get('noteCounts')),
            'version': ver_abbr(sh.get('version') or ''),
            'date': sh.get('releaseDate') or '',
            'special': bool(sh.get('isSpecial')),
            'multiver': mv_list,
            'servers': srv,
            'tags': tags,
            'comment': sh.get('comment'),
        })
    songs.append({
        'id': s['id'], 'title': s['title'], 'artist': s['artist'],
        'category': s['category'], 'version': ver_abbr(s['version']),
        'bpm': s.get('bpm'), 'isNew': s.get('isNew', False), 'isLocked': s.get('isLocked', False),
        'reading': s.get('reading') or '', 'aliases': alias_map.get(s['id'], []),
        'acronyms': s.get('searchAcronyms') or [], 'sheets': sheets,
        'tagIds': sorted(song_tags.get(s['id'], [])),
    })

# Fetch Diving-Fish CN metadata (is_new + from) with offline fallback
cn_new_ids = []
cn_from = {}
try:
    import urllib.request
    req = urllib.request.Request('https://www.diving-fish.com/api/maimaidxprober/music_data',
                                 headers={'User-Agent': 'Mozilla/5.0'})
    df_data = json.loads(urllib.request.urlopen(req, timeout=20).read().decode('utf-8'))
    for item in df_data:
        sid_str = str(item.get('id', ''))
        bi = item.get('basic_info') or {}
        if bi.get('is_new'):
            try: cn_new_ids.append(int(sid_str))
            except Exception: pass
        if bi.get('from'):
            cn_from[sid_str] = bi['from']
    print('diving-fish metadata: %d songs, %d cn_new' % (len(cn_from), len(cn_new_ids)))
except Exception as e:
    print('diving-fish metadata skipped (offline?):', e)

model = {
    'updatedAt': dx.get('updatedAt'),
    'counts': {'songs': len(songs), 'sheets': sum(len(s['sheets']) for s in songs),
               'aliases': sum(len(v) for v in alias_map.values())},
    'categories': [c['category'] for c in dx['categories']],
    'versions': [ver_abbr(v['version']) for v in dx['versions']],
    'tagGroups': [{'id': g['id'], 'name': loc(g.get('localized_name'), 'zh-Hans', 'en', 'ja')}
                  for g in dx.get('tagGroups', [])],
    'tags': [{'id': t['id'], 'name': loc(t.get('localized_name'), 'zh-Hans', 'en', 'ja'),
              'group': t.get('group_id')} for t in dx.get('tags', [])],
    'cnNewIds': cn_new_ids,
    'cnFrom': cn_from,
    'songs': songs,
}

data_fp = os.path.join(ASSETS, 'data.json')
json.dump(model, open(data_fp, 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
print('data.json written %.2f MB, songs=%d sheets=%d' % (
    os.path.getsize(data_fp) / 1e6, len(songs), model['counts']['sheets']))

# resize covers
MAX = 400
done = 0
skipped = 0
for s in songs:
    sid = s['id']
    dst = os.path.join(IMG_OUT, sid + '.jpg')
    if os.path.exists(dst) and os.path.getsize(dst) > 200:
        skipped += 1
        continue
    src = os.path.join(SRC_IMG, sid + '.jpg')
    if not os.path.exists(src):
        continue
    try:
        im = Image.open(src).convert('RGB')
        im.thumbnail((MAX, MAX), Image.LANCZOS)
        im.save(dst, 'JPEG', quality=82, optimize=True)
        done += 1
        if done % 200 == 0:
            print('  resized', done, flush=True)
    except Exception as e:
        print('  ERR cover', sid, e)
print('covers resized=%d skipped=%d' % (done, skipped))
tot = sum(os.path.getsize(os.path.join(IMG_OUT, f)) for f in os.listdir(IMG_OUT) if f.endswith('.jpg'))
print('assets images: %d files, %.1f MB' % (len(os.listdir(IMG_OUT)), tot / 1e6))
