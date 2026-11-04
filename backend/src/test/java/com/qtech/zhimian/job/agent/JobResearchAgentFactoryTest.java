package com.qtech.zhimian.job.agent;

import com.qtech.zhimian.ai.JobRequirement;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.job.mapper.JobResearchLogMapper;
import com.qtech.zhimian.job.search.JobSearchProperties;
import com.qtech.zhimian.job.search.JobSearchProvider;
import com.qtech.zhimian.job.search.SearchCandidate;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class JobResearchAgentFactoryTest {

    @Mock private ObjectProvider<ChatModel> chatModelProvider;
    @Mock private JobSearchProvider searchProvider;
    @Mock private StructuredAiClient aiClient;
    @Mock private JobResearchLogMapper logMapper;
    @Mock private Environment environment;

    @Test
    void rejectsDemoResultThatViolatesJakartaValidationConstraints() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        JobResearchAgentFactory factory = new JobResearchAgentFactory(chatModelProvider, searchProvider, aiClient,
                logMapper, new JobSearchProperties("fixed", null, List.of("jobs.example.test")), environment,
                validator);
        SearchCandidate candidate = new SearchCandidate("Java intern", "Example", "Example Jobs",
                "https://jobs.example.test/1");
        given(environment.acceptsProfiles(any(Profiles.class))).willReturn(true);
        given(searchProvider.search(anyString(), anyString(), anyString(), anyInt())).willReturn(List.of(candidate));
        given(searchProvider.fetchPublicPage(candidate.sourceUrl())).willReturn("Java Spring Boot MySQL");
        given(aiClient.call(anyString(), anyString(), eq(JobRequirement.class)))
                .willReturn(new JobRequirement(List.of("Java"), List.of(), List.of(), "Bachelor", "Entry level"));
        given(aiClient.call(anyString(), anyString(), eq(MarketSummaryData.class)))
                .willReturn(new MarketSummaryData(
                        IntStream.rangeClosed(1, 31).mapToObj(index -> "skill-" + index).toList(),
                        List.of("Redis"), List.of("backend"), "Backend demand."));

        assertThatThrownBy(() -> factory.run(new JobResearchAgentRunContext(7L, "Java intern", "Qingdao", "")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Job research agent result failed validation");
    }
}
