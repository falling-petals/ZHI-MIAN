package com.qtech.zhimian.conversation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qtech.zhimian.conversation.entity.ConversationMessage;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ConversationMessageMapper extends BaseMapper<ConversationMessage> {
    @Select("SELECT MAX(message_sequence) FROM conversation_message WHERE conversation_id = #{conversationId}")
    Long selectMaxSequence(@Param("conversationId") Long conversationId);

    @Insert("INSERT INTO conversation_message "
            + "(conversation_id, role, content, message_sequence, run_id, idempotency_key, `timestamp`) "
            + "VALUES (#{conversationId}, #{role}, #{content}, #{messageSequence}, #{runId}, #{idempotencyKey}, "
            + "#{timestamp})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertIfAbsent(ConversationMessage message);

    @Update("UPDATE conversation_message SET dispatch_status = 'LEASED', dispatch_lease_token = #{leaseToken}, "
            + "dispatch_lease_until = TIMESTAMPADD(MICROSECOND, #{leaseDurationMicros}, CURRENT_TIMESTAMP(6)) "
            + "WHERE conversation_id = #{conversationId} AND run_id = #{runId} "
            + "AND (dispatch_status = 'PENDING' "
            + "OR (dispatch_status = 'LEASED' AND dispatch_lease_until <= CURRENT_TIMESTAMP(6)))")
    int claimDispatchLease(@Param("conversationId") Long conversationId, @Param("runId") String runId,
            @Param("leaseToken") String leaseToken, @Param("leaseDurationMicros") long leaseDurationMicros);

    @Update("UPDATE conversation_message SET dispatch_lease_until = "
            + "GREATEST(COALESCE(dispatch_lease_until, CURRENT_TIMESTAMP(6)), "
            + "TIMESTAMPADD(MICROSECOND, #{leaseDurationMicros}, CURRENT_TIMESTAMP(6))) "
            + "WHERE conversation_id = #{conversationId} AND run_id = #{runId} AND dispatch_status = 'LEASED' "
            + "AND dispatch_lease_token = #{leaseToken} AND dispatch_lease_until > CURRENT_TIMESTAMP(6)")
    int renewDispatchLease(@Param("conversationId") Long conversationId, @Param("runId") String runId,
            @Param("leaseToken") String leaseToken, @Param("leaseDurationMicros") long leaseDurationMicros);

    @Update("UPDATE conversation_message SET dispatch_status = 'COMPLETED', dispatch_lease_until = NULL "
            + "WHERE conversation_id = #{conversationId} AND run_id = #{runId} AND dispatch_status = 'LEASED' "
            + "AND dispatch_lease_token = #{leaseToken} AND dispatch_lease_until > CURRENT_TIMESTAMP(6)")
    int completeDispatch(@Param("conversationId") Long conversationId, @Param("runId") String runId,
            @Param("leaseToken") String leaseToken);

    @Update("UPDATE conversation_message SET dispatch_status = 'PENDING', dispatch_lease_token = NULL, "
            + "dispatch_lease_until = NULL WHERE conversation_id = #{conversationId} AND run_id = #{runId} "
            + "AND dispatch_status = 'LEASED' AND dispatch_lease_token = #{leaseToken} "
            + "AND dispatch_lease_until > CURRENT_TIMESTAMP(6)")
    int releaseDispatchLease(@Param("conversationId") Long conversationId, @Param("runId") String runId,
            @Param("leaseToken") String leaseToken);

    @Select("SELECT id FROM conversation_message WHERE conversation_id = #{conversationId} "
            + "AND run_id = #{runId} AND dispatch_status = 'LEASED' "
            + "AND dispatch_lease_token = #{leaseToken} AND dispatch_lease_until > CURRENT_TIMESTAMP(6) "
            + "LIMIT 1 FOR UPDATE")
    Long lockOwnedDispatchLease(@Param("conversationId") Long conversationId, @Param("runId") String runId,
            @Param("leaseToken") String leaseToken);

    @Update("UPDATE conversation_message SET dispatch_status = 'CANCELLED', dispatch_lease_token = NULL, "
            + "dispatch_lease_until = NULL WHERE conversation_id = #{conversationId} AND run_id = #{runId} "
            + "AND dispatch_status IN ('PENDING', 'LEASED')")
    int cancelDispatch(@Param("conversationId") Long conversationId, @Param("runId") String runId);

    @Update("UPDATE conversation_message SET dispatch_status = 'CANCELLED', dispatch_lease_token = NULL, "
            + "dispatch_lease_until = NULL WHERE conversation_id = #{conversationId} AND run_id = #{runId}")
    int cancelForReplacement(@Param("conversationId") Long conversationId, @Param("runId") String runId);

    @Select("SELECT * FROM conversation_message WHERE conversation_id = #{conversationId} AND role = 'USER' "
            + "ORDER BY message_sequence DESC, id DESC LIMIT 1 FOR UPDATE")
    ConversationMessage selectLatestUserMessageForUpdate(@Param("conversationId") Long conversationId);

    @Update("UPDATE conversation_message SET content = #{content}, run_id = #{runId}, "
            + "idempotency_key = #{idempotencyKey}, job_research_task_id = NULL, dispatch_status = 'PENDING', "
            + "dispatch_lease_token = NULL, dispatch_lease_until = NULL "
            + "WHERE conversation_id = #{conversationId} AND id = #{messageId} AND role = 'USER'")
    int replaceForEdit(@Param("conversationId") Long conversationId, @Param("messageId") Long messageId,
            @Param("content") String content, @Param("runId") String runId,
            @Param("idempotencyKey") String idempotencyKey);

    @Select("SELECT * FROM conversation_message WHERE conversation_id = #{conversationId} "
            + "AND idempotency_key = #{idempotencyKey}")
    ConversationMessage selectByConversationIdAndIdempotencyKey(@Param("conversationId") Long conversationId,
            @Param("idempotencyKey") String idempotencyKey);

    @Select("SELECT * FROM conversation_message WHERE conversation_id = #{conversationId} "
            + "AND run_id = #{runId} LIMIT 1")
    ConversationMessage selectByConversationIdAndRunId(@Param("conversationId") Long conversationId,
            @Param("runId") String runId);

    @Select("SELECT * FROM conversation_message WHERE conversation_id = #{conversationId} "
            + "ORDER BY `timestamp` ASC, message_sequence ASC, id ASC")
    List<ConversationMessage> selectByConversationIdOrdered(@Param("conversationId") Long conversationId);
}
