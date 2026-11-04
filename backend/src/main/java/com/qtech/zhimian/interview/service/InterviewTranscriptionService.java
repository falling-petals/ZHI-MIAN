package com.qtech.zhimian.interview.service;

import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.interview.entity.InterviewSession;
import com.qtech.zhimian.interview.mapper.InterviewSessionMapper;
import com.qtech.zhimian.interview.speech.SpeechTranscriptionClient;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class InterviewTranscriptionService {
    static final long MAX_AUDIO_BYTES = 8L * 1024 * 1024;
    static final long MIN_AUDIO_BYTES = 44L + 16_000L * 2L;
    private static final Set<String> WAV_CONTENT_TYPES = Set.of("audio/wav", "audio/x-wav", "audio/wave");

    private final InterviewSessionMapper sessionMapper;
    private final SpeechTranscriptionClient transcriptionClient;

    public InterviewTranscriptionService(InterviewSessionMapper sessionMapper,
            SpeechTranscriptionClient transcriptionClient) {
        this.sessionMapper = sessionMapper;
        this.transcriptionClient = transcriptionClient;
    }

    public String transcribe(Long userId, Long interviewId, MultipartFile file) {
        InterviewSession session = sessionMapper.selectById(interviewId);
        if (session == null || !userId.equals(session.getUserId())) {
            throw new BusinessException("INTERVIEW_NOT_FOUND", "面试不存在");
        }
        if (!"IN_PROGRESS".equals(session.getStatus())) {
            throw new BusinessException("INTERVIEW_COMPLETED", "面试已经结束，不能继续作答");
        }
        validateAudio(file);

        Path temporaryFile = null;
        try {
            temporaryFile = Files.createTempFile("zhimian-speech-", ".wav");
            file.transferTo(temporaryFile);
            return transcriptionClient.transcribe(temporaryFile);
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException("SPEECH_TRANSCRIPTION_FAILED", "语音转写失败，请稍后重试");
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException ignored) {
                    temporaryFile.toFile().deleteOnExit();
                }
            }
        }
    }

    private void validateAudio(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() < MIN_AUDIO_BYTES
                || file.getSize() > MAX_AUDIO_BYTES) {
            throw invalidAudio();
        }
        String contentType = file.getContentType();
        if (contentType == null || !WAV_CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw invalidAudio();
        }
        try (InputStream input = file.getInputStream()) {
            byte[] header = input.readNBytes(44);
            if (header.length < 44
                    || !ascii(header, 0, 4).equals("RIFF")
                    || !ascii(header, 8, 4).equals("WAVE")
                    || !ascii(header, 12, 4).equals("fmt ")
                    || !ascii(header, 36, 4).equals("data")) {
                throw invalidAudio();
            }
        } catch (IOException exception) {
            throw invalidAudio();
        }
    }

    private String ascii(byte[] bytes, int offset, int length) {
        return new String(bytes, offset, length, StandardCharsets.US_ASCII);
    }

    private BusinessException invalidAudio() {
        return new BusinessException("SPEECH_AUDIO_INVALID", "录音无效或时间过短，请重新录制");
    }
}
