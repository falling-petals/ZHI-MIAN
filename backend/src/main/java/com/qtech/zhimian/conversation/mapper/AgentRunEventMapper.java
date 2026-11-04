package com.qtech.zhimian.conversation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qtech.zhimian.conversation.entity.AgentRunEvent;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AgentRunEventMapper extends BaseMapper<AgentRunEvent> {

    @Select("SELECT sequence_no FROM agent_run_event "
            + "WHERE conversation_id = #{conversationId} AND run_id = #{runId} "
            + "ORDER BY sequence_no DESC LIMIT 1 FOR UPDATE")
    Long selectLastSequenceForUpdate(@Param("conversationId") Long conversationId,
            @Param("runId") String runId);

    @Select("SELECT * FROM agent_run_event "
            + "WHERE conversation_id = #{conversationId} AND run_id = #{runId} "
            + "AND sequence_no > #{lastSequence} "
            + "ORDER BY sequence_no ASC")
    List<AgentRunEvent> selectAfterSequence(@Param("conversationId") Long conversationId,
            @Param("runId") String runId,
            @Param("lastSequence") Long lastSequence);

    @Select("SELECT * FROM agent_run_event WHERE conversation_id = #{conversationId} "
            + "ORDER BY `timestamp` ASC, run_id ASC, sequence_no ASC, id ASC")
    List<AgentRunEvent> selectByConversationIdOrdered(@Param("conversationId") Long conversationId);

    @Delete("DELETE FROM agent_run_event WHERE conversation_id = #{conversationId} AND run_id = #{runId}")
    int deleteByConversationIdAndRunId(@Param("conversationId") Long conversationId,
            @Param("runId") String runId);
}
