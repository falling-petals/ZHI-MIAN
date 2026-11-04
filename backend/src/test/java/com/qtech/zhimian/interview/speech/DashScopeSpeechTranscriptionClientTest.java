package com.qtech.zhimian.interview.speech;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.common.exception.BusinessException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DashScopeSpeechTranscriptionClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void extractsOnlyFinalNonBlankSentences() {
        DashScopeSpeechTranscriptionClient client = client("api-key", "paraformer-realtime-v2");
        String payload = """
                {"sentences":[
                  {"text":"partial"},
                  {"text":" first sentence ","sentence_end":true},
                  {"text":"second sentence","end_time":1200},
                  {"text":"   ","sentence_end":true}
                ]}
                """;

        assertThat(client.extractFinalText(payload)).isEqualTo("first sentencesecond sentence");
    }

    @Test
    void rejectsMalformedOrNonFinalProviderOutput() {
        DashScopeSpeechTranscriptionClient client = client("api-key", "paraformer-realtime-v2");

        assertBusinessCode(() -> client.extractFinalText("not-json"), "SPEECH_TRANSCRIPTION_FAILED");
        assertBusinessCode(() -> client.extractFinalText("{\"sentences\":[{\"text\":\"partial\"}]}"),
                "SPEECH_TRANSCRIPTION_FAILED");
    }

    @Test
    void reportsUnavailableWhenApiKeyOrModelIsMissing() {
        assertBusinessCode(() -> client(" ", "paraformer-realtime-v2").transcribe(Path.of("answer.wav")),
                "SPEECH_UNAVAILABLE");
        assertBusinessCode(() -> client("api-key", " ").transcribe(Path.of("answer.wav")),
                "SPEECH_UNAVAILABLE");
    }

    private DashScopeSpeechTranscriptionClient client(String apiKey, String model) {
        return new DashScopeSpeechTranscriptionClient(objectMapper, apiKey, model);
    }

    private void assertBusinessCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable, String code) {
        assertThatThrownBy(callable)
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo(code));
    }
}
