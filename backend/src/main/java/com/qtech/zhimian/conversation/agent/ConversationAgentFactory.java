package com.qtech.zhimian.conversation.agent;

import com.alibaba.cloud.ai.graph.CompileConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.qtech.zhimian.ai.MarketSummaryData;
import com.qtech.zhimian.ai.StructuredAiClient;
import com.qtech.zhimian.job.agent.JobResearchTools;
import com.qtech.zhimian.job.mapper.JobResearchLogMapper;
import com.qtech.zhimian.job.search.JobSearchProperties;
import com.qtech.zhimian.job.search.JobSearchProvider;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Component
public class ConversationAgentFactory {
    static final String RESULT_KEY = "marketSummary";
    private static final int RECURSION_LIMIT = 8;
    private static final String INSTRUCTION = "Use only the registered job-research tools. Search authorized public "
            + "sources, read job details, extract requirements, deduplicate results, and return the requested "
            + "structured market summary. Never reveal hidden reasoning or tool arguments.";

    private final ObjectProvider<ChatModel> chatModelProvider;
    private final JobSearchProvider searchProvider;
    private final StructuredAiClient aiClient;
    private final JobResearchLogMapper logMapper;
    private final JobSearchProperties searchProperties;

    public ConversationAgentFactory(ObjectProvider<ChatModel> chatModelProvider, JobSearchProvider searchProvider,
            StructuredAiClient aiClient, JobResearchLogMapper logMapper, JobSearchProperties searchProperties) {
        this.chatModelProvider = chatModelProvider;
        this.searchProvider = searchProvider;
        this.aiClient = aiClient;
        this.logMapper = logMapper;
        this.searchProperties = searchProperties;
    }

    public ReactAgent create(Long jobResearchTaskId) {
        ChatModel model = chatModelProvider.getIfAvailable();
        if (model == null) {
            throw new IllegalStateException("Conversation agent model is not configured");
        }
        JobResearchTools tools = new JobResearchTools(jobResearchTaskId, searchProvider, aiClient, logMapper,
                searchProperties.allowedDomains());
        // JobResearchTools records the existing audit log; ReactAgentEventSource translates stream nodes to status.
        return ReactAgent.builder()
                .name("conversation-job-research-agent")
                .model(model)
                .instruction(INSTRUCTION)
                .methodTools(tools)
                .outputKey(RESULT_KEY)
                .outputType(MarketSummaryData.class)
                .returnReasoningContents(false)
                .enableLogging(false)
                .hooks(new ConversationAuditHook())
                .compileConfig(CompileConfig.builder().recursionLimit(RECURSION_LIMIT).build())
                .build();
    }
}
