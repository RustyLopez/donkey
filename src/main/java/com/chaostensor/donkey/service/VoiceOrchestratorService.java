package com.chaostensor.donkey.service;


import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Map;

@Service
public class VoiceOrchestratorService {

    /**
     * TODO is there a java native silero_vad ?
     */
    private final Process vadProcess;
    private final AudioPlaybackService player;
    private final WebClient rest = new WebClient();
    private volatile State state = State.IDLE;
    private byte[] currentTtsAudio;   // for resume
    private int playbackOffset = 0;
    private String lastLlmResponse;   // fallback

    enum State { IDLE, LISTENING, PROCESSING, SPEAKING, INTERRUPTED }

    @PostConstruct
    public void start() throws Exception {
        String script = appConfig.getPythonScripts() + "/vad_stt_listener.py";
        vadProcess = new ProcessBuilder("python", script).start();

        // Thread to read VAD+STT events
        new Thread(() -> {
            try (var reader = new BufferedReader(new InputStreamReader(vadProcess.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    var event = objectMapper.readValue(line, Map.class);
                    handleEvent(event);
                }
            } catch (Exception e) {}
        }).start();
    }

    private void handleEvent(Map<String, Object> event) {
        String type = (String) event.get("type");
        if ("utterance".equals(type) && state != State.SPEAKING) {
            processUtterance((String) event.get("text"));
        } else if ("speech_start".equals(type) && state == State.SPEAKING) {
            interruptPlayback();
        }
    }

    private void processUtterance(String text) {
        if (state == State.INTERRUPTED) {
            // Check affirmative
            if (text.toLowerCase().contains("yes") || text.toLowerCase().contains("continue")) {
                resumePlayback();
                return;
            } else {
                state = State.IDLE;
            }
        }
        state = State.PROCESSING;
        String llmReply = callLlm(text);
        lastLlmResponse = llmReply;
        currentTtsAudio = generateTtsRaw(llmReply);  // full PCM bytes
        playbackOffset = 0;
        state = State.SPEAKING;
        player.playRawPcm(currentTtsAudio, offset -> playbackOffset = offset); // callback for resume position
    }

    private void interruptPlayback() {
        player.stop();
        state = State.INTERRUPTED;
        byte[] questionAudio = generateTtsRaw("Would you like me to continue?");
        player.playRawPcm(questionAudio, null);
    }

    private void resumePlayback() {
        player.playRawPcm(currentTtsAudio, offset -> playbackOffset = offset, playbackOffset);
        state = State.SPEAKING;
    }

    private String callLlm(String prompt) {
        // Ollama REST call (simple)
        var req = Map.of("model", appConfig.getOllamaModel(), "prompt", prompt, "stream", false);
        // TODO it assumes i'm running the llm here . Perhaps ollama runs here by default
        // but , there's a spring ajva librray for ollama.
        // SO maybe, we can run ollama locally, and simplyh
        // point it at the llm model you want to run.
        // NOTE that we may need to assert that our jmx settings allow
        // for enough ram to run the model, or at least close or
        // have you ack that the model will be heavily paging to the disk.
        // probalby want a hard limit for now. Just use nodels youc an fit in memory,
        // and in this case heap.
        var resp = rest.postForObject("http://localhost:11434/api/generate", req, Map.class);
        return (String) resp.get("response");
    }

    private byte[] generateTtsRaw(String text) {
        try {
            var pb = new ProcessBuilder(
                    // TODO: same question here is there a native piper?
                    appConfig.getPythonScripts() + "/tts_piper.py",
                    text,
                    appConfig.getPiperBin(),
                    appConfig.getPiperModel()
            );
            var p = pb.start();
            return p.getInputStream().readAllBytes();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    @PreDestroy
    public void stop() { vadProcess.destroy(); }
}