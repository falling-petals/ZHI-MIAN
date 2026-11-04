package com.qtech.zhimian.conversation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("conversation_session")
public class ConversationSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String title;
    private String status;
    private String targetRole;
    private String city;
    private String goal;
    private String temporaryProfileJson;
    private Long resumeId;
    private Long jobResearchTaskId;
    private String currentRunId;
    private String creationIdempotencyKey;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getTargetRole() { return targetRole; }
    public void setTargetRole(String targetRole) { this.targetRole = targetRole; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getGoal() { return goal; }
    public void setGoal(String goal) { this.goal = goal; }
    public String getTemporaryProfileJson() { return temporaryProfileJson; }
    public void setTemporaryProfileJson(String temporaryProfileJson) { this.temporaryProfileJson = temporaryProfileJson; }
    public Long getResumeId() { return resumeId; }
    public void setResumeId(Long resumeId) { this.resumeId = resumeId; }
    public Long getJobResearchTaskId() { return jobResearchTaskId; }
    public void setJobResearchTaskId(Long jobResearchTaskId) { this.jobResearchTaskId = jobResearchTaskId; }
    public String getCurrentRunId() { return currentRunId; }
    public void setCurrentRunId(String currentRunId) { this.currentRunId = currentRunId; }
    public String getCreationIdempotencyKey() { return creationIdempotencyKey; }
    public void setCreationIdempotencyKey(String creationIdempotencyKey) {
        this.creationIdempotencyKey = creationIdempotencyKey;
    }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
