import os, re, json, sys, time, urllib.request, urllib.parse, traceback, numpy as np, soundfile as sf, torch
os.makedirs('w/ref', exist_ok=True)
UA = {'User-Agent': 'namozkhon-ovoz/1.0 (prayer app; zikr recordings)'}
get = lambda u: urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=60).read()
# 1. recordings of people with a free licence
seen = {}
def page(**k):
    for n in range(4):
        try: return json.loads(get('https://commons.wikimedia.org/w/api.php?' + urllib.parse.urlencode(dict(action='query', format='json', **k))))
        except Exception as e: print('wait', repr(e)[:80]); time.sleep(20 * (n + 1))
    return {}
c = {}
for n in range(12):
    j = page(list='allimages', aisort='timestamp', aiuser='ArabicAudios', ailimit=500, aiprop='url|size', **c)
    for i in j.get('query', {}).get('allimages', []): seen[i['name']] = i
    c = j.get('continue')
    if not c: break
    time.sleep(3)
for q0 in ['أستغفر الله', 'سبحان الله', 'الله أكبر', 'لا إله إلا الله', 'لا حول ولا قوة إلا بالله', 'اللهم صل على محمد', 'تسبيح', 'takbir', 'istighfar', 'subhanallah', 'astaghfirullah']:
    for p in page(generator='search', gsrsearch=q0 + ' filetype:audio', gsrnamespace=6, gsrlimit=20, prop='imageinfo', iiprop='size|extmetadata|user').get('query', {}).get('pages', {}).values():
        i = p['imageinfo'][0]; print('COMMONS', q0, '|', p['title'], '|', i.get('duration'), '|', i.get('extmetadata', {}).get('LicenseShortName', {}).get('value'), '|', i['user'])
    time.sleep(4)
print('ArabicAudios', len(seen)); print('ALL', ' ; '.join(seen)[:60000])
# 2. Arabic Speech Corpus: an Arab speaker in a studio, CC BY 4.0
refs = []
try:
    from remotezip import RemoteZip
    B = dict(zip("'|>&<}AbptvjHxd*rzs$SDTZEg_fqklmnhwYyFNKaui~o`{", 'ءآأؤإئابةتثجحخدذرزسشصضطظعغـفقكلمنهوىيًٌٍَُِّْٰٱ'))
    with RemoteZip('https://en.arabicspeechcorpus.com/arabic-speech-corpus.zip', headers=UA) as z:
        names = z.namelist(); print(len(names), names[:5])
        t = [n for n in names if n.endswith('orthographic-transcript.txt') and '__MACOSX' not in n]; print(t)
        L = []
        for n in t:
            for l in z.read(n).decode('utf8', 'ignore').splitlines():
                m = re.findall('"([^"]*)"', l)
                if len(m) == 2: L.append((n.rsplit('/', 1)[0], m[0], ''.join(B.get(c, c) for c in m[1])))
        print(len(L), L[:3])
        rel = [x for x in L if 'الله' in re.sub('[ً-ْٰ]', '', x[2]) or 'ٱلل' in x[2]]
        print('with the name of Allah:', len(rel))
        for x in rel[:40]: print('   ', x)
        good = [x for x in L if 45 < len(re.sub('[ً-ْٰ]', '', x[2])) < 75][:400]
        import random; random.seed(3)
        pick = [x for x in L if x[1] in ('ARA NORM  0427.wav', 'ARA NORM  0222.wav', 'ARA NORM  0620.wav', 'ARA NORM  1094.wav')]
        for d, f, tx in pick:
            w = [n for n in names if n.endswith('/wav/' + f) and n.startswith(d)]
            if not w: continue
            open('w/ref/asc_' + f, 'wb').write(z.read(w[0])); a, sr = sf.read('w/ref/asc_' + f)
            print('REF', f, round(len(a) / sr, 2), sr, tx)
            if 3.5 < len(a) / sr < 11: refs.append(('asc' + f[9:13].strip() if f.startswith('ARA') else 'asc', 'w/ref/asc_' + f, tx))
except Exception:
    traceback.print_exc()
# 3. SILMA TTS (weights Apache 2.0)
from silma_tts.api import SilmaTTS
import silma_tts.api as q
d = os.path.dirname(q.__file__) + '/infer/ref_audio_samples/'; print(os.listdir(d))
V = [('sil', d + 'ar.ref.24k.wav', 'ويدقق النظر في القرآن الكريم وسائر الكتب السماوية ويتبع مسالك الرسل العظام عليهم الصلاة والسلام.')]
if refs: V += [(f'asc{i}', p, t) for i, (_, p, t) in enumerate(refs[:2])]
T = {
 'ast': 'أَسْتَغْفِرُ اللَّهْ', 'sub': 'سُبْحَانَ اللَّهْ', 'alh': 'الْحَمْدُ لِلَّهْ', 'akb': 'اللَّهُ أَكْبَرْ', 'lil': 'لَا إِلَهَ إِلَّا اللَّهْ',
 'sal': 'اللَّهُمَّ صَلِّ عَلَى مُحَمَّدْ', 'sbh': 'سُبْحَانَ اللَّهِ وَبِحَمْدِهْ', 'hav': 'لَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهْ', 'as2': 'أَسْتَغْفِرُ اللَّهَ وَأَتُوبُ إِلَيْهْ',
}
m = SilmaTTS(); t0 = time.time()
for n, p, tx in V:
    for k, v in T.items():
        for s in range(3):
            try:
                # three times in one breath group: short texts alone come out hurried
                wav, sr, _ = m.infer(ref_file=p, ref_text=tx, gen_text='، '.join([v] * 3) + '.', file_wave=f'w/{n}_{k}_{s}.wav', seed=11 + s, speed=.85)
            except Exception as e:
                print('FAIL', n, k, s, repr(e)[:200])
    print(n, 'done', round(time.time() - t0), flush=True)
# 4. what is heard
from faster_whisper import WhisperModel
import glob
w = WhisperModel('medium', device='cpu', compute_type='int8'); O = {}
for f in sorted(glob.glob('w/*.wav')):
    s, _ = w.transcribe(f, language='ar', beam_size=5, word_timestamps=True, condition_on_previous_text=False)
    s = list(s); ws = [(x.word, round(x.start, 2), round(x.end, 2), round(x.probability, 2)) for g in s for x in (g.words or [])]
    O[os.path.basename(f)] = ws
    print(f, round(sf.info(f).duration, 2), '|', ''.join(x[0] for x in ws), '|', round(float(np.mean([x[3] for x in ws] or [0])), 2), flush=True)
json.dump(O, open('w/words.json', 'w'), ensure_ascii=False)
