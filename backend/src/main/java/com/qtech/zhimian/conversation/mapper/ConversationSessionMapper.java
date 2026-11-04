package com.qtech.zhimian.conversation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qtech.zhimian.conversation.entity.ConversationSession;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ConversationSessionMapper extends BaseMapper<ConversationSession> {

    @Insert("INSERT INTO conversation_session "
            + "(user_id, title, status, resume_id, creation_idempotency_key) "
            + "VALUES (#{userId}, #{title}, #{status}, #{resumeId}, #{creationIdempotencyKey})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertIfAbsentForCreation(ConversationSession session);

    @Select("SELECT * FROM conversation_session WHERE user_id = #{userId} "
            + "AND creation_idempotency_key = #{creationIdempotencyKey} FOR UPDATE")
    ConversationSession selectByUserAndCreationKey(@Param("userId") Long userId,
            @Param("creationIdempotencyKey") String creationIdempotencyKey);

    @Select("<script>"
            + "SELECT * FROM conversation_session WHERE user_id = #{userId} "
            + "<if test='createdAt != null'>"
            + "AND (created_at &lt; #{createdAt} "
            + "OR (created_at = #{createdAt} AND id &lt; #{cursorId})) "
            + "</if>"
            + "ORDER BY created_at DESC, id DESC LIMIT #{limit}"
            + "</script>")
    List<ConversationSession> selectPageByUserId(@Param("userId") Long userId,
            @Param("createdAt") LocalDateTime createdAt, @Param("cursorId") Long cursorId,
            @Param("limit") int limit);

    @Select("SELECT id FROM conversation_session WHERE id = #{conversationId} FOR UPDATE")
    Long lockById(@Param("conversationId") Long conversationId);

    @Update("UPDATE conversation_session SET status = 'ACTIVE' "
            + "WHERE id = #{conversationId} AND current_run_id = #{runId}")
    int markActiveIfCurrent(@Param("conversationId") Long conversationId, @Param("runId") String runId);

    @Update("UPDATE conversation_session SET current_run_id = #{runId}, status = 'RUNNING' "
            + "WHERE id = #{conversationId}")
    int startRun(@Param("conversationId") Long conversationId, @Param("runId") String runId);

    @Update("UPDATE conversation_session SET target_role = #{targetRole}, city = #{city}, "
            + "temporary_profile_json = #{temporaryProfileJson} WHERE id = #{conversationId}")
    int updateTemporaryProfile(@Param("conversationId") Long conversationId,
            @Param("targetRole") String targetRole, @Param("city") String city,
            @Param("temporaryProfileJson") String temporaryProfileJson);

    @Update("UPDATE conversation_session SET temporary_profile_json = NULL WHERE id = #{conversationId}")
    int clearTemporaryProfile(@Param("conversationId") Long conversationId);
}
