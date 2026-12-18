package com.extr.persistence;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import com.extr.domain.exam.ExamHistory;

public interface MemberExamMapper {
    @Select("select id from et_user where id=#{id} for update")
    Integer lockUser(@Param("id") int id);

    @Select("select id histId,user_id userId,exam_paper_id examPaperId,content,create_time createTime,answer_sheet answerSheet,duration,point_get pointGet,submit_time submitTime from et_user_exam_history where user_id=#{userId} and exam_paper_id=#{paperId} order by id desc limit 1")
    ExamHistory latest(@Param("userId") int userId, @Param("paperId") int paperId);

    // Explicitly preserve the start timestamp: production MySQL has ON UPDATE CURRENT_TIMESTAMP.
    @Update("update et_user_exam_history set create_time=#{createTime},answer_sheet=#{answerSheet},point_get=#{pointGet},submit_time=#{submitTime},duration=#{duration} where id=#{histId} and user_id=#{userId}")
    int saveState(ExamHistory history);
}
