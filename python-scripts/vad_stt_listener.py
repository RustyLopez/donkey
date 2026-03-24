import sys
import json
import numpy as np
import sounddevice as sd
from faster_whisper import WhisperModel
from silero_vad import load_silero_vad, VADIterator

print("Loading models...", file=sys.stderr)
vad_model = load_silero_vad()
vad_iterator = VADIterator(vad_model, threshold=0.5, min_silence_duration_ms=700)
whisper = WhisperModel("small", device="cpu", compute_type="int8")

SAMPLERATE = 16000
CHUNK = 512
buffer = []
speaking = False  # controlled by Java via stdin

def callback(indata, frames, time, status):
    global buffer
    audio = indata[:, 0].astype(np.float32)
    speech = vad_iterator(audio, SAMPLERATE)

    if speech is not None:
        if 'start' in speech:
            buffer = [audio.copy()]
            print(json.dumps({"type": "speech_start"}), flush=True)
        elif 'end' in speech and buffer:
            buffer.append(audio.copy())
            full = np.concatenate(buffer)
            segments, _ = whisper.transcribe(full, beam_size=5, language="en")
            text = "".join(s.text for s in segments).strip()
            if text:
                print(json.dumps({"type": "utterance", "text": text}), flush=True)
            buffer = []
            vad_iterator.reset_states()

with sd.InputStream(samplerate=SAMPLERATE, channels=1, dtype='float32', blocksize=CHUNK, callback=callback):
    print("VAD+STT ready", file=sys.stderr)
    while True:
        cmd = sys.stdin.readline().strip()
        if cmd == "SET_SPEAKING:true":
            speaking = True
        elif cmd == "SET_SPEAKING:false":
            speaking = False