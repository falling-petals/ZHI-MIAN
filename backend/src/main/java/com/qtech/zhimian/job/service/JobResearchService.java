package com.qtech.zhimian.job.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.job.entity.JobMarketSummary;
import com.qtech.zhimian.job.entity.JobPosting;
import com.qtech.zhimian.job.entity.JobResearchTask;
import com.qtech.zhimian.job.entity.JobResearchLog;
import com.qtech.zhimian.job.agent.JobResearchAgentFactory;
import com.qtech.zhimian.job.agent.JobResearchAgentResult;
import com.qtech.zhimian.job.agent.JobResearchAgentRunContext;
import com.qtech.zhimian.job.mapper.JobMarketSummaryMapper;
import com.qtech.zhimian.job.mapper.JobPostingMapper;
import com.qtech.zhimian.job.mapper.JobResearchTaskMapper;
import com.qtech.zhimian.job.mapper.JobResearchLogMapper;
import com.qtech.zhimian.job.search.JobSearchProvider;
import com.qtech.zhimian.job.search.SearchCandidate;
import com.qtech.zhimian.job.web.CreateJobResearchRequest;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.task.TaskExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class JobResearchService {
    private final JobResearchTaskMapper taskMapper;
    private final JobPostingMapper postingMapper;
    private final JobMarketSummaryMapper summaryMapper;
    private final JobSearchProvider provider;
    private final StructuredAiClient aiClient;
    private final ObjectMapper objectMapper;
    private final TaskExecutor taskExecutor;
    private final TransactionTemplate transactionTemplate;
    private final JobResearchLogMapper logMapper;
    private final JobResearchAgentFactory agentFactory;

    public JobResearchService(JobResearchTaskMapper taskMapper, JobPostingMapper postingMapper,
            JobMarketSummaryMapper summaryMapper, JobSearchProvider provider, StructuredAiClient aiClient,
            ObjectMapper objectMapper, TaskExecutor taskExecutor) {
        this(taskMapper, postingMapper, summaryMapper, provider, aiClient, objectMapper, taskExecutor, null);
    }

    public JobResearchService(JobResearchTaskMapper taskMapper, JobPostingMapper postingMapper,
            JobMarketSummaryMapper summaryMapper, JobSearchProvider provider, StructuredAiClient aiClient,
            ObjectMapper objectMapper, TaskExecutor taskExecutor, TransactionTemplate transactionTemplate) {
        this.taskMapper = taskMapper;
        this.postingMapper = postingMapper;
        this.summaryMapper = summaryMapper;
        this.provider = provider;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
        this.taskExecutor = taskExecutor;
        this.transactionTemplate = transactionTemplate;
        this.logMapper = null;
        this.agentFactory = null;
    }

    @Autowired
    public JobResearchService(JobResearchTaskMapper taskMapper, JobPostingMapper postingMapper,
            JobMarketSummaryMapper summaryMapper, JobSearchProvider provider, StructuredAiClient aiClient,
            ObjectMapper objectMapper, TaskExecutor taskExecutor, TransactionTemplate transactionTemplate,
            JobResearchLogMapper logMapper, JobResearchAgentFactory agentFactory) {
        this.taskMapper = taskMapper;
        this.postingMapper = postingMapper;
        this.summaryMapper = summaryMapper;
        this.provider = provider;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
        this.taskExecutor = taskExecutor;
        this.transactionTemplate = transactionTemplate;
        this.logMapper = logMapper;
        this.agentFactory = agentFactory;
    }

    public JobResearchTask create(Long userId, CreateJobResearchRequest request) {
        JobResearchTask task = new JobResearchTask();
        task.setUserId(userId);
        task.setRole(request.role());
        task.setCity(request.city());
        task.setKeywords(request.keywords() == null ? "" : request.keywords());
        task.setStatus("PENDING");
        task.setSampleCount(0);
        taskMapper.insert(task);
        taskExecutor.execute(() -> runTask(task.getId()));
        return task;
    }

    public void runTask(Long taskId) {
        JobResearchTask task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        task.setStatus("RUNNING");
        taskMapper.updateById(task);
        try {
            if (agentFactory == null) {
                throw new IllegalStateException("Job research agent is not configured");
            }
            JobResearchAgentResult result = agentFactory.run(JobResearchAgentRunContext.from(task));
            List<JobPosting> postings = result.postings();
            postings.forEach(posting -> posting.setTaskId(taskId));
            task.setSampleCount(postings.size());
            if (postings.size() < 3) {
                task.setStatus("INSUFFICIENT_SAMPLES");
                taskMapper.updateById(task);
                return;
            }
            saveResearchResult(taskId, result);
            task.setStatus("SUCCEEDED");
            taskMapper.updateById(task);
        } catch (RuntimeException exception) {
            task.setStatus("FAILED");
            task.setFailureReason(errorSummary(exception));
            taskMapper.updateById(task);
        }
    }

    /** Completes a task from the result produced by the conversation Agent without starting another Agent run. */
    @Transactional
    public void completeAgentResult(Long taskId, MarketSummaryData marketSummary) {
        JobResearchTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new IllegalStateException("Job research task does not exist: " + taskId);
        }
        List<JobPosting> storedPostings = postingMapper.selectList(new LambdaQueryWrapper<JobPosting>()
                .eq(JobPosting::getTaskId, taskId));
        List<JobPosting> newPostings = storedPostings.isEmpty() ? collectPostings(task) : List.of();
        saveResearchResult(taskId, new JobResearchAgentResult(newPostings, marketSummary));
        task.setSampleCount(storedPostings.isEmpty() ? newPostings.size() : storedPostings.size());
        task.setStatus("SUCCEEDED");
        task.setFailureReason(null);
        taskMapper.updateById(task);
        recordCompletionLogIfMissing(task, task.getSampleCount());
    }

    @Transactional
    public void failAgentResult(Long taskId, String reason) {
        JobResearchTask task = taskMapper.selectById(taskId);
        if (task == null || "SUCCEEDED".equals(task.getStatus())) {
            return;
        }
        task.setStatus("FAILED");
        task.setFailureReason(reason == null ? "岗位调研失败" : reason.substring(0, Math.min(1000, reason.length())));
        taskMapper.updateById(task);
    }

    private List<JobPosting> collectPostings(JobResearchTask task) {
        List<JobPosting> postings = new ArrayList<>();
        for (SearchCandidate candidate : provider.search(task.getRole(), task.getCity(), task.getKeywords(), 15)) {
            JobPosting posting = new JobPosting();
            posting.setTaskId(task.getId());
            posting.setTitle(candidate.title());
            posting.setCompany(candidate.company());
            posting.setSourceName(candidate.sourceName());
            posting.setSourceUrl(candidate.sourceUrl());
            posting.setJobDescription(provider.fetchPublicPage(candidate.sourceUrl()));
            postings.add(posting);
        }
        return postings;
    }

    private void recordCompletionLogIfMissing(JobResearchTask task, int sampleCount) {
        if (logMapper == null || logMapper.selectCount(new LambdaQueryWrapper<JobResearchLog>()
                .eq(JobResearchLog::getTaskId, task.getId())) > 0) {
            return;
        }
        JobResearchLog log = new JobResearchLog();
        log.setTaskId(task.getId());
        log.setStepName("persistAgentResult");
        log.setInputSummary("role=" + task.getRole() + ", city=" + task.getCity());
        log.setOutputSummary("saved " + sampleCount + " public job samples");
        log.setStatus("SUCCEEDED");
        logMapper.insert(log);
    }

    public JobResearchTask getById(Long userId, Long taskId) {
        JobResearchTask task = taskMapper.selectById(taskId);
        if (task == null || !userId.equals(task.getUserId())) {
            throw new BusinessException("JOB_RESEARCH_NOT_FOUND", "岗位调研任务不存在");
        }
        return task;
    }

    public List<JobResearchTask> listCompleted(Long userId) {
        return taskMapper.selectList(new LambdaQueryWrapper<JobResearchTask>()
                .eq(JobResearchTask::getUserId, userId)
                .eq(JobResearchTask::getStatus, "SUCCEEDED")
                .orderByDesc(JobResearchTask::getId));
    }

    public List<JobResearchLog> getLogs(Long userId, Long taskId) {
        getById(userId, taskId);
        return logMapper.selectList(new LambdaQueryWrapper<JobResearchLog>()
                .eq(JobResearchLog::getTaskId, taskId)
                .orderByAsc(JobResearchLog::getCreatedAt));
    }

    public ResearchResult getResult(Long userId, Long taskId) {
        JobResearchTask task = getById(userId, taskId);
        if (!"SUCCEEDED".equals(task.getStatus())) {
            throw new BusinessException("JOB_RESEARCH_NOT_READY", "岗位调研尚未完成");
        }
        List<JobPosting> postings = postingMapper.selectList(new LambdaQueryWrapper<JobPosting>()
                .eq(JobPosting::getTaskId, taskId));
        JobMarketSummary summary = summaryMapper.selectOne(new LambdaQueryWrapper<JobMarketSummary>()
                .eq(JobMarketSummary::getTaskId, taskId));
        if (summary == null) {
            throw new BusinessException("JOB_RESEARCH_NOT_READY", "岗位调研尚未完成");
        }
        return new ResearchResult(postings, fromJson(summary.getSummaryData(), MarketSummaryData.class));
    }

    private void saveResearchResult(Long taskId, JobResearchAgentResult result) {
        Runnable save = () -> {
            for (JobPosting posting : result.postings()) {
                postingMapper.insert(posting);
            }
            JobMarketSummary summary = summaryMapper.selectOne(new LambdaQueryWrapper<JobMarketSummary>()
                    .eq(JobMarketSummary::getTaskId, taskId));
            boolean existing = summary != null;
            if (!existing) {
                summary = new JobMarketSummary();
                summary.setTaskId(taskId);
            }
            summary.setSummaryData(toJson(result.marketSummary()));
            if (existing) {
                summaryMapper.updateById(summary);
            } else {
                summaryMapper.insert(summary);
            }
        };
        if (transactionTemplate == null) {
            save.run();
            return;
        }
        transactionTemplate.executeWithoutResult(status -> save.run());
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("结构化岗位数据序列化失败", exception);
        }
    }

    private <T> T fromJson(String value, Class<T> type) {
        try {
            return objectMapper.readValue(value, type);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("AI_OUTPUT_INVALID", "岗位调研结构化数据无效");
        }
    }

    private String errorSummary(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null ? exception.getClass().getSimpleName() : message.substring(0, Math.min(1000, message.length()));
    }

    public record ResearchResult(List<JobPosting> postings, MarketSummaryData summary) { }
}
