package com.qtech.zhimian.conversation.agent;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.hook.AgentHook;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class ConversationAuditHook extends AgentHook {
    private static final Logger log = LoggerFactory.getLogger(ConversationAuditHook.class);

    @Override
    public String getName() {
        return "conversation-audit";
    }

    @Override
    public CompletableFuture<Map<String, Object>> beforeAgent(OverAllState state, RunnableConfig config) {
        log.info("Conversation agent run started agent={} threadId={}", getAgentName(), threadId(config));
        return CompletableFuture.completedFuture(Map.of());
    }

    @Override
    public CompletableFuture<Map<String, Object>> afterAgent(OverAllState state, RunnableConfig config) {
        log.info("Conversation agent run completed agent={} threadId={}", getAgentName(), threadId(config));
        return CompletableFuture.completedFuture(Map.of());
    }

    private String threadId(RunnableConfig config) {
        return config.threadId().orElse("unassigned");
    }
}
