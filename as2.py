import os, sys, runpy
T = {'lil_a': 'لَا إِلَاهَ إِلَّا اللَّهْ', 'lil_b': 'لَا إِلَٰهَ إِلَّا اللَّهْ', 'sal_a': 'اللَّاهُمَّ صَلِّ عَلَى مُحَمَّدْ', 'sal_b': 'اللَّٰهُمَّ صَلِّ عَلَى مُحَمَّدْ'}
from remotezip import RemoteZip
os.makedirs('w', exist_ok=True)
with RemoteZip('https://en.arabicspeechcorpus.com/arabic-speech-corpus.zip') as z: open('r.wav', 'wb').write(z.read('arabic-speech-corpus/wav/ARA NORM  0427.wav'))
from silma_tts.api import SilmaTTS
m = SilmaTTS()
for s in range(3):
    for i, t in T.items(): m.infer(ref_file='r.wav', ref_text='وَبَدَأَ يَجْذِبُ اهْتِمَامَ الْأَكَادِيميِّينَ، وَالْمُتَخَصِّصِينَ فِي الطِّبِّ', gen_text='، '.join([t] * 3) + '.', file_wave=f'w/asc0427_{i}{s}.wav', seed=21 + s, speed=.85)
