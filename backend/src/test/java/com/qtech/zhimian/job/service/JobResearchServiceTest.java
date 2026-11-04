package com.qtech.zhimian.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.job.agent.JobResearchAgentFactory;
import com.qtech.zhimian.job.agent.JobResearchAgentResult;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobPosting;
import com.qtech.zhimian.job.entity.JobResearchLog;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobPostingMapper;
import com.qtech.zhimian.job.mapper.JobResearchLogMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.job.search.JobSearchProvider;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class JobResearchServiceTest {

    @Mock private JobResearchTaskMapper taskMapper;
    @Mock private JobPostingMapper postingMapper;
    @Mock private JobMarketSummaryMapper summaryMapper;
    @Mock private JobResearchLogMapper logMapper;
    @Mock private JobSearchProvider provider;
    @Mock private JobResearchAgentFactory agentFactory;

    @Test
    void persistsTheAgentResultOnceWithoutSearchingAgain() {
        JobResearchTask task = researchTask(7L);
        given(taskMapper.selectById(7L)).willReturn(task);
        given(agentFactory.run(any())).willReturn(agentResult(3));
        JobResearchService service = service();

        service.runTask(7L);

        verify(agentFactory).run(any());
        verify(postingMapper, times(3)).insert(any(JobPosting.class));
        verify(summaryMapper).insert(any(JobMarketSummary.class));
        verify(provider, never()).search(any(), any(), any(), any(Integer.class));
        verify(provider, never()).fetchPublicPage(any());
        assertThat(task.getStatus()).isEqualTo("SUCCEEDED");
    }

    @Test
    void marksTaskFailedWhenAgentFailsWithoutProviderFallback() {
        JobResearchTask task = researchTask(7L);
        given(taskMapper.selectById(7L)).willReturn(task);
        given(agentFactory.run(any())).willThrow(new IllegalStateException("agent unavailable"));

        service().runTask(7L);

        verify(provider, never()).search(any(), any(), any(), any(Integer.class));
        verify(provider, never()).fetchPublicPage(any());
        assertThat(task.getStatus()).isEqualTo("FAILED");
        assertThat(task.getFailureReason()).isEqualTo("agent unavailable");
    }

    @Test
    void marksTaskInsufficientWhenAgentReturnsFewerThanThreePostings() {
        JobResearchTask task = researchTask(7L);
        given(taskMapper.selectById(7L)).willReturn(task);
        given(agentFactory.run(any())).willReturn(agentResult(1));

        service().runTask(7L);

        ArgumentCaptor<JobResearchTask> captor = ArgumentCaptor.forClass(JobResearchTask.class);
        verify(taskMapper, org.mockito.Mockito.atLeastOnce()).updateById(captor.capture());
        assertThat(captor.getAllValues().getLast().getStatus()).isEqualTo("INSUFFICIENT_SAMPLES");
        assertThat(captor.getAllValues().getLast().getSampleCount()).isEqualTo(1);
        verify(summaryMapper, never()).insert(any(JobMarketSummary.class));
        verify(provider, never()).search(any(), any(), any(), any(Integer.class));
    }

    @Test
    void listsLogsOnlyForTaskOwnerInCreationOrder() {
        JobResearchTask task = new JobResearchTask();
        task.setId(7L);
        task.setUserId(3L);
        given(taskMapper.selectById(7L)).willReturn(task);
        JobResearchLog first = new JobResearchLog();
        JobResearchLog second = new JobResearchLog();
        given(logMapper.selectList(any())).willReturn(List.of(first, second));

        assertThat(service().getLogs(3L, 7L)).containsExactly(first, second);
    }

    @Test
    void readsPersistedResultOnlyForTaskOwner() {
        JobResearchTask task = researchTask(7L);
        task.setUserId(3L);
        task.setStatus("SUCCEEDED");
        JobPosting posting = posting("https://jobs.example.test/1");
        JobMarketSummary summary = new JobMarketSummary();
        summary.setSummaryData("{\"requiredSkills\":[\"Java\"],\"preferredSkills\":[\"Redis\"],\"marketKeywords\":[\"backend\"],\"summary\":\"Java demand\"}");
        given(taskMapper.selectById(7L)).willReturn(task);
        given(postingMapper.selectList(any())).willReturn(List.of(posting));
        given(summaryMapper.selectOne(any())).willReturn(summary);

        JobResearchService.ResearchResult result = service().getResult(3L, 7L);

        assertThat(result.postings()).containsExactly(posting);
        assertThat(result.summary().requiredSkills()).containsExactly("Java");
    }

    @Test
    void listsOnlyCompletedResearchTasksForCurrentUser() {
        JobResearchTask completed = new JobResearchTask();
        completed.setStatus("SUCCEEDED");
        given(taskMapper.selectList(any())).willReturn(List.of(completed));

        assertThat(service().listCompleted(3L)).containsExactly(completed);
    }

    private JobResearchService service() {
        return new JobResearchService(taskMapper, postingMapper, summaryMapper, provider, null,
                new ObjectMapper(), Runnable::run, null, logMapper, agentFactory);
    }

    private JobResearchTask researchTask(Long taskId) {
        JobResearchTask task = new JobResearchTask();
        task.setId(taskId);
        task.setRole("Java backend intern");
        task.setCity("Qingdao");
        task.setKeywords("");
        return task;
    }

    private JobResearchAgentResult agentResult(int count) {
        return new JobResearchAgentResult(java.util.stream.IntStream.rangeClosed(1, count)
                .mapToObj(index -> posting("https://jobs.example.test/" + index))
                .toList(), marketSummary());
    }

    private JobPosting posting(String sourceUrl) {
        JobPosting posting = new JobPosting();
        posting.setTitle("Java backend intern");
        posting.setCompany("Example");
        posting.setSourceName("Example Jobs");
        posting.setSourceUrl(sourceUrl);
        posting.setJobDescription("Java Spring Boot MySQL");
        posting.setRequirementData("{\"requiredSkills\":[\"Java\"]}");
        return posting;
    }

    private MarketSummaryData marketSummary() {
        return new MarketSummaryData(List.of("Java"), List.of("Redis"), List.of("backend"), "Backend demand.");
    }
}
