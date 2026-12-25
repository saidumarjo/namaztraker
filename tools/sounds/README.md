# Background sounds

`app/src/main/assets/snd/*.ogg` are made by `make.py` from noise and small tones: no recordings of anybody are used.
Each one is 47.9 s long and closes on itself without a seam.

    python3 make.py            # writes seven .wav files (numpy, scipy)
    ffmpeg -i boron.wav -af "volume=<to -20 LUFS>dB,alimiter=limit=0.7:level=false:latency=true" -c:a libvorbis -q:a 1 boron.ogg
