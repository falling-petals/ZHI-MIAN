package com.qtech.zhimian.resume.service;

import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.resume.web.PolishTextRequest;
import com.qtech.zhimian.resume.web.PolishTextResult;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ResumePolishServiceTest {

    @Mock
    private StructuredAiClient aiClient;

    @InjectMocks
    private ResumePolishService service;

    @Test
    void polishSendsFieldTextAndContextToAiClient() {
        given(aiClient.call(any(), any(), eq(PolishTextResult.class)))
                .willReturn(new PolishTextResult("润色后的项目描述"));

        PolishTextResult result = service.polish(new PolishTextRequest(
                PolishTextRequest.FieldType.PROJECT_DESCRIPTION,
                "做了一个外卖系统",
                new PolishTextRequest.PolishContext("Java 后端", List.of("Java", "Spring Boot"))));

        assertEquals("润色后的项目描述", result.polishedText());
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(aiClient).call(any(), userPrompt.capture(), eq(PolishTextResult.class));
        assertTrue(userPrompt.getValue().contains("做了一个外卖系统"));
        assertTrue(userPrompt.getValue().contains("Java 后端"));
    }

    @Test
    void polishWorksWithoutContext() {
        given(aiClient.call(any(), any(), eq(PolishTextResult.class)))
                .willReturn(new PolishTextResult("润色后的亮点"));

        PolishTextResult result = service.polish(new PolishTextRequest(
                PolishTextRequest.FieldType.HIGHLIGHT, "实现了下单功能", null));

        assertEquals("润色后的亮点", result.polishedText());
    }
}
