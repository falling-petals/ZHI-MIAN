package com.qtech.zhimian.interview.speech;

import com.alibaba.dashscope.audio.asr.recognition.Recognition;
import com.alibaba.dashscope.audio.asr.recognition.RecognitionParam;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class DashScopeSpeechTranscriptionClient implements SpeechTranscriptionClient {
    private static final Logger log = LoggerFactory.getLogger(DashScopeSpeechTranscriptionClient.class);

    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;

    public DashScopeSpeechTranscriptionClient(ObjectMapper objectMapper,
            @Value("${spring.ai.dashscope.api-key:}") String apiKey,
            @Value("${zhimian.speech.model:paraformer-realtime-v2}") String model) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public String transcribe(Path wavFile) {
        if (apiKey == null || apiKey.isBlank() || model == null || model.isBlank()) {
            throw new BusinessException("SPEECH_UNAVAILABLE", "语音转写暂不可用");
        }

        Recognition recognizer = new Recognition();
        try {
            RecognitionParam param = RecognitionParam.builder()
                    .apiKey(apiKey)
                    .model(model)
                    .format("wav")
                    .sampleRate(16000)
                    .parameter("language_hints", new String[] {"zh", "en"})
                    .build();
            return extractFinalText(recognizer.call(param, wavFile.toFile()));
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            log.warn("DashScope speech transcription failed: {}", exception.getClass().getSimpleName());
            throw new BusinessException("SPEECH_TRANSCRIPTION_FAILED", "语音转写失败，请稍后重试");
        } finally {
            recognizer.getDuplexApi().close(1000, "completed");
        }
    }

    String extractFinalText(String rawJson) {
        try {
            JsonNode sentences = objectMapper.readTree(rawJson).path("sentences");
            if (!sentences.isArray()) {
                throw transcriptionFailed();
            }
            List<String> text = new ArrayList<>();
            for (JsonNode sentence : sentences) {
                boolean isFinal = sentence.path("sentence_end").asBoolean(false)
                        || sentence.hasNonNull("end_time");
                String value = sentence.path("text").asText("").strip();
                if (isFinal && !value.isEmpty()) {
                    text.add(value);
                }
            }
            String result = String.join("", text).strip();
            if (result.isEmpty()) {
                throw transcriptionFailed();
            }
            return result;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw transcriptionFailed();
        }
    }

    private BusinessException transcriptionFailed() {
        return new BusinessException("SPEECH_TRANSCRIPTION_FAILED", "语音转写失败，请稍后重试");
    }
}
