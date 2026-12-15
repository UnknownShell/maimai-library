import json, os, collections

ROOT = r'C:\Users\unknown\Documents\deepseek-harness\default-workspace\maimai-offline'
dx = json.load(open(os.path.join(ROOT,'data','dxdata.json'), encoding='utf-8'))

mv_count = 0
so_count = 0
mv_examples = []
so_examples = []
keys_mv = collections.Counter()
for s in dx['songs']:
    for sh in s['sheets']:
        mv = sh.get('multiverInternalLevelValue')
        if isinstance(mv, dict) and mv:
            mv_count += 1
            if len(mv_examples) < 6:
                mv_examples.append({'title': s['title'], 'type': sh.get('type'), 'diff': sh.get('difficulty'),
                                    'base_level': sh.get('level'), 'base_internal': sh.get('internalLevelValue'),
                                    'version': sh.get('version'), 'multiver': mv})
        so = sh.get('serverOverrides')
        if so:
            so_count += 1
            if len(so_examples) < 4:
                so_examples.append({'title': s['title'], 'diff': sh.get('difficulty'), 'serverOverrides': so})

print('sheets total:', sum(len(s['sheets']) for s in dx['songs']))
print('sheets with multiverInternalLevelValue:', mv_count)
print('sheets with serverOverrides:', so_count)

print('\n=== multiver examples (ensure_ascii) ===')
for e in mv_examples[:3]:
    print(json.dumps(e, ensure_ascii=True))

print('\n=== serverOverrides examples ===')
for e in so_examples[:3]:
    print(json.dumps(e, ensure_ascii=True))

# check whether any sheet has per-version display level (not just internal)
# look at keys present in sheets
allkeys = collections.Counter()
for s in dx['songs']:
    for sh in s['sheets']:
        for k in sh: allkeys[k]+=1
print('\nsheet keys:', dict(allkeys))
