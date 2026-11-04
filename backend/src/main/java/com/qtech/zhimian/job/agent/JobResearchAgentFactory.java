package com.qtech.zhimian.job.agent;

import com.alibaba.cloud.ai.graph.CompileConfig;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.job.mapper.JobResearchLogMapper;
import com.qtech.zhimian.job.search.JobSearchProperties;
import com.qtech.zhimian.job.search.JobSearchProvider;
import com.qtech.zhimian.job.search.SearchCandidate;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Map;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
public class JobResearchAgentFactory {
    private static final String RESULT_KEY = "jobResearchMarketSummary";
    private static final String INSTRUCTION = "Use only the registered job-research tools. Search authorized public "
            + "sources, read job details, extract structured requirements, deduplicate candidates, and return a "
            + "validated structured market summary.";

    private final ObjectProvider<ChatModel> chatModelProvider;
    private final JobSearchProvider provider;
    private final StructuredAiClient aiClient;
    private final JobResearchLogMapper logMapper;
    private final JobSearchProperties properties;
    private final Environment environment;
    private final Validator validator;

    public JobResearchAgentFactory(ObjectProvider<ChatModel> chatModelProvider, JobSearchProvider provider,
            StructuredAiClient aiClient, JobResearchLogMapper logMapper, JobSearchProperties properties,
            Environment environment, Validator validator) {
        this.chatModelProvider = chatModelProvider;
        this.provider = provider;
        this.aiClient = aiClient;
        this.logMapper = logMapper;
        this.properties = properties;
        this.environment = environment;
        this.validator = validator;
    }

    public boolean isAvailable() {
        return isDemoProfile() || chatModelProvider.getIfAvailable() != null;
    }

    public JobResearchAgentResult run(JobResearchAgentRunContext context) {
        JobResearchTools tools = new JobResearchTools(context.taskId(), provider, aiClient, logMapper,
                properties.allowedDomains());
        if (isDemoProfile()) {
            return validateResult(runDemoWorkflow(context, tools));
        }
        ChatModel chatModel = chatModelProvider.getIfAvailable();
        if (chatModel == null) {
            throw new IllegalStateException("Job research agent model is not configured");
        }
        ReactAgent agent = ReactAgent.builder()
                .name("job-research-agent")
                .model(chatModel)
                .instruction(INSTRUCTION)
                .methodTools(tools)
                .outputKey(RESULT_KEY)
                .outputType(MarketSummaryData.class)
                .compileConfig(CompileConfig.builder().recursionLimit(8).build())
                .build();
        try {
            agent.call(new UserMessage("Role=" + context.role() + "; city=" + context.city() + "; keywords="
                    + context.keywords()), RunnableConfig.builder().threadId(context.taskId().toString()).build());
        } catch (GraphRunnerException exception) {
            throw new IllegalStateException("Job research agent execution failed", exception);
        }
        Map<String, Object> state = agent.getThreadState(context.taskId().toString());
        Object value = state.get(RESULT_KEY);
        if (!(value instanceof MarketSummaryData marketSummary)) {
            throw new IllegalStateException("Job research agent did not return a structured market summary");
        }
        return validateResult(tools.toResult(marketSummary));
    }

    private JobResearchAgentResult validateResult(JobResearchAgentResult result) {
        if (!validator.validate(result.marketSummary()).isEmpty()) {
            throw new IllegalStateException("Job research agent result failed validation");
        }
        return result;
    }

    private boolean isDemoProfile() {
        return environment.acceptsProfiles(Profiles.of("demo"));
    }

    private JobResearchAgentResult runDemoWorkflow(JobResearchAgentRunContext context, JobResearchTools tools) {
        List<SearchCandidate> candidates = tools.searchJobs(context.role(), context.city(), context.keywords(), 15);
        List<SearchCandidate> uniqueCandidates = tools.deduplicateJobs(candidates);
        StringBuilder descriptions = new StringBuilder();
        for (SearchCandidate candidate : uniqueCandidates) {
            String description = tools.fetchJobDetail(candidate.sourceUrl());
            tools.extractJobRequirements(description);
            if (!descriptions.isEmpty()) {
                descriptions.append("\n---\n");
            }
            descriptions.append(description);
        }
        return tools.toResult(tools.summarizeMarketDemand(descriptions.toString()));
    }
}
