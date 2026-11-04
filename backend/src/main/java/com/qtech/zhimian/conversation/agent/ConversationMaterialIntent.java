package com.qtech.zhimian.conversation.agent;

public enum ConversationMaterialIntent {
    NONE,
    INTERVIEW,
    RESUME_OPTIMIZATION,
    JOB_MATCH_DIAGNOSIS,
    /** Compatibility value for older stored events and clients. */
    RESUME_DIAGNOSIS
}
