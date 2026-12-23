package com.extr.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;

@Service
public class GradingRecords {
    public record Grade(BigDecimal score, String reason) {}
    public record Appeal(int id, BigDecimal original, String note, BigDecimal score, String reply, boolean manual) {}
    public record Feedback(String state, Map<Integer,Grade> grades, Map<Integer,Appeal> appeals, int ahead, int attempts) {}

    private final JdbcTemplate db;

    public GradingRecords(JdbcTemplate db) { this.db = db; }

    public void enqueue(String kind, int id) {
        db.update("insert into et_ai_job(kind,attempt_id,state,updated_at) values(?,?,'queued',?)",
                kind, id, System.currentTimeMillis());
    }

    public void stopExam(int id, String state) {
        db.update("update et_ai_job set state=? where kind='exam' and attempt_id=? and state in ('queued','running','review','retry_failed')",
                state,id);
    }

    public void returned(int id) {
        stopExam(id,"cancelled");
        db.update("""
                update et_grade_appeal set reviewed_at=?,reply='答卷已退回重考，原申诉已关闭'
                where kind='exam' and attempt_id=? and reviewed_at is null
                """,System.currentTimeMillis(),id);
    }

    // s is an exam summary, j is its AI job. Keep the list, bulk action and individual
    // action on the same policy, even for records created before retry was introduced.
    static final String UNTOUCHED = """
            and not exists (select 1 from et_exam_mark_draft d where d.history_id=s.history_id)
            and not exists (select 1 from et_grade_appeal a where a.kind='exam' and a.attempt_id=s.history_id)
            """;
    static final String RETRYABLE = """
            s.grade_status='pending' and j.state='review' and s.submitted_at is not null
            and not exists (select 1 from et_exam_mark m where m.history_id=s.history_id)
            """ + UNTOUCHED;

    boolean canRequeue(int paper,int id) {
        return db.queryForObject("""
                select count(*) from et_exam_summary s join et_ai_job j on j.kind='exam' and j.attempt_id=s.history_id
                where s.paper_id=? and s.history_id=? and (
                (""" + RETRYABLE + """
                ) or (s.grade_status='complete' and j.state in ('complete','retry_failed')
                and exists (select 1 from et_exam_audit a where a.paper_id=s.paper_id and a.event='AI_GRADE'
                    and a.details like concat('history=',s.history_id,',%'))
                and not exists (select 1 from et_exam_audit a where a.paper_id=s.paper_id
                    and a.event in ('GRADE','APPEAL_GRADE') and a.details like concat('history=',s.history_id,',%'))
                """ + UNTOUCHED + "))",Integer.class,paper,id)>0;
    }

    void requeue(String kind,int id) {
        int updated=db.update("""
                update et_ai_job set state='queued',tries=0,updated_at=?
                where kind=? and attempt_id=? and state in ('review','complete','retry_failed')
                """,System.currentTimeMillis(),kind,id);
        if(updated!=1) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT,"评分状态已更新，请刷新查看");
        // Null scores only represent unresolved AI questions. Retain every real score.
        db.update("delete from et_ai_mark where kind=? and attempt_id=? and score is null",kind,id);
        if("self".equals(kind))
            db.update("delete from et_grade_appeal where kind='self' and attempt_id=? and manual_review=1 and reviewed_at is null",id);
    }

    public Feedback feedback(String kind, int id) {
        var jobs=db.queryForList("select state,tries from et_ai_job where kind=? and attempt_id=?",kind,id);
        String state=jobs.isEmpty()?null:(String)jobs.get(0).get("state");
        int attempts=jobs.isEmpty()?0:((Number)jobs.get(0).get("tries")).intValue();
        int ahead="queued".equals(state)?db.queryForObject("""
                select count(*) from et_ai_job j join et_ai_job target on target.kind=? and target.attempt_id=?
                where j.state='running' or (j.state='queued' and
                   (j.updated_at<target.updated_at or (j.updated_at=target.updated_at and
                     (j.kind<target.kind or (j.kind=target.kind and j.attempt_id<target.attempt_id)))))
                """,Integer.class,kind,id):0;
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
        if("complete".equals(state)) grades.values().removeIf(g->g.score()==null);
        return new Feedback(state,grades,appeals,ahead,attempts);
    }

    void record(String kind, int id, Map<Integer,Grade> grades) {
        db.update("delete from et_ai_mark where kind=? and attempt_id=?",kind,id);
        List<Object[]> rows = new ArrayList<>();
        grades.forEach((qid,g) -> rows.add(new Object[]{kind,id,qid,g.score(),g.reason()}));
        if (!rows.isEmpty()) db.batchUpdate(
                "insert into et_ai_mark(kind,attempt_id,question_id,score,reason) values(?,?,?,?,?)",rows);
    }
}
