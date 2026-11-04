package com.qtech.zhimian.conversation.web;

import com.qtech.zhimian.ai.ResumeAnalysisData;
import com.qtech.zhimian.conversation.agent.ConversationMaterialIntent;

public record ConversationAnalysisResultPayload(
        Long analysisId,
        ConversationMaterialIntent mode,
        Long resumeId,
        Long jobResearchTaskId,
        ResumeAnalysisData data) { }
