import numpy as np, glob, os, sys, subprocess
SR = 48000
def rd(f): return np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-i', f, '-ac', '1', '-ar', str(SR), '-f', 'f32le', '-'], capture_output=True).stdout, np.float32).astype(float), SR
def wr(f, a): subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'f32le', '-ar', str(SR), '-ac', '1', '-i', '-', '-c:a', 'pcm_s16le', f], input=a.astype(np.float32).tobytes())
# every repetition in a file: the quietest places near a third and two thirds
def env(a, sr, w=.01):
    n = int(sr * w); k = len(a) // n; return np.sqrt((a[:k * n].reshape(k, n) ** 2).mean(1) + 1e-12)
def cut(f):
    a, sr = rd(f); e = 20 * np.log10(env(a, sr)); mx = np.percentile(e, 95); th = mx - 32
    on = np.where(e > th)[0]; s, z = on[0], on[-1] + 1; L = z - s; sm = np.convolve(e, np.ones(5) / 5, 'same'); q = [s]
    for p in (1 / 3, 2 / 3):
        c = int(s + L * p); r = max(8, int(L * .09)); q.append(c - r + int(np.argmin(sm[c - r:c + r])))
    q.append(z); return a, sr, e, mx, q
if __name__ == '__main__':
    for f in sorted(glob.glob(sys.argv[1])):
        a, sr, e, mx, q = cut(f); print(os.path.basename(f), sr, 'peak %.2f' % np.abs(a).max(), [round(x / 100, 2) for x in q], 'valleys', [round(float(e[x - 1:x + 2].min() - mx)) for x in q[1:3]])
    if len(sys.argv) > 2:
        os.makedirs(sys.argv[2], exist_ok=True)
        for f in sorted(glob.glob(sys.argv[1])):
            a, sr, e, mx, q = cut(f)
            for i in range(3):
                x = a[int(q[i] * sr / 100):int(q[i + 1] * sr / 100)]; d = 20 * np.log10(env(x, sr, .005)); o = np.where(d > mx - 46)[0]
                if not len(o): continue
                s, z = max(0, (o[0] - 4) * sr // 200), min(len(x), (o[-1] + 10) * sr // 200); y = x[s:z].copy(); n = int(.012 * sr); m = int(.045 * sr)
                y[:n] *= np.linspace(0, 1, n); y[-m:] *= np.linspace(1, 0, m) ** 1.5
                wr(f'{sys.argv[2]}/{os.path.basename(f)[:-4]}_{i + 1}.wav', y / max(1e-6, np.abs(y).max()) * .9)
