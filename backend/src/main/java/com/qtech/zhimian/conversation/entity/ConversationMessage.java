package com.qtech.zhimian.conversation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.Instant;

@TableName("conversation_message")
public class ConversationMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long conversationId;
    private String role;
    private String content;
    private Long messageSequence;
    private String runId;
    private String idempotencyKey;
    private Long jobResearchTaskId;
    private String dispatchStatus;
    private String dispatchLeaseToken;
    private Instant dispatchLeaseUntil;
    @TableField("`timestamp`")
    private Instant timestamp;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public Long getMessageSequence() { return messageSequence; }
    public void setMessageSequence(Long messageSequence) { this.messageSequence = messageSequence; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public Long getJobResearchTaskId() { return jobResearchTaskId; }
    public void setJobResearchTaskId(Long jobResearchTaskId) { this.jobResearchTaskId = jobResearchTaskId; }
    public String getDispatchStatus() { return dispatchStatus; }
    public void setDispatchStatus(String dispatchStatus) { this.dispatchStatus = dispatchStatus; }
    public String getDispatchLeaseToken() { return dispatchLeaseToken; }
    public void setDispatchLeaseToken(String dispatchLeaseToken) { this.dispatchLeaseToken = dispatchLeaseToken; }
    public Instant getDispatchLeaseUntil() { return dispatchLeaseUntil; }
    public void setDispatchLeaseUntil(Instant dispatchLeaseUntil) { this.dispatchLeaseUntil = dispatchLeaseUntil; }
    public Instant getTimestamp() { return timestamp; }
    public void setTimestamp(Instant timestamp) { this.timestamp = timestamp; }
}
