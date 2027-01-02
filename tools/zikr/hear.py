# what is heard: words (Whisper) and sounds (wav2vec2, IPA)
import glob, json, os, sys, numpy as np, soundfile as sf, torch, librosa
from faster_whisper import WhisperModel
from transformers import AutoModelForCTC, AutoProcessor
w = WhisperModel('medium', device='cpu', compute_type='int8'); I = 'facebook/wav2vec2-lv-60-espeak-cv-ft'
pr = AutoProcessor.from_pretrained(I); mo = AutoModelForCTC.from_pretrained(I).eval(); O = {}
for f in sorted(glob.glob('w/**/*.*', recursive=True)):
    if f.rsplit('.', 1)[1] not in ('wav', 'ogg', 'oga', 'mp3', 'opus'): continue
    a, _ = librosa.load(f, sr=16000, mono=True)
    s, _ = w.transcribe(a, language='ar', beam_size=5, word_timestamps=True, condition_on_previous_text=False); s = list(s)
    ws = [(x.word, round(x.start, 2), round(x.end, 2), round(x.probability, 2)) for g in s for x in (g.words or [])]
    with torch.no_grad(): ids = mo(pr(a, sampling_rate=16000, return_tensors='pt').input_values).logits.argmax(-1)
    O[f] = ws
    print('HEAR', f, round(len(a) / 16000, 2), '|', ''.join(x[0] for x in ws), '|', round(float(np.mean([x[3] for x in ws] or [0])), 2), '|', pr.batch_decode(ids)[0], flush=True)
json.dump(O, open('w/words-' + sys.argv[1] + '.json', 'w'), ensure_ascii=False)
