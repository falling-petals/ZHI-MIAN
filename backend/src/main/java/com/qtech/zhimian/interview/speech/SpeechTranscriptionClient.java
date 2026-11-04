package com.qtech.zhimian.interview.speech;

import java.nio.file.Path;

public interface SpeechTranscriptionClient {
    String transcribe(Path wavFile);
}
