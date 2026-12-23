package com.extr.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;

@Service
public class GradingRecords {
    public record Grade(BigDecimal score, String reason) {}
    public record Appeal(int id, BigDecimal original, String note, BigDecimal score, String reply, boolean manual) {}
    public record Feedback(String state, Map<Integer,Grade> grades, Map<Integer,Appeal> appeals) {}

    private final JdbcTemplate db;

    public GradingRecords(JdbcTemplate db) { this.db = db; }

    public void enqueue(String kind, int id) {
        db.update("insert into et_ai_job(kind,attempt_id,state,updated_at) values(?,?,'queued',?)",
                kind, id, System.currentTimeMillis());
    }

    public void stopExam(int id, String state) {
        db.update("update et_ai_job set state=? where kind='exam' and attempt_id=? and state in ('queued','running','review')",
                state,id);
    }

    public void returned(int id) {
        stopExam(id,"cancelled");
        db.update("""
                update et_grade_appeal set reviewed_at=?,reply='答卷已退回重考，原申诉已关闭'
                where kind='exam' and attempt_id=? and reviewed_at is null
                """,System.currentTimeMillis(),id);
    }

    public Feedback feedback(String kind, int id) {
        List<String> states = db.queryForList("select state from et_ai_job where kind=? and attempt_id=?",String.class,kind,id);
        Map<Integer,Grade> grades = new HashMap<>();
        db.query("select question_id,score,reason from et_ai_mark where kind=? and attempt_id=?", rs -> {
            grades.put(rs.getInt(1), new Grade(rs.getBigDecimal(2),rs.getString(3)));
        },kind,id);
        Map<Integer,Appeal> appeals = new HashMap<>();
        db.query("""
                select question_id,id,original_score,note,new_score,reply,manual_review from et_grade_appeal
                where kind=? and attempt_id=? order by manual_review desc
                """,rs -> {
            appeals.put(rs.getInt(1),new Appeal(rs.getInt(2),rs.getBigDecimal(3),rs.getString(4),
                    rs.getBigDecimal(5),rs.getString(6),rs.getBoolean(7)));
        },kind,id);
        return new Feedback(states.isEmpty()?null:states.get(0),grades,appeals);
    }

    void record(String kind, int id, Map<Integer,Grade> grades) {
        List<Object[]> rows = new ArrayList<>();
        grades.forEach((qid,g) -> rows.add(new Object[]{kind,id,qid,g.score(),g.reason()}));
        if (!rows.isEmpty()) db.batchUpdate(
                "insert into et_ai_mark(kind,attempt_id,question_id,score,reason) values(?,?,?,?,?)",rows);
    }
}
