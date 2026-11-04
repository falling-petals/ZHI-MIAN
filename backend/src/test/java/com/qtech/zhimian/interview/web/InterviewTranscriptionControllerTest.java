package com.qtech.zhimian.interview.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qtech.zhimian.auth.security.CurrentUser;
import com.qtech.zhimian.interview.service.InterviewTranscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class InterviewTranscriptionControllerTest {

    @Test
    void passesAuthenticatedUserAndReturnsTranscriptPayload() {
        InterviewTranscriptionService service = mock(InterviewTranscriptionService.class);
        MockMultipartFile file = new MockMultipartFile("file", "answer.wav", "audio/wav", new byte[] {1, 2, 3});
        when(service.transcribe(7L, 12L, file)).thenReturn("transcribed answer");
        InterviewTranscriptionController controller = new InterviewTranscriptionController(service);

        var response = controller.transcribe(new CurrentUser(7L, "alice"), 12L, file);

        assertThat(response.code()).isEqualTo("SUCCESS");
        assertThat(response.data().text()).isEqualTo("transcribed answer");
        verify(service).transcribe(7L, 12L, file);
    }
}
