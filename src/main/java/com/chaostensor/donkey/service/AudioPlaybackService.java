package com.chaostensor.donkey.service;

import org.springframework.stereotype.Service;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.util.function.IntConsumer;

@Service
public class AudioPlaybackService {
    private SourceDataLine line;
    private volatile boolean playing = false;
    private volatile boolean interrupted = false;

    public void playRawPcm(byte[] pcm, IntConsumer offsetCallback, int startOffset) {
        interrupted = false;
        new Thread(() -> {
            try {
                AudioFormat format = new AudioFormat(22050, 16, 1, true, false); // Piper default
                line = AudioSystem.getSourceDataLine(format);
                line.open(format);
                line.start();
                playing = true;
                int offset = startOffset;
                while (offset < pcm.length && !interrupted) {
                    int len = Math.min(4096, pcm.length - offset);
                    line.write(pcm, offset, len);
                    offset += len;
                    if (offsetCallback != null) offsetCallback.accept(offset);
                }
            } catch (Exception e) {}
            playing = false;
        }).start();
    }

    public void stop() {
        interrupted = true;
        if (line != null) line.stop();
    }
}