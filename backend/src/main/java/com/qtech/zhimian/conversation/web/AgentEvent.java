package com.qtech.zhimian.conversation.web;

import java.time.Instant;

/** Immutable wire event emitted by a conversation agent run. */
public record AgentEvent(
        String runId,
        long sequence,
        AgentEventType type,
        String stage,
        String title,
        String summary,
        String tool,
        AgentEventStatus status,
        Object payload,
        Instant timestamp) {

    public static AgentEvent messageDelta(String runId, long sequence, String summary, Object payload,
                                          Instant timestamp) {
        return event(runId, sequence, AgentEventType.MESSAGE_DELTA, null, null, summary, null,
                AgentEventStatus.RUNNING, payload, timestamp);
    }

    public static AgentEvent messageDelta(String runId, long sequence, String summary, Object payload) {
        return messageDelta(runId, sequence, summary, payload, Instant.now());
    }

    public static AgentEvent messageDelta(String runId, long sequence, String summary) {
        return messageDelta(runId, sequence, summary, null, Instant.now());
    }

    public static AgentEvent agentStatus(String runId, long sequence, String stage, String title, String summary,
                                         Object payload, Instant timestamp) {
        return event(runId, sequence, AgentEventType.AGENT_STATUS, stage, title, summary, null,
                AgentEventStatus.RUNNING, payload, timestamp);
    }

    public static AgentEvent agentStatus(String runId, long sequence, String stage, String title, String summary) {
        return agentStatus(runId, sequence, stage, title, summary, null, Instant.now());
    }

    public static AgentEvent toolStarted(String runId, long sequence, String stage, String title, String summary,
                                         String tool, Object payload, Instant timestamp) {
        return event(runId, sequence, AgentEventType.TOOL_STARTED, stage, title, summary, tool,
                AgentEventStatus.RUNNING, payload, timestamp);
    }

    public static AgentEvent toolStarted(String runId, long sequence, String stage, String title, String summary,
                                         String tool, Object payload) {
        return toolStarted(runId, sequence, stage, title, summary, tool, payload, Instant.now());
    }

    public static AgentEvent toolFinished(String runId, long sequence, String stage, String title, String summary,
                                          String tool, Object payload, Instant timestamp) {
        return event(runId, sequence, AgentEventType.TOOL_FINISHED, stage, title, summary, tool,
                AgentEventStatus.SUCCEEDED, payload, timestamp);
    }

    public static AgentEvent toolFinished(String runId, long sequence, String stage, String title, String summary,
                                          String tool, Object payload) {
        return toolFinished(runId, sequence, stage, title, summary, tool, payload, Instant.now());
    }

    public static AgentEvent resultCard(String runId, long sequence, String stage, String title, String summary,
                                        Object payload, Instant timestamp) {
        return event(runId, sequence, AgentEventType.RESULT_CARD, stage, title, summary, null,
                AgentEventStatus.SUCCEEDED, payload, timestamp);
    }

    public static AgentEvent resultCard(String runId, long sequence, String stage, String title, String summary,
                                        Object payload) {
        return resultCard(runId, sequence, stage, title, summary, payload, Instant.now());
    }

    public static AgentEvent error(String runId, long sequence, String stage, String title, String summary,
                                   Object payload, Instant timestamp) {
        return event(runId, sequence, AgentEventType.ERROR, stage, title, summary, null, AgentEventStatus.FAILED,
                payload, timestamp);
    }

    public static AgentEvent error(String runId, long sequence, String stage, String title, String summary,
                                   Object payload) {
        return error(runId, sequence, stage, title, summary, payload, Instant.now());
    }

    public static AgentEvent done(String runId, long sequence, String stage, String title, String summary,
                                  Object payload, Instant timestamp) {
        return event(runId, sequence, AgentEventType.DONE, stage, title, summary, null, AgentEventStatus.DONE, payload,
                timestamp);
    }

    public static AgentEvent done(String runId, long sequence, String stage, String title, String summary,
                                  Object payload) {
        return done(runId, sequence, stage, title, summary, payload, Instant.now());
    }

    private static AgentEvent event(String runId, long sequence, AgentEventType type, String stage, String title,
                                    String summary, String tool, AgentEventStatus status, Object payload,
                                    Instant timestamp) {
        return new AgentEvent(runId, sequence, type, stage, title, summary, tool, status, payload,
                timestamp == null ? Instant.now() : timestamp);
    }
}
