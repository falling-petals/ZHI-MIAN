package com.qtech.zhimian.job.agent;

import com.qtech.zhimian.ai.JobRequirement;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.PromptTemplates;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.job.search.JobSearchProvider;
import com.qtech.zhimian.job.search.SearchCandidate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class JobResearchToolsTest {

    @Mock private JobSearchProvider provider;
    @Mock private StructuredAiClient aiClient;

    @Test
    void fetchRejectsUrlOutsideAllowList() {
        JobResearchTools tools = tools();

        assertThatThrownBy(() -> tools.fetchJobDetail("https://untrusted.example/job/1"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("\u5c97\u4f4d\u6765\u6e90\u4e0d\u5728\u5141\u8bb8\u8303\u56f4\u5185");
    }

    @Test
    void searchCapsCandidateLimitAtFifteen() {
        JobResearchTools tools = tools();

        tools.searchJobs("Java backend intern", "Qingdao", "", 99);

        verify(provider).search("Java backend intern", "Qingdao", "", 15);
    }

    @Test
    void repeatedFetchOfNormalizedUrlKeepsTheFirstPosting() {
        JobResearchTools tools = tools();
        SearchCandidate candidate = new SearchCandidate("Java intern", "Example", "Example Jobs",
                "https://jobs.example.test/1?source=first");
        SearchCandidate duplicate = new SearchCandidate("Duplicate title", "Other", "Example Jobs",
                "https://jobs.example.test/1?source=second");
        given(provider.search(anyString(), anyString(), anyString(), anyInt()))
                .willReturn(List.of(candidate, duplicate));
        given(provider.fetchPublicPage(candidate.sourceUrl())).willReturn("first detail");
        tools.searchJobs("Java intern", "Qingdao", "", 15);

        String first = tools.fetchJobDetail(candidate.sourceUrl());
        String repeated = tools.fetchJobDetail("https://jobs.example.test/1?source=second");
        given(aiClient.call(PromptTemplates.MARKET_SUMMARY, "first detail", MarketSummaryData.class))
                .willReturn(validSummary());
        tools.summarizeMarketDemand("ignored");
        JobResearchAgentResult result = tools.toResult(validSummary());

        assertThat(repeated).isEqualTo(first);
        assertThat(result.postings()).singleElement().satisfies(posting -> {
            assertThat(posting.getTitle()).isEqualTo("Java intern");
            assertThat(posting.getJobDescription()).isEqualTo("first detail");
        });
        verify(provider, times(1)).fetchPublicPage(candidate.sourceUrl());
    }

    @Test
    void summarizesOnlyDescriptionsCollectedDuringTheRun() {
        JobResearchTools tools = toolsWithOneCollectedPosting("collected detail");
        MarketSummaryData summary = validSummary();
        given(aiClient.call(PromptTemplates.MARKET_SUMMARY, "collected detail", MarketSummaryData.class))
                .willReturn(summary);

        assertThat(tools.summarizeMarketDemand("unrelated model input")).isSameAs(summary);
        MarketSummaryData unrelatedFinalOutput = new MarketSummaryData(List.of("Python"), List.of("Go"),
                List.of("unrelated"), "Unrelated final output.");
        assertThat(tools.toResult(unrelatedFinalOutput).marketSummary()).isSameAs(summary);
    }

    @Test
    void rejectsMarketSummaryWhenNoPostingsWereCollected() {
        JobResearchTools tools = tools();

        assertThatThrownBy(() -> tools.summarizeMarketDemand("unrelated model input"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Cannot summarize market demand without collected postings");
        verifyNoInteractions(aiClient);
    }

    @Test
    void rejectsRequirementExtractionForDescriptionThatWasNotCollected() {
        JobResearchTools tools = toolsWithOneCollectedPosting("collected detail");

        assertThatThrownBy(() -> tools.extractJobRequirements("unrelated model input"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Job description was not collected during this research run");
        verifyNoInteractions(aiClient);
    }

    private JobResearchTools toolsWithOneCollectedPosting(String description) {
        JobResearchTools tools = tools();
        SearchCandidate candidate = new SearchCandidate("Java intern", "Example", "Example Jobs",
                "https://jobs.example.test/1");
        given(provider.search(anyString(), anyString(), anyString(), anyInt())).willReturn(List.of(candidate));
        given(provider.fetchPublicPage(candidate.sourceUrl())).willReturn(description);
        tools.searchJobs("Java intern", "Qingdao", "", 15);
        tools.fetchJobDetail(candidate.sourceUrl());
        return tools;
    }

    private JobResearchTools tools() {
        return new JobResearchTools(7L, provider, aiClient, null, List.of("jobs.example.test"));
    }

    private MarketSummaryData validSummary() {
        return new MarketSummaryData(List.of("Java"), List.of("Redis"), List.of("backend"), "Backend demand.");
    }
}
