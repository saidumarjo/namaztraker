# one zikr (argv 1) in three Arabic voices, three tries each
import os, re, sys, time, numpy as np, soundfile as sf, torch, urllib.request
K = sys.argv[1]; os.makedirs('w', exist_ok=True)
T = {
 'ast': 'أَسْتَغْفِرُ اللَّهْ', 'sub': 'سُبْحَانَ اللَّهْ', 'alh': 'الْحَمْدُ لِلَّهْ', 'akb': 'اللَّهُ أَكْبَرْ', 'lil': 'لَا إِلَهَ إِلَّا اللَّهْ',
 'sal': 'اللَّهُمَّ صَلِّ عَلَى مُحَمَّدْ', 'sbh': 'سُبْحَانَ اللَّهِ وَبِحَمْدِهْ', 'hav': 'لَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهْ', 'as2': 'أَسْتَغْفِرُ اللَّهَ وَأَتُوبُ إِلَيْهْ',
}
from remotezip import RemoteZip
R = {'0222': 'مُنْذُ ارْتَفَعَتْ قُبَّتُهُ الْوَاسِعَةُ وَفُسَيْفِسَاؤَهُ الذَّهَبِيَّةُ فَوْقَ اسْطَنْبُول فِي الْقَرْنِ السَّادِس', '0427': 'وَبَدَأَ يَجْذِبُ اهْتِمَامَ الْأَكَادِيميِّينَ، وَالْمُتَخَصِّصِينَ فِي الطِّبِّ'}
with RemoteZip('https://en.arabicspeechcorpus.com/arabic-speech-corpus.zip') as z:
    for n in R: open(f'asc{n}.wav', 'wb').write(z.read(f'arabic-speech-corpus/wav/ARA NORM  {n}.wav'))
from silma_tts.api import SilmaTTS
import silma_tts.api as q
V = [('sil', os.path.dirname(q.__file__) + '/infer/ref_audio_samples/ar.ref.24k.wav', 'ويدقق النظر في القرآن الكريم وسائر الكتب السماوية ويتبع مسالك الرسل العظام عليهم الصلاة والسلام.')] + [('asc' + n, f'asc{n}.wav', R[n]) for n in R]
if K == 'ast':
    for n, p, _ in V: sf.write(f'w/ref_{n}.wav', *sf.read(p))
m = SilmaTTS(); t0 = time.time()
for s in range(3):
    for n, p, tx in V:
        m.infer(ref_file=p, ref_text=tx, gen_text='، '.join([T[K]] * 3) + '.', file_wave=f'w/{n}_{K}_{s}.wav', seed=11 + s, speed=.85)
        print(n, s, round(time.time() - t0), flush=True)
