package com.qtech.zhimian.interview.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qtech.zhimian.interview.entity.InterviewSession;
import com.qtech.zhimian.interview.web.InterviewSummary;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface InterviewSessionMapper extends BaseMapper<InterviewSession> {

    @Select("SELECT s.id, "
            + "COALESCE(NULLIF(c.target_role, ''), NULLIF(r.target_role, ''), NULLIF(j.role, ''), '模拟面试') AS target_role, "
            + "s.status, "
            + "(SELECT COUNT(*) FROM interview_turn turn_count "
            + " WHERE turn_count.session_id = s.id AND turn_count.answer_text IS NOT NULL) AS answered_count, "
            + "s.created_at, "
            + "CASE WHEN s.status = 'COMPLETED' THEN s.updated_at ELSE NULL END AS completed_at "
            + "FROM interview_session s "
            + "LEFT JOIN conversation_session c ON c.id = s.conversation_id "
            + "LEFT JOIN resume r ON r.id = s.resume_id "
            + "LEFT JOIN job_research_task j ON j.id = s.job_research_task_id "
            + "WHERE s.user_id = #{userId} ORDER BY s.created_at DESC, s.id DESC")
    @Results({
            @Result(column = "id", property = "id"),
            @Result(column = "target_role", property = "targetRole"),
            @Result(column = "status", property = "status"),
            @Result(column = "answered_count", property = "answeredCount"),
            @Result(column = "created_at", property = "createdAt"),
            @Result(column = "completed_at", property = "completedAt")
    })
    List<InterviewSummary> selectSummariesByUserId(@Param("userId") Long userId);
}
