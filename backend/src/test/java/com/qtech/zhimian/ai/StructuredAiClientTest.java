package com.qtech.zhimian.ai;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.qtech.zhimian.common.exception.BusinessException;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StructuredAiClientTest {

    @Test
    void includesRecommendationPriorityValuesInGeneratedSchema() {
        ChatClient chatClient = mock(ChatClient.class);
        ObjectProvider<ChatClient> chatClientProvider = mock();
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(chatClientProvider.getIfAvailable()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(request);
        when(request.system(any(String.class))).thenReturn(request);
        when(request.user("user")).thenReturn(request);
        when(request.call()).thenReturn(response);
        when(response.entity(org.mockito.ArgumentMatchers.<org.springframework.ai.converter.StructuredOutputConverter<ResumeAnalysisData>>any()))
                .thenReturn(new ResumeAnalysisData(80, List.of("Java"), List.of(), List.of()));
        StructuredAiClient client = new StructuredAiClient(
                chatClientProvider,
                Validation.buildDefaultValidatorFactory().getValidator());

        client.call("system", "user", ResumeAnalysisData.class);

        verify(request).system(argThat((ArgumentMatcher<String>) prompt -> prompt.contains("\"enum\"")
                && prompt.contains("HIGH")
                && prompt.contains("MEDIUM")
                && prompt.contains("LOW")));
    }

    @Test
    void retriesOnceWhenFirstModelResponseCannotBeParsed() {
        ChatClient chatClient = mock(ChatClient.class);
        ObjectProvider<ChatClient> chatClientProvider = mock();
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(chatClientProvider.getIfAvailable()).thenReturn(chatClient);
        when(request.system(any(String.class))).thenReturn(request);
        when(request.user("user")).thenReturn(request);
        when(request.call()).thenReturn(response);
        when(response.entity(org.mockito.ArgumentMatchers.<org.springframework.ai.converter.StructuredOutputConverter<JobRequirement>>any()))
                .thenThrow(new RuntimeException("invalid json"))
                .thenReturn(new JobRequirement(List.of("Java"), List.of(), List.of("Spring Boot"), "本科", "实习"));

        StructuredAiClient client = new StructuredAiClient(
                chatClientProvider,
                Validation.buildDefaultValidatorFactory().getValidator());

        JobRequirement result = client.call("system", "user", JobRequirement.class);

        assertThat(result.requiredSkills()).containsExactly("Java");
        verify(chatClient, times(2)).prompt();
        verify(request).system(contains("仅按给定 JSON Schema 返回合法 JSON"));
    }

    @Test
    void logsSafeDiagnosticsWhenBothModelResponsesAreInvalid() {
        ChatClient chatClient = mock(ChatClient.class);
        ObjectProvider<ChatClient> chatClientProvider = mock();
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(chatClientProvider.getIfAvailable()).thenReturn(chatClient);
        when(request.system(any(String.class))).thenReturn(request);
        when(request.user("user")).thenReturn(request);
        when(request.call()).thenReturn(response);
        when(response.entity(org.mockito.ArgumentMatchers.<org.springframework.ai.converter.StructuredOutputConverter<JobRequirement>>any()))
                .thenThrow(new RuntimeException("sensitive model response"));
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
                LoggerFactory.getLogger(StructuredAiClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            StructuredAiClient client = new StructuredAiClient(
                    chatClientProvider,
                    Validation.buildDefaultValidatorFactory().getValidator());

            assertThatThrownBy(() -> client.call("system", "user", JobRequirement.class))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("AI 输出格式不合法");

            assertThat(appender.list).hasSize(2);
            assertThat(appender.list.getFirst().getFormattedMessage())
                    .contains("JobRequirement", "attempt=1", "stage=conversion", "RuntimeException")
                    .doesNotContain("sensitive model response");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void logsInvalidFieldPathsWithoutFieldValues() {
        ChatClient chatClient = mock(ChatClient.class);
        ObjectProvider<ChatClient> chatClientProvider = mock();
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(chatClientProvider.getIfAvailable()).thenReturn(chatClient);
        when(request.system(any(String.class))).thenReturn(request);
        when(request.user("user")).thenReturn(request);
        when(request.call()).thenReturn(response);
        ResumeAnalysisData invalid = new ResumeAnalysisData(80, List.of("Java"), List.of(),
                List.of(new ResumeAnalysisData.Recommendation(
                        ResumeAnalysisData.Priority.HIGH, "", "证据", "行动", "改写示例")));
        when(response.entity(org.mockito.ArgumentMatchers.<org.springframework.ai.converter.StructuredOutputConverter<ResumeAnalysisData>>any()))
                .thenReturn(invalid);
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
                LoggerFactory.getLogger(StructuredAiClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            StructuredAiClient client = new StructuredAiClient(
                    chatClientProvider,
                    Validation.buildDefaultValidatorFactory().getValidator());

            assertThatThrownBy(() -> client.call("system", "user", ResumeAnalysisData.class))
                    .isInstanceOf(BusinessException.class);

            assertThat(appender.list.getFirst().getFormattedMessage())
                    .contains("stage=validation", "recommendations[0].issue");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void givesRetryPromptTheSpecificValidationConstraint() {
        ChatClient chatClient = mock(ChatClient.class);
        ObjectProvider<ChatClient> chatClientProvider = mock();
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(chatClientProvider.getIfAvailable()).thenReturn(chatClient);
        when(request.system(any(String.class))).thenReturn(request);
        when(request.user("user")).thenReturn(request);
        when(request.call()).thenReturn(response);
        TurnEvaluation invalid = new TurnEvaluation(80, List.of(),
                List.of("改进建议".repeat(51)), "反馈", false);
        TurnEvaluation valid = new TurnEvaluation(80, List.of(), List.of("精简改进建议"), "反馈", false);
        when(response.entity(org.mockito.ArgumentMatchers.<org.springframework.ai.converter.StructuredOutputConverter<TurnEvaluation>>any()))
                .thenReturn(invalid, valid);
        StructuredAiClient client = new StructuredAiClient(
                chatClientProvider,
                Validation.buildDefaultValidatorFactory().getValidator());

        TurnEvaluation result = client.call("system", "user", TurnEvaluation.class);

        assertThat(result.improvements()).containsExactly("精简改进建议");
        verify(request).system(argThat((ArgumentMatcher<String>) prompt -> prompt.contains("improvements[0]")
                && prompt.contains("最多 200 个字符")));
    }
}
