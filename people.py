# recordings of Arab speakers with a free licence: Wikimedia Commons, Common Voice (CC0)
import json, os, re, time, csv, io, urllib.request, urllib.parse
os.makedirs('w', exist_ok=True)
UA = {'User-Agent': 'namozkhon-ovoz/1.0 (prayer app; zikr recordings; github.com/saidumarjo/namaztraker)'}
def get(u, n=5):
    for i in range(n):
        try: return urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=180).read()
        except Exception as e: print('wait', u[:90], repr(e)[:90], flush=True); time.sleep(12 * (i + 1))
for n, t in [('ast', 'File:Ar-أستغفر الله.ogg'), ('alh', 'File:Ar-الحمد لله.ogg'), ('akb', 'File:Ar-eg-الله أكبر.oga')]:
    j = json.loads(get('https://commons.wikimedia.org/w/api.php?' + urllib.parse.urlencode(dict(action='query', format='json', titles=t, prop='imageinfo|revisions', iiprop='url|user|size', rvprop='content', rvslots='main'))))
    p = list(j['query']['pages'].values())[0]; i = p['imageinfo'][0]; print('PAGE', t, i['user'], i.get('duration'), p['revisions'][0]['slots']['main']['*'][:700].replace('\n', ' '))
    open(f'w/com_{n}.' + t.rsplit('.', 1)[1], 'wb').write(get(i['url'])); time.sleep(5)
st = lambda s: re.sub('\s+', ' ', re.sub('[^ء-ي ]', '', re.sub('[ً-ْٰـ]', '', s).replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا'))).strip()
W = {'ast': ['استغفر الله', 'استغفر الله العظيم'], 'sub': ['سبحان الله'], 'alh': ['الحمد لله', 'الحمدلله'], 'akb': ['الله اكبر'], 'lil': ['لا اله الا الله'], 'sal': ['اللهم صل علي محمد', 'اللهم صل على محمد'], 'sbh': ['سبحان الله وبحمده'], 'hav': ['لا حول ولا قوة الا بالله'], 'as2': ['استغفر الله واتوب اليه']}
for repo in ['fsicoli/common_voice_22_0', 'fsicoli/common_voice_21_0', 'fsicoli/common_voice_19_0', 'fsicoli/common_voice_17_0']:
    try:
        tr = json.loads(get(f'https://huggingface.co/api/datasets/{repo}/tree/main/transcript/ar', 2)); print(repo, [(x['path'], x['size']) for x in tr]); 
        au = json.loads(get(f'https://huggingface.co/api/datasets/{repo}/tree/main/audio/ar?recursive=1', 2)); print([(x['path'], x.get('size')) for x in au][:30])
        rows = []
        for x in tr:
            if x['path'].split('/')[-1] in ('validated.tsv', 'other.tsv', 'train.tsv', 'dev.tsv', 'test.tsv'):
                d = get(f'https://huggingface.co/datasets/{repo}/resolve/main/{x["path"]}').decode('utf8'); r = list(csv.DictReader(io.StringIO(d), delimiter='\t', quoting=csv.QUOTE_NONE)); print(x['path'], len(r)); rows += [(x['path'].split('/')[-1], y) for y in r]
        for k, v in W.items():
            h = [(a, y) for a, y in rows if st(y['sentence']) in v]; print('CV', repo[-4:], k, len(h), [(a, y['path'], y.get('gender'), y.get('up_votes')) for a, y in h][:12])
        near = [y['sentence'] for a, y in rows if any(k in st(y['sentence']) for k in ('استغفر الله', 'سبحان الله', 'لا حول ولا', 'اله الا الله'))]; print('NEAR', len(near), sorted(set(near), key=len)[:60])
        break
    except Exception as e: print(repo, repr(e)[:200])
