package com.qtech.zhimian.interview.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.interview.entity.InterviewSession;
import com.qtech.zhimian.interview.mapper.InterviewSessionMapper;
import com.qtech.zhimian.interview.speech.SpeechTranscriptionClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
class InterviewTranscriptionServiceTest {

    @Mock private InterviewSessionMapper sessionMapper;
    @Mock private SpeechTranscriptionClient transcriptionClient;

    private InterviewTranscriptionService service;

    @BeforeEach
    void setUp() {
        service = new InterviewTranscriptionService(sessionMapper, transcriptionClient);
    }

    @Test
    void transcribesOwnedInProgressInterviewAndDeletesTemporaryFile() {
        given(sessionMapper.selectById(8L)).willReturn(session(1L, "IN_PROGRESS"));
        AtomicReference<Path> receivedPath = new AtomicReference<>();
        given(transcriptionClient.transcribe(any())).willAnswer(invocation -> {
            Path path = invocation.getArgument(0);
            receivedPath.set(path);
            assertThat(Files.exists(path)).isTrue();
            assertThat(Files.readAllBytes(path)).isEqualTo(validWavBytes());
            return "transcribed answer";
        });

        String result = service.transcribe(1L, 8L, validWav());

        assertThat(result).isEqualTo("transcribed answer");
        assertThat(receivedPath.get()).isNotNull();
        assertThat(Files.exists(receivedPath.get())).isFalse();
    }

    @Test
    void rejectsMissingOrUnownedInterviewBeforeReadingAudio() {
        given(sessionMapper.selectById(8L)).willReturn(null);

        assertBusinessCode(() -> service.transcribe(1L, 8L, null), "INTERVIEW_NOT_FOUND");

        given(sessionMapper.selectById(9L)).willReturn(session(2L, "IN_PROGRESS"));
        assertBusinessCode(() -> service.transcribe(1L, 9L, null), "INTERVIEW_NOT_FOUND");
        verify(transcriptionClient, never()).transcribe(any());
    }

    @Test
    void rejectsCompletedInterviewBeforeReadingAudio() {
        given(sessionMapper.selectById(8L)).willReturn(session(1L, "COMPLETED"));

        assertBusinessCode(() -> service.transcribe(1L, 8L, null), "INTERVIEW_COMPLETED");
        verify(transcriptionClient, never()).transcribe(any());
    }

    @Test
    void rejectsEmptyShortWrongTypeMalformedAndOversizedAudio() {
        given(sessionMapper.selectById(8L)).willReturn(session(1L, "IN_PROGRESS"));

        assertInvalid(null);
        assertInvalid(new MockMultipartFile("file", "empty.wav", "audio/wav", new byte[0]));
        assertInvalid(new MockMultipartFile("file", "short.wav", "audio/wav", new byte[100]));
        assertInvalid(new MockMultipartFile("file", "answer.wav", "audio/mpeg", validWavBytes()));
        assertInvalid(new MockMultipartFile("file", "answer.wav", "audio/wav",
                new byte[(int) InterviewTranscriptionService.MIN_AUDIO_BYTES]));
        assertInvalid(new MockMultipartFile("file", "answer.wav", "audio/wav",
                new byte[(int) InterviewTranscriptionService.MAX_AUDIO_BYTES + 1]));

        verify(transcriptionClient, never()).transcribe(any());
    }

    @Test
    void mapsClientFailureAndStillDeletesTemporaryFile() {
        given(sessionMapper.selectById(8L)).willReturn(session(1L, "IN_PROGRESS"));
        AtomicReference<Path> receivedPath = new AtomicReference<>();
        given(transcriptionClient.transcribe(any())).willAnswer(invocation -> {
            receivedPath.set(invocation.getArgument(0));
            throw new IllegalStateException("provider failed");
        });

        assertBusinessCode(() -> service.transcribe(1L, 8L, validWav()), "SPEECH_TRANSCRIPTION_FAILED");
        assertThat(receivedPath.get()).isNotNull();
        assertThat(Files.exists(receivedPath.get())).isFalse();
    }

    private void assertInvalid(MultipartFile file) {
        assertBusinessCode(() -> service.transcribe(1L, 8L, file), "SPEECH_AUDIO_INVALID");
    }

    private void assertBusinessCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable, String code) {
        assertThatThrownBy(callable)
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getCode()).isEqualTo(code));
    }

    private InterviewSession session(Long userId, String status) {
        InterviewSession session = new InterviewSession();
        session.setId(8L);
        session.setUserId(userId);
        session.setStatus(status);
        return session;
    }

    private MockMultipartFile validWav() {
        return new MockMultipartFile("file", "answer.wav", "audio/wav", validWavBytes());
    }

    private byte[] validWavBytes() {
        byte[] bytes = new byte[(int) InterviewTranscriptionService.MIN_AUDIO_BYTES];
        putAscii(bytes, 0, "RIFF");
        putAscii(bytes, 8, "WAVE");
        putAscii(bytes, 12, "fmt ");
        putAscii(bytes, 36, "data");
        return bytes;
    }

    private void putAscii(byte[] target, int offset, String value) {
        byte[] source = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(source, 0, target, offset, source.length);
    }
}
