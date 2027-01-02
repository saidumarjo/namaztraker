import json, os, re, time, urllib.request, urllib.parse
os.makedirs('w', exist_ok=True)
UA = {'User-Agent': 'namozkhon-ovoz/1.0 (prayer app; looks for zikr recordings; github.com/saidumarjo/namaztraker)'}
def get(u):
    for n in range(6):
        try: return urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=90).read()
        except Exception as e: print('wait', repr(e)[:90], flush=True); time.sleep(15 * (n + 1))
def api(**k): return json.loads(get('https://commons.wikimedia.org/w/api.php?' + urllib.parse.urlencode(dict(action='query', format='json', **k))))
S = {}; c = {}
while True:
    j = api(list='allimages', aisort='timestamp', aiuser='QanawatAlHuda', ailimit=500, aiprop='url|size|mime', **c)
    for i in j['query']['allimages']: S[i['name']] = i
    c = j.get('continue')
    if not c: break
    time.sleep(3)
print('files of QanawatAlHuda', len(S)); json.dump(S, open('w/list.json', 'w'), ensure_ascii=False)
j = api(titles='File:حصن المسلم — الله أكبر — 35.ogg|User:QanawatAlHuda|User talk:QanawatAlHuda', prop='revisions|categories', rvprop='content|timestamp', rvslots='main')
for p in j['query']['pages'].values(): print('=====', p['title']); print(p.get('revisions', [{}])[0].get('slots', {}).get('main', {}).get('*', 'no page')[:4000])
W = ['أستغفر', 'سبحان', 'الحمد', 'أكبر', 'إله إلا', 'حول ولا', 'صل على', 'صلِّ']
for n, i in S.items(): print('FILE', n, '|', round(i.get('duration') or 0, 2), '|', i['size'])
