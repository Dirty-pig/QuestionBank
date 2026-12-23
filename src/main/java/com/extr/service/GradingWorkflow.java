package com.extr.service;

import com.extr.controller.domain.AnswerSheetItem;
import com.extr.controller.domain.QuestionQueryResult;
import com.extr.persistence.ExamMapper;
import com.extr.security.UserInfo;
import com.extr.service.GradingRecords.Grade;
import com.fasterxml.jackson.databind.node.IntNode;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.extr.service.SelfAssessmentService.require;

@Service
public class GradingWorkflow {
    public record Sheet(int user, int paper, int version, List<QuestionQueryResult> questions,
                        Map<Integer,AnswerSheetItem> answers, Map<Integer,BigDecimal> scores, boolean regrade) {}
    public record Job(String kind, int id, int tries, long claimedAt) {}
    private static final int MAX_ATTEMPTS = 3;
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(GradingWorkflow.class);
    public record Decision(int version, BigDecimal score, String reply) {}
    public record Ticket(int id, String kind, int attemptId, int questionId, int userId, String name, String title,
                         String note, BigDecimal original, boolean manual, long createdAt, Long reviewedAt,
                         BigDecimal score, String reply) {}
    private final JdbcTemplate db;
    private final SelfAssessmentService self;
    private final MemberExamService exams;
    private final ExamMapper histories;
    private final CategoryAccessService access;
    private final ExamAudienceService audience;
    private final GradingRecords records;

    public GradingWorkflow(JdbcTemplate db, SelfAssessmentService self, MemberExamService exams,
                           ExamMapper histories, CategoryAccessService access, ExamAudienceService audience, GradingRecords records) {
        this.db=db;
        this.self=self;
        this.exams=exams;
        this.histories=histories;
        this.access=access;
        this.audience=audience;
        this.records=records;
    }

    @Transactional
    public Job claim() {
        long now = System.currentTimeMillis();
        var jobs = db.query("""
                select kind,attempt_id,tries from et_ai_job
                where (state='queued' and updated_at<=?) or (state='running' and updated_at<?)
                order by updated_at,kind,attempt_id limit 1 for update
                """,(rs,i)->new Job(rs.getString(1),rs.getInt(2),rs.getInt(3)+1,now),now,now-900_000L);
        if (jobs.isEmpty()) return null;
        Job job = jobs.get(0);
        db.update("update et_ai_job set state='running',updated_at=?,tries=? where kind=? and attempt_id=?",
                now,job.tries(),job.kind(),job.id());
        return job;
    }

    private void lock(String kind, int id) {
        if (kind.equals("exam")) {
            var rows = db.queryForList("select exam_paper_id,user_id from et_user_exam_history where id=?",id);
            require(!rows.isEmpty(),HttpStatus.NOT_FOUND,"答卷不存在");
            audience.lockScope(((Number)rows.get(0).get("exam_paper_id")).intValue());
            access.lockUser(((Number)rows.get(0).get("user_id")).intValue());
        } else {
            require(kind.equals("self"),HttpStatus.BAD_REQUEST,"答卷类型无效");
            var users = db.queryForList("select user_id from et_self_assessment_attempt where id=?",Integer.class,id);
            require(!users.isEmpty(),HttpStatus.NOT_FOUND,"自考答卷不存在");
            access.lockUser(users.get(0));
        }
    }

    @Transactional(readOnly=true)
    public Sheet load(String kind, int id, UserInfo owner) {
        if ("exam".equals(kind)) {
            var history = histories.getUserExamHistoryByHistId(id);
            require(history!=null && history.getSubmitTime()!=null,HttpStatus.NOT_FOUND,"答卷不存在");
            int paper = history.getExamPaperId();
            if (owner!=null) exams.historyForReport(owner.getUserid(),paper,id);
            var questions = exams.questions(history.getContent());
            var answers = exams.answers(history);
            var report = exams.reportGrades(history,questions,answers);
            require(!"returned".equals(report.status()),HttpStatus.CONFLICT,"答卷已退回");
            var versions = db.queryForList("select version from et_exam_summary where history_id=?",Integer.class,id);
            Map<Integer,BigDecimal> scores = new HashMap<>();
            report.questions().forEach((key,value)->scores.put(key,value.earned()));
            return new Sheet(history.getUserId(),paper,versions.isEmpty()?0:versions.get(0),questions,answers,scores,"complete".equals(report.status()));
        }
        require("self".equals(kind),HttpStatus.BAD_REQUEST,"答卷类型无效");
        var stored = owner==null ? self.submitted(id) : self.owned(owner,id);
        require(stored.attempt().submittedAt()!=null,HttpStatus.CONFLICT,"请先交卷");
        var paper = SelfAssessmentService.paper(stored);
        var answers = new HashMap<Integer,AnswerSheetItem>();
        self.submittedAnswers(stored).forEach((qid,value)->{
            AnswerSheetItem answer = new AnswerSheetItem();
            answer.setAnswer(value);
            answers.put(qid,answer);
        });
        var feedback = records.feedback(kind,id);
        Map<Integer,BigDecimal> scores = new HashMap<>();
        for (var q:paper) {
            int qid = q.getQuestionId();
            var grade = feedback.grades().get(qid);
            var appeal = feedback.appeals().get(qid);
            BigDecimal score = grade==null ? MemberExamService.initialScore(q,answers) : grade.score();
            if (appeal!=null && appeal.score()!=null) score=appeal.score();
            scores.put(qid,stored.attempt().earnedPoints()==null?null:score);
        }
        int user = db.queryForObject("select user_id from et_self_assessment_attempt where id=?",Integer.class,id);
        return new Sheet(user,0,stored.revision(),paper,answers,scores,false);
    }

    List<QuestionQueryResult> outstanding(Job job, Sheet sheet) {
        if(sheet.regrade()) return sheet.questions();
        var saved=records.feedback(job.kind(),job.id()).grades();
        return sheet.questions().stream().filter(q -> !saved.containsKey(q.getQuestionId())).toList();
    }

    private int transition(Job job,String state,long next) {
        return db.update("""
                update et_ai_job set state=?,updated_at=?
                where kind=? and attempt_id=? and state='running' and tries=? and updated_at=?
                """,state,next,job.kind(),job.id(),job.tries(),job.claimedAt());
    }

    boolean retry(Job job) {
        long delay=job.tries()==1 ? 15000 : 45000;
        return transition(job,"queued",System.currentTimeMillis()+delay)==1;
    }

    public void failed(Job job) {
        if(job.tries()<MAX_ATTEMPTS) {
            retry(job);
            return;
        }
        // Even a failure during loading or settlement must leave a published result intact.
        boolean published="exam".equals(job.kind()) && db.queryForObject(
                "select count(*) from et_exam_summary where history_id=? and grade_status='complete'",
                Integer.class,job.id())>0;
        transition(job,published?"retry_failed":"review",System.currentTimeMillis());
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void finish(Job job, Sheet sheet, Map<Integer,Grade> result) {
        accept(job,sheet,result,false);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void accept(Job job, Sheet sheet, Map<Integer,Grade> result, boolean allowRetry) {
        lock(job.kind(),job.id());
        Map<Integer,Grade> grades=new LinkedHashMap<>();
        var old=records.feedback(job.kind(),job.id());
        List<Integer> missing=new ArrayList<>();
        for (var q:sheet.questions()) {
            if(q.getQuestionTypeId()<4) continue;
            int qid=q.getQuestionId();
            Grade grade=result.get(qid);
            if(grade==null && !sheet.regrade()) grade=old.grades().get(qid);
            if(grade==null) missing.add(qid);
            else grades.put(qid,grade);
        }
        if(!missing.isEmpty() && allowRetry && job.tries()<MAX_ATTEMPTS) {
            if(!retry(job)) return;
            if(!sheet.regrade()) records.record(job.kind(),job.id(),grades);
            LOG.warn("AI retry job={} pending={}",job,missing.size());
            return;
        }
        missing.forEach(qid->grades.put(qid,new Grade(null,"AI 暂未完成本题评分，可重新排队或人工复核。")));
        boolean unfinished=grades.values().stream().anyMatch(g->g.score()==null);
        // Preserve the previous official grade and reasons until the entire replacement is valid.
        if(sheet.regrade() && unfinished) {
            transition(job,"retry_failed",System.currentTimeMillis());
            return;
        }
        if(transition(job,"review",System.currentTimeMillis())==0) return;
        records.record(job.kind(),job.id(),grades);
        if ("self".equals(job.kind())) {
            grades.forEach((qid,g)->{
                if(g.score()==null) insertTicket("self",job.id(),sheet.user(),qid,true,null,g.reason());
            });
            self.settle(job.id());
        } else if (!unfinished) {
            Map<String,String> scores = new LinkedHashMap<>();
            grades.forEach((id,g)->scores.put(id.toString(),g.score().toPlainString()));
            exams.review(sheet.paper(),job.id(),new MemberExamService.GradeRequest(IntNode.valueOf(sheet.version()),scores,List.of()),0);
        }
    }

    private void insertTicket(String kind,int id,int user,int qid,boolean manual,BigDecimal original,String note) {
        db.update("""
                insert into et_grade_appeal(kind,attempt_id,question_id,user_id,manual_review,original_score,note,created_at)
                values(?,?,?,?,?,?,?,?)
                """,kind,id,qid,user,manual?1:0,original,note,System.currentTimeMillis());
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void appeal(UserInfo user,String kind,int id,int qid,String note) {
        require(note!=null && !note.isBlank() && note.length()<=500,HttpStatus.BAD_REQUEST,"请填写 1 至 500 字申诉理由");
        lock(kind,id);
        var sheet=load(kind,id,user);
        var score=sheet.scores().get(qid);
        require(score!=null,HttpStatus.CONFLICT,"本题暂无可申诉的分数");
        var existing=records.feedback(kind,id).appeals().get(qid);
        require(existing==null || existing.manual(),HttpStatus.CONFLICT,"本题已提交申诉");
        if("exam".equals(kind)) records.stopExam(id,"complete");
        insertTicket(kind,id,sheet.user(),qid,false,score,note.trim());
    }

    private static final String INBOX = """
            select a.*,coalesce(nullif(u.truename,''),u.username) member_name,
              case when a.kind='exam' then p.name else s.bank_name end paper_name
            from et_grade_appeal a join et_user u on u.id=a.user_id
            left join et_user_exam_history h on a.kind='exam' and h.id=a.attempt_id
            left join et_exam_paper p on p.id=h.exam_paper_id
            left join et_self_assessment_attempt s on a.kind='self' and s.id=a.attempt_id
            """;

    private List<Ticket> query(String suffix,Object... params) {
        return db.query(INBOX+suffix,(r,i)->new Ticket(r.getInt("id"),r.getString("kind"),r.getInt("attempt_id"),
                r.getInt("question_id"),r.getInt("user_id"),r.getString("member_name"),r.getString("paper_name"),
                r.getString("note"),r.getBigDecimal("original_score"),r.getBoolean("manual_review"),r.getLong("created_at"),
                r.getObject("reviewed_at",Long.class),r.getBigDecimal("new_score"),r.getString("reply")),params);
    }

    public List<Ticket> list(boolean done,int page) {
        require(page>=1 && page<=100000,HttpStatus.BAD_REQUEST,"页码无效");
        return query(" where a.reviewed_at is "+(done?"not null":"null")+" order by a.id desc limit 21 offset ?",(page-1)*20);
    }

    private Ticket ticket(int id) {
        var rows=query(" where a.id=?",id);
        require(!rows.isEmpty(),HttpStatus.NOT_FOUND,"复核记录不存在");
        return rows.get(0);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> detail(int id) {
        var a=ticket(id);
        var data=new LinkedHashMap<String,Object>();
        data.put("ticket",a);
        if (a.reviewedAt()!=null && a.score()==null) return data;
        var sheet=load(a.kind(),a.attemptId(),null);
        var q=question(sheet,a.questionId());
        data.put("question",q);
        data.put("number",sheet.questions().indexOf(q)+1);
        data.put("answer",sheet.answers().get(a.questionId()));
        data.put("version",sheet.version());
        data.put("current",sheet.scores().get(a.questionId()));
        data.put("grade",records.feedback(a.kind(),a.attemptId()).grades().get(a.questionId()));
        return data;
    }

    private QuestionQueryResult question(Sheet sheet,int id) {
        return sheet.questions().stream().filter(q->q.getQuestionId()==id).findFirst()
                .orElseThrow(()->new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT,"未找到原题"));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void retryManual(int id) {
        var first=ticket(id);
        require(first.manual() && "self".equals(first.kind()),HttpStatus.CONFLICT,"成员申诉须人工处理");
        lock("self",first.attemptId());
        var current=ticket(id);
        require(current.reviewedAt()==null,HttpStatus.CONFLICT,"该题已复核");
        records.requeue("self",first.attemptId());
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void resolve(int id,Decision decision,int actor) {
        var first=ticket(id);
        lock(first.kind(),first.attemptId());
        var a=ticket(id);
        require(a.reviewedAt()==null,HttpStatus.CONFLICT,"该记录已处理");
        var sheet=load(a.kind(),a.attemptId(),null);
        require(sheet.version()==decision.version(),HttpStatus.CONFLICT,"评分已变更，请重新打开");
        var score=decision.score();
        var q=question(sheet,a.questionId());
        require(score!=null && score.signum()>=0 && score.stripTrailingZeros().scale()<=1
                        && score.compareTo(ExamScoreService.decimal(q.getQuestionPoint()))<=0,
                HttpStatus.BAD_REQUEST,"分数须在 0 和题目满分之间，最多一位小数");
        require(decision.reply()!=null && !decision.reply().isBlank() && decision.reply().length()<=500,
                HttpStatus.BAD_REQUEST,"请填写复核说明，最多 500 字");
        int changed=db.update("""
                update et_grade_appeal set reviewer=?,reviewed_at=?,new_score=?,reply=? where id=? and reviewed_at is null
                """,actor,System.currentTimeMillis(),score,decision.reply().trim(),id);
        require(changed==1,HttpStatus.CONFLICT,"该记录已处理");
        if ("self".equals(a.kind())) {
            if (a.manual()) db.update("update et_ai_mark set score=?,reason=? where kind='self' and attempt_id=? and question_id=?",
                    score,decision.reply().trim(),a.attemptId(),a.questionId());
            self.settle(a.attemptId());
        } else {
            exams.adjustOnAppeal(sheet.paper(),a.attemptId(),sheet.version(),a.questionId(),score,actor);
        }
    }
}
