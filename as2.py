import os, sys, runpy
T = ['أَسْتَغْفِرُاللَّهَ وَأَتُوبُ إِلَيْهْ', 'أَسْتَغْفِرُ ٱللَّهَ وَأَتُوبُ إِلَيْهْ', 'أَسْتَغْفِرُ للَّهَ وَأَتُوبُ إِلَيْهْ']
from remotezip import RemoteZip
os.makedirs('w', exist_ok=True)
with RemoteZip('https://en.arabicspeechcorpus.com/arabic-speech-corpus.zip') as z: open('r.wav', 'wb').write(z.read('arabic-speech-corpus/wav/ARA NORM  0427.wav'))
from silma_tts.api import SilmaTTS
m = SilmaTTS()
for s in range(2):
    for i, t in enumerate(T): m.infer(ref_file='r.wav', ref_text='وَبَدَأَ يَجْذِبُ اهْتِمَامَ الْأَكَادِيميِّينَ، وَالْمُتَخَصِّصِينَ فِي الطِّبِّ', gen_text='، '.join([t] * 3) + '.', file_wave=f'w/asc0427_as2_{i}{s}.wav', seed=21 + s, speed=.85)
