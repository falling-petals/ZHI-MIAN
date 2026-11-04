package com.qtech.zhimian.job.agent;

import com.qtech.zhimian.job.entity.JobResearchTask;
import java.util.Objects;

public record JobResearchAgentRunContext(Long taskId, String role, String city, String keywords) {

    public JobResearchAgentRunContext {
        Objects.requireNonNull(taskId, "taskId");
        requireText(role, "role");
        requireText(city, "city");
        keywords = keywords == null ? "" : keywords;
    }

    public static JobResearchAgentRunContext from(JobResearchTask task) {
        return new JobResearchAgentRunContext(task.getId(), task.getRole(), task.getCity(), task.getKeywords());
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
