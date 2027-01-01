import os, json, urllib.request, subprocess, numpy as np, soundfile as sf, torch
os.makedirs('w', exist_ok=True)
T = {
 'ast': ['Астағфирулл+оҳ.', 'Аст+ағфирулл+оҳ.'],
 'sub': ['Субҳоналл+оҳ.', 'Субҳ+оналл+оҳ.'],
 'alh': ['Алҳамдулилл+оҳ.', 'Алҳ+амдулилл+оҳ.'],
 'akb': ['Алл+оҳу +акбар.', 'Алл+оҳу акб+ар.'],
 'lil': ['Л+о ил+оҳа +илла-лл+оҳ.', 'Ло ил+оҳа иллалл+оҳ.'],
 'sal': ['Алл+оҳумма с+алли ал+о Муҳ+аммад.', 'Аллоҳ+умма салл+и ъал+о Муҳамм+ад.'],
 'sb2': ['Субҳоналл+оҳи ва биҳамд+иҳӣ.', 'Субҳоналл+оҳ ва биҳ+амдиҳ.'],
 'as2': ['Астағфирулл+оҳа ва ат+убу ил+айҳ.', 'Астағфирулл+оҳ ва ат+убу ил+айҳ.'],
 'sbh': ['Субҳоналл+оҳи ва биҳ+амдиҳ.', 'Субҳ+оналл+оҳи ва биҳамд+иҳ.'],
 'hav': ['Ло ҳ+авла ва ло қ+уввата +илло билл+оҳ.', 'Ло ҳавл+а ва ло қувват+а илл+о билл+оҳ.'],
}
from omegaconf import OmegaConf
urllib.request.urlretrieve('https://raw.githubusercontent.com/snakers4/silero-models/master/models.yml', 'models.yml')
Y = OmegaConf.load('models.yml')
pk = None
for lang, mods in Y.tts_models.items():
    for name, v in mods.items():
        if 'cis' in name:
            u = v.latest.get('package') if 'latest' in v else None
            print(lang, name, u)
            if name == 'v5_cis_base' and u: pk = u
urllib.request.urlretrieve(pk, 'cis.pt')
m = torch.package.PackageImporter('cis.pt').load_pickle('tts_models', 'model')
m.to(torch.device('cpu'))
print('speakers', [s for s in m.speakers if 'tgk' in s or 'tj' in s] or m.speakers)
for k, v in T.items():
    for i, t in enumerate(v):
        for sp in ['tgk_safarhuja', 'tgk_onaoy']:
            try:
                a = m.apply_tts(text=t, speaker=sp, sample_rate=48000).numpy()
                sf.write(f'w/{k}_{i}_{sp[4:]}.wav', a, 48000)
            except Exception as e:
                print('FAIL', k, i, sp, repr(e)[:200])
from faster_whisper import WhisperModel
w = WhisperModel('medium', device='cpu', compute_type='int8')
import glob
for f in sorted(glob.glob('w/*.wav')):
    a, sr = sf.read(f)
    z = np.interp(np.arange(0, len(a), sr / 16000), np.arange(len(a)), a).astype(np.float32)
    s, _ = w.transcribe(np.concatenate([np.zeros(4800, np.float32), z, np.zeros(8000, np.float32)]), language='ar', beam_size=5)
    s = list(s)
    print(f, round(len(a) / sr, 2), 's |', ' '.join(x.text for x in s), '|', round(float(np.mean([x.avg_logprob for x in s])) if s else -9, 2))
