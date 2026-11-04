package com.qtech.zhimian.conversation.service;

import com.qtech.zhimian.analysis.service.ResumeAnalysisService;
import com.qtech.zhimian.common.exception.BusinessException;
import com.qtech.zhimian.conversation.agent.ConversationMaterialIntent;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import com.qtech.zhimian.conversation.mapper.ConversationSessionMapper;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ConversationResumeAnalysisRunner {
    private final ConversationSessionMapper sessionMapper;
    private final ResumeAnalysisService analysisService;
    private final Duration timeout;

    public ConversationResumeAnalysisRunner(ConversationSessionMapper sessionMapper,
            ResumeAnalysisService analysisService,
            @Value("${zhimian.agent.stream-timeout:PT30S}") Duration timeout) {
        this.sessionMapper = sessionMapper;
        this.analysisService = analysisService;
        this.timeout = timeout;
    }

    public ResumeAnalysisService.AnalysisResult run(Long conversationId) {
        return run(conversationId, ConversationMaterialIntent.RESUME_OPTIMIZATION);
    }

    public ResumeAnalysisService.AnalysisResult run(Long conversationId,
            ConversationMaterialIntent analysisIntent) {
        ConversationSession session = sessionMapper.selectById(conversationId);
        if (session == null) {
            throw new BusinessException("CONVERSATION_NOT_FOUND", "对话不存在");
        }
        if (session.getResumeId() == null) {
            throw new BusinessException("RESUME_REQUIRED", "请先选择要优化的简历");
        }

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        Future<ResumeAnalysisService.PreparedAnalysis> future = executor.submit(() -> switch (analysisIntent) {
            case RESUME_OPTIMIZATION, RESUME_DIAGNOSIS ->
                    analysisService.prepareOptimization(session.getUserId(), session.getResumeId());
            case JOB_MATCH_DIAGNOSIS -> analysisService.prepareJobMatch(session.getUserId(), session.getResumeId(),
                    session.getJobResearchTaskId());
            default -> throw new IllegalArgumentException("Unsupported conversation analysis intent");
        });
        try {
            ResumeAnalysisService.PreparedAnalysis prepared = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return analysisService.persist(session.getUserId(), prepared);
        } catch (TimeoutException exception) {
            future.cancel(true);
            throw new BusinessException("RESUME_ANALYSIS_TIMEOUT", "简历诊断超时，请重试");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException("RESUME_ANALYSIS_INTERRUPTED", "简历诊断已中断，请重试");
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("简历诊断执行失败", cause);
        } finally {
            executor.shutdownNow();
        }
    }
}
