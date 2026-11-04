package com.qtech.zhimian.resume.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qtech.zhimian.resume.entity.Resume;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ResumeMapper extends BaseMapper<Resume> {

    @Select("SELECT MAX(version_no) FROM resume WHERE user_id = #{userId}")
    Integer selectMaxVersionByUserId(@Param("userId") Long userId);

    @Select("SELECT id, user_id, title, version_no, raw_text, target_role, target_city, structured_data, deleted_at "
            + "FROM resume WHERE id = #{id} AND user_id = #{userId} AND deleted_at IS NULL")
    Resume selectByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT id, user_id, title, version_no, raw_text, target_role, target_city, structured_data, deleted_at "
            + "FROM resume WHERE id = #{id} AND user_id = #{userId}")
    Resume selectHistoricalByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    @Select("SELECT id, user_id, title, version_no, raw_text, target_role, target_city, structured_data, deleted_at "
            + "FROM resume WHERE user_id = #{userId} AND deleted_at IS NULL ORDER BY created_at DESC, id DESC")
    List<Resume> selectByUserId(@Param("userId") Long userId);

    @Update("UPDATE resume SET deleted_at = CURRENT_TIMESTAMP(6) "
            + "WHERE id = #{id} AND user_id = #{userId} AND deleted_at IS NULL")
    int softDelete(@Param("id") Long id, @Param("userId") Long userId);
}
