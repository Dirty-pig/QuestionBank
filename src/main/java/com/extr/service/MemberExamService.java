package com.extr.service;

import java.math.BigDecimal;
import java.sql.Types;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.extr.controller.domain.AnswerSheetItem;
import com.extr.controller.domain.QuestionQueryResult;
import com.extr.domain.exam.*;
import com.extr.persistence.*;
import com.extr.util.QuestionAdapter;
import com.extr.util.xml.Object2Xml;

@Service
public class MemberExamService {
    @org.springframework.beans.factory.annotation.Autowired private ExamScoreService scores;
    @org.springframework.beans.factory.annotation.Autowired private GradingRecords grading;
    @org.springframework.beans.factory.annotation.Autowired
    private ExamAudienceService audience;
    @org.springframework.beans.factory.annotation.Autowired
    private ExamOperationsService operations;
    private final MemberExamMapper locks;
    private final ExamMapper exams;
    private final ExamPaperMapper papers;
    public MemberExamService(MemberExamMapper locks, ExamMapper exams, ExamPaperMapper papers) {
        this.locks=locks; this.exams=exams; this.papers=papers;
    }
    public record DraftRequest(int exam_history_id, int revision, HashMap<Integer, AnswerSheetItem> as) { }
    public record Finish(ExamHistory history, boolean timeExpired) { }

    @Transactional
    public Map<String,Object> load(int paperId,int userId,String baseUrl) {
        return load(paperId, userId, baseUrl, null);
    }

    @Transactional
    public Map<String,Object> load(int paperId,int userId,String baseUrl,String entryId) {
        String entryToken = entryId == null ? null : normalizeEntryToken(entryId);
        audience.lockScope(paperId);
        locks.lockUser(userId);
        audience.requireAllowed(paperId,userId);
        ExamHistory history=locks.latest(userId,paperId);
        ExamPaper paper=papers.getExamPaperById(paperId);
        boolean resumeReturned = returned(history);
        if(history==null || resumeReturned) {
            operations.canStart(paperId);
            check(paper!=null && paper.getStatus()==1 && paper.getContent()!=null, HttpStatus.NOT_FOUND,"试卷未发布或不存在");
            ExamHistory previous = history;
            String content = resumeReturned ? previous.getContent() : paper.getContent();
            questions(content);
            history=new ExamHistory();history.setUserId(userId);history.setExamPaperId(paperId);
            history.setContent(content);history.setCreateTime(new Date());history.setDuration(paper.getDuration());
            if (resumeReturned) {
                // Keep the submitted version intact while giving the member an editable copy.
                MemberExamState draft = snapshot(previous, paper);
                long remaining = remainingAtSubmission(previous, draft);
                check(remaining > 0, HttpStatus.CONFLICT, "原答卷交卷时已无剩余答题时间");
                if (draft.answers == null) draft.answers = new HashMap<>();
                draft.revision = 0;
                long started = history.getCreateTime().getTime();
                draft.deadline = operations.deadline(paperId, started, remaining);
                history.setDuration(Math.max(1, draft.durationSeconds / 60));
                history.setAnswerSheet(Object2Xml.toXml(draft));
            }
            exams.addUserExamHistory(history);
        }
        MemberExamState state=state(history,paper);
        if(history.getSubmitTime()==null) {
            if(System.currentTimeMillis()>=state.deadline) finishStored(history,state);
            else {history.setAnswerSheet(Object2Xml.toXml(state));locks.saveState(history);}
        }
        index(history,state,"member");
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("paper",safePaper(history,paper));result.put("examHistoryId",history.getHistId());result.put("examPaperId",paperId);
        result.put("durationSeconds",state.durationSeconds);result.put("serverNow",System.currentTimeMillis());
        result.put("deadline",state.deadline);result.put("revision",state.revision);result.put("submitted",history.getSubmitTime()!=null);
        result.put("draftAnswers",state.answers);
        List<Map<String,Object>> items=new ArrayList<>();
        for(QuestionQueryResult q:questions(history.getContent())) items.add(answerableQuestion(q, baseUrl));
        result.put("items",items);
        if (entryToken != null && history.getSubmitTime() == null) recordEntry(history.getHistId(), entryToken);
        return result;
    }

    static Map<String,Object> answerableQuestion(QuestionQueryResult question, String baseUrl) {
        var dom = Jsoup.parseBodyFragment(new QuestionAdapter(question, baseUrl).getUserExamPaper());
        dom.select(".question-id,.knowledge-point-id,.question-type-id,.question-type").remove();
        String html = Jsoup.clean(dom.body().html(), Safelist.relaxed().addTags("form","input","textarea")
                .addAttributes(":all","class").addAttributes("input","type","value","name").addAttributes("textarea","rows"));
        return Map.of("question", Map.of("questionId", question.getQuestionId(), "questionTypeId", question.getQuestionTypeId(),
                "questionPoint", question.getQuestionPoint(), "knowledgePointId", question.getKnowledgePointId()), "html", html);
    }

    private String normalizeEntryToken(String value) {
        check(value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),
                HttpStatus.BAD_REQUEST, "试卷进入请求无效，请刷新后重试");
        return UUID.fromString(value).toString();
    }

    /** Called while the existing user-row lock is held; retries use the same opaque token. */
    private void recordEntry(int historyId, String token) {
        var db = operations.jdbc();
        if (!db.queryForList("select entry_token from et_exam_entry_token where history_id=? and entry_token=? for update",
                String.class, historyId, token).isEmpty()) return;
        var counters = db.queryForList("select entry_count from et_exam_entry_count where history_id=? for update",
                Long.class, historyId);
        if (counters.isEmpty()) db.update("insert into et_exam_entry_count(history_id,entry_count) values(?,0)", historyId);
        db.update("insert into et_exam_entry_token(history_id,entry_token) values(?,?)", historyId, token);
        check(db.update("update et_exam_entry_count set entry_count=entry_count+1 where history_id=? and entry_count<9223372036854775807",
                historyId) == 1, HttpStatus.CONFLICT, "试卷进入次数异常，请联系管理员");
    }

    @Transactional
    public Map<String,Object> saveDraft(DraftRequest request,int userId) {
        ExamHistory history=owned(request.exam_history_id(),userId);
        MemberExamState state=state(history,papers.getExamPaperById(history.getExamPaperId()));
        if(history.getSubmitTime()==null && System.currentTimeMillis()>=state.deadline) finishStored(history,state);
        if(history.getSubmitTime()!=null) return draftResult(history,state);
        check(state.revision==request.revision(),HttpStatus.CONFLICT,"答案已在其他页面更新，请刷新后继续；当前输入仍保留在本页");
        state.answers=normalize(questions(history.getContent()),request.as());state.revision++;
        history.setAnswerSheet(Object2Xml.toXml(state));locks.saveState(history);index(history,state,"member");
        return draftResult(history,state);
    }

    @Transactional
    public Finish submit(int historyId,Integer revision,HashMap<Integer,AnswerSheetItem> answers,int userId) {
        ExamHistory history=owned(historyId,userId);
        MemberExamState state=state(history,papers.getExamPaperById(history.getExamPaperId()));
        if(history.getSubmitTime()!=null) return new Finish(history,false);
        boolean expired=System.currentTimeMillis()>=state.deadline;
        if(!expired) {
            check(revision==null || revision==state.revision,HttpStatus.CONFLICT,"答案已在其他页面更新，请刷新后继续");
            state.answers=normalize(questions(history.getContent()),answers);state.revision++;
        }
        finishStored(history,state);
        return new Finish(history,expired);
    }

    private ExamHistory owned(int historyId,int userId) {
        locks.lockUser(userId);
        ExamHistory h=exams.getUserExamHistoryByHistId(historyId);
        check(h!=null && h.getUserId()==userId,HttpStatus.NOT_FOUND,"考试记录不存在");
        audience.requireAllowed(h.getExamPaperId(),userId);
        check(!returned(h), HttpStatus.CONFLICT, "答卷已退回，请重新进入考试");
        return h;
    }
    private boolean returned(ExamHistory history) {
        return history != null && history.getSubmitTime() != null && "returned".equals(gradingStatus(history.getHistId()));
    }

    private long remainingAtSubmission(ExamHistory history, MemberExamState snapshot) {
        Long recordedAt = operations.jdbc().queryForObject(
                "select submitted_at from et_exam_summary where history_id=?", Long.class, history.getHistId());
        long submittedAt = recordedAt == null ? history.getSubmitTime().getTime() : recordedAt;
        return Math.max(0, snapshot.deadline - submittedAt);
    }
    private ExamHistory currentAttempt(int userId, int paperId) {
        // A returned last attempt means no current attempt. Never fall back to an older submission.
        ExamHistory latest = locks.latest(userId,paperId);
        return returned(latest) ? null : latest;
    }
    public ExamHistory latest(int userId,int paperId) {audience.requireAllowed(paperId,userId);return currentAttempt(userId,paperId);}

    public ExamHistory historyForReport(int userId, int paperId, Integer historyId) {
        if (historyId == null) return latest(userId, paperId);
        ExamHistory history = exams.getUserExamHistoryByHistId(historyId);
        check(history != null && history.getUserId() == userId && history.getExamPaperId() == paperId
                && history.getSubmitTime() != null && !returned(history), HttpStatus.NOT_FOUND, "答卷记录不存在");
        audience.requireAllowed(paperId, userId);
        return history;
    }

    public MemberExamState state(ExamHistory h,ExamPaper paper) {
        var state = snapshot(h, paper);
        long start = h.getCreateTime() == null ? System.currentTimeMillis() : h.getCreateTime().getTime();
        state.deadline = Math.min(state.deadline, operations.deadline(h.getExamPaperId(), start, state.durationSeconds * 1000L));
        return state;
    }

    // Read stored exam metadata without taking the locks needed for live timing.
    private MemberExamState snapshot(ExamHistory h, ExamPaper paper) {
        if(h.getAnswerSheet()!=null && !h.getAnswerSheet().isBlank()) {
            Object stored=Object2Xml.toBean(h.getAnswerSheet(),Object.class);
            if(stored instanceof MemberExamState s) return s;
        }
        MemberExamState state=new MemberExamState();
        state.name=paper==null?"历史试卷":paper.getName();state.passPoint=paper==null?0:paper.getPass_point();
        state.total=(float)questions(h.getContent()).stream().mapToDouble(QuestionQueryResult::getQuestionPoint).sum();
        state.durationSeconds=Math.max(1,h.getSubmitTime()==null?h.getDuration():(paper==null?120:paper.getDuration()))*60;
        state.deadline=(h.getCreateTime()==null?System.currentTimeMillis():h.getCreateTime().getTime())+state.durationSeconds*1000L;
        state.answers=answers(h);return state;
    }

    @SuppressWarnings("unchecked")
    public HashMap<Integer,AnswerSheetItem> answers(ExamHistory h) {
        if(h==null || h.getAnswerSheet()==null || h.getAnswerSheet().isBlank()) return new HashMap<>();
        Object stored=Object2Xml.toBean(h.getAnswerSheet(),Object.class);
        if(stored instanceof MemberExamState s) return s.answers==null?new HashMap<>():s.answers;
        if(stored instanceof Map<?,?> m) return new HashMap<>((Map<Integer,AnswerSheetItem>)m);
        throw new ResponseStatusException(HttpStatus.CONFLICT,"答卷记录格式异常，请联系管理员");
    }

    public Map<String,Object> safePaper(ExamHistory history,ExamPaper paper) {
        if(history==null) return paper==null?Map.of():Map.of("id",paper.getId(),"name",paper.getName(),"total_point",paper.getTotal_point(),
                "pass_point",paper.getPass_point(),"duration",paper.getDuration(),"status",paper.getStatus(),"paper_type",Objects.toString(paper.getPaper_type(),"2"));
        var state=snapshot(history,paper);
        var safe = new LinkedHashMap<String, Object>(Map.of("id",history.getExamPaperId(),"name",state.name,
                "total_point",state.total,"pass_point",state.passPoint,
                "duration",state.durationSeconds/60,"status",paper==null?2:paper.getStatus(),
                "paper_type",paper==null?"2":Objects.toString(paper.getPaper_type(),"2")));
        var policy = scores.policy(history.getExamPaperId());
        if (policy != null && policy.enabled()) {
            safe.put("scaledScore", true);
            safe.put("initialPassPercent", policy.percent());
        }
        return safe;
    }

    public ExamScoreService.Basis scoreBasis(ExamHistory history, ExamPaper paper) {
        var snapshot = snapshot(history, paper);
        return scores.basis(history.getExamPaperId(), snapshot.total, snapshot.passPoint);
    }

    /** List participation without loading answer sheets or changing any exam record. */
    @Transactional(readOnly = true)
    public List<Map<String,Object>> paperEntries(List<ExamPaper> visiblePapers, int userId) {
        if (visiblePapers.isEmpty()) return List.of();
        long now = System.currentTimeMillis();
        var states = new HashMap<Integer,String>();
        var grades = new HashMap<Integer,String>();
        operations.jdbc().query("select p.id,h.id history_id,h.create_time,h.duration,h.submit_time,"
                + "s.deadline,s.grade_status,c.opens_at,c.closes_at,e.ended_at "
                + "from et_exam_paper p left join et_user_exam_history h on h.id=(select max(x.id) "
                + "from et_user_exam_history x where x.user_id=? and x.exam_paper_id=p.id) "
                + "left join et_exam_summary s on s.history_id=h.id "
                + "left join et_exam_control c on c.paper_id=p.id "
                + "left join et_exam_end e on e.paper_id=p.id where p.status=1", rs -> {
            int paperId = rs.getInt("id");
            Long close = rs.getObject("closes_at") instanceof Number value ? value.longValue() : null;
            Long ended = rs.getObject("ended_at") instanceof Number value ? value.longValue() : null;
            long deadline = close == null ? Long.MAX_VALUE : close;
            if (ended != null) deadline = Math.min(deadline, ended);
            String state;
            String grade = "ungraded";
            if ("returned".equals(rs.getString("grade_status"))) {
                state = deadline <= now ? "closed"
                        : rs.getObject("opens_at") instanceof Number open && open.longValue() > now ? "not_open" : "returned";
            } else if (rs.getTimestamp("submit_time") != null) {
                grade = Objects.toString(rs.getString("grade_status"), "legacy");
                state = "pending".equals(grade) ? "pending" : "complete";
            } else if (rs.getObject("history_id") != null) {
                if (rs.getObject("deadline") instanceof Number value) deadline = Math.min(deadline, value.longValue());
                else if (rs.getTimestamp("create_time") != null)
                    deadline = Math.min(deadline, rs.getTimestamp("create_time").getTime() + Math.max(1, rs.getInt("duration")) * 60_000L);
                state = deadline <= now ? "collecting" : "in_progress";
            } else if (deadline <= now) state = "closed";
            else if (rs.getObject("opens_at") instanceof Number value && value.longValue() > now) state = "not_open";
            else state = "not_started";
            states.put(paperId, state);
            grades.put(paperId, grade);
        }, userId);
        return visiblePapers.stream().map(paper -> {
            Map<String,Object> entry = new LinkedHashMap<>(safePaper(null, paper));
            entry.put("examState", states.getOrDefault(paper.getId(), "closed"));
            entry.put("gradingStatus", grades.getOrDefault(paper.getId(), "ungraded"));
            return entry;
        }).toList();
    }

    private Map<String,Object> draftResult(ExamHistory h,MemberExamState s) {
        return Map.of("result","success","revision",s.revision,"savedAt",System.currentTimeMillis(),"serverNow",System.currentTimeMillis(),
                "deadline",s.deadline,"submitted",h.getSubmitTime()!=null);
    }
    private void finishStored(ExamHistory h,MemberExamState s) {
        BigDecimal score = BigDecimal.ZERO;
        boolean ai = scores.aiGrading(h.getExamPaperId());
        var paper = questions(h.getContent());
        for (QuestionQueryResult q : paper) {
            if (q.getQuestionTypeId() < (ai ? 4 : 5)) score = score.add(initialScore(q, s.answers));
        }
        float total = score.floatValue();
        check(Float.isFinite(total), HttpStatus.CONFLICT, "累计分数超出范围");
        h.setPointGet(total);h.setSubmitTime(new Date());
        h.setDuration((int)Math.max(0,Math.min(s.durationSeconds,(System.currentTimeMillis()-h.getCreateTime().getTime())/1000)));
        h.setAnswerSheet(Object2Xml.toXml(s));locks.saveState(h);index(h,s,System.currentTimeMillis()>=s.deadline?"timeout":"member");
        if (ai && paper.stream().anyMatch(q -> q.getQuestionTypeId() >= 4))
            grading.enqueue("exam",h.getHistId());
    }
    private void index(ExamHistory h,MemberExamState state,String kind) {
        var db=operations.jdbc();
        int threshold = scores.aiGrading(h.getExamPaperId()) ? 4 : 5;
        int pending=(int)questions(h.getContent()).stream().filter(q->q.getQuestionTypeId()>=threshold).count();
        var old=db.queryForList("select grade_status,submit_kind from et_exam_summary where history_id=?",h.getHistId());
        String grade=h.getSubmitTime()==null?"ungraded":pending>0?"pending":"complete";
        if(!old.isEmpty() && ("complete".equals(old.get(0).get("grade_status")) || "legacy".equals(old.get(0).get("grade_status"))))grade=old.get(0).get("grade_status").toString();
        if(!old.isEmpty() && !"ungraded".equals(old.get(0).get("grade_status")) && h.getSubmitTime()!=null)kind=Objects.toString(old.get(0).get("submit_kind"),kind);
        if(!old.isEmpty() && "ungraded".equals(old.get(0).get("grade_status")))db.update("update et_exam_summary set objective_score=?,pending_count=? where history_id=?",h.getPointGet(),pending,h.getHistId());
        Long submitted=h.getSubmitTime()==null?null:h.getSubmitTime().getTime();
        if(old.isEmpty())db.update("insert into et_exam_summary(history_id,paper_id,user_id,started_at,deadline,submitted_at,answered,objective_score,pending_count,grade_status,version,submit_kind) values(?,?,?,?,?,?,?,?,?,?,0,?)",h.getHistId(),h.getExamPaperId(),h.getUserId(),h.getCreateTime().getTime(),state.deadline,submitted,state.answers.size(),h.getPointGet(),pending,grade,kind);
        else db.update("update et_exam_summary set deadline=?,submitted_at=?,answered=?,grade_status=?,submit_kind=? where history_id=?",state.deadline,submitted,state.answers.size(),grade,kind,h.getHistId());
    }
    @Transactional public void reconcile(int id) {
        ExamHistory first=exams.getUserExamHistoryByHistId(id);if(first==null)return;
        audience.lockScope(first.getExamPaperId());locks.lockUser(first.getUserId());
        ExamHistory h=exams.getUserExamHistoryByHistId(id);
        if (returned(h)) return;
        var s=state(h,papers.getExamPaperById(h.getExamPaperId()));
        boolean missing=operations.jdbc().queryForObject("select count(*) from et_exam_summary where history_id=?",Integer.class,id)==0;
        if(h.getSubmitTime()==null && System.currentTimeMillis()>=s.deadline)finishStored(h,s);else index(h,s,"legacy");
        if(missing&&h.getSubmitTime()!=null)operations.jdbc().update("update et_exam_summary set grade_status='legacy' where history_id=? and submit_kind='legacy'",id);
    }
    public record ReturnRequest(int userId, JsonNode version) {}

    /** Preserve the submitted version so it can seed the editable answer sheet on re-entry. */
    @Transactional
    public Map<String,Object> returnForRetake(int paper, int id, ReturnRequest request, int actor) {
        check(request != null && request.userId() > 0 && request.version() != null
                && request.version().isIntegralNumber() && request.version().canConvertToInt()
                && request.version().intValue() >= 0, HttpStatus.BAD_REQUEST, "考生或答卷版本无效");
        int user = request.userId();
        int version = request.version().intValue();
        audience.lockScope(paper);
        locks.lockUser(user);
        ExamHistory h = locks.latest(user, paper);
        check(h != null && h.getHistId() == id, HttpStatus.CONFLICT, "答卷已变更，请刷新后重试");
        check(h.getSubmitTime() != null, HttpStatus.CONFLICT, "仅能退回已交卷的答卷");
        ExamPaper exam = papers.getExamPaperById(paper);
        var db = operations.jdbc();
        check(exam != null && exam.getStatus() == 1 && exam.getContent() != null
                && db.queryForObject("select count(*) from et_exam_end where paper_id=?", Integer.class, paper) == 0,
                HttpStatus.CONFLICT, "仅开放中的考试可退回重考");
        operations.canStart(paper);
        audience.requireAllowed(paper, user);
        var prior = db.queryForList("select grade_status from et_exam_summary where history_id=? for update", String.class, id);
        if (prior.isEmpty()) index(h, state(h, exam), "legacy");
        check(remainingAtSubmission(h, snapshot(h, exam)) > 0, HttpStatus.CONFLICT,
                "原答卷交卷时已无剩余答题时间，无法退回修改");
        int changed = db.update("""
            update et_exam_summary set grade_status='returned', version=version+1
            where history_id=? and paper_id=? and user_id=? and submitted_at is not null
              and version=? and version<2147483647 and grade_status in ('pending','complete','legacy')
            """, id, paper, user, version);
        check(changed == 1, HttpStatus.CONFLICT, "答卷已退回或批阅已更新，请刷新后重试");
        grading.returned(id);
        operations.audit(paper, actor, "RETURN_FOR_RETAKE", "history=" + id + ",user=" + user
                + ",version=" + version + ",grade=" + (prior.isEmpty() ? "legacy" : prior.get(0)));
        return Map.of("result","success","historyId",id);
    }

    public record GradeRequest(JsonNode version, Map<String,String> scores, List<JsonNode> resetFills) {}
    public record QuestionScore(BigDecimal earned, float maximum, String status) {}
    public record ReportGrades(float total, String status, Map<Integer,QuestionScore> questions,
                               GradeCounts statistics, Map<String,GradeCounts> knowledgeStats) {}
    public record GradeCounts(int total, int right, int partial, int wrong, int pending, int unrecorded) {}
    private static final class ScoreCounter {
        private int total;
        private int right;
        private int partial;
        private int wrong;
        private int pending;
        private int unrecorded;

        void add(QuestionScore score) {
            total++;
            if (score == null || "unrecorded".equals(score.status())) {
                unrecorded++;
            } else if ("pending".equals(score.status())) {
                pending++;
            } else if (score.earned() == null || !Float.isFinite(score.maximum())
                    || score.earned().signum() < 0 || score.earned().compareTo(new BigDecimal(Float.toString(score.maximum()))) > 0) {
                unrecorded++;
            } else if (score.earned().signum() == 0) {
                wrong++;
            } else if (score.earned().compareTo(new BigDecimal(Float.toString(score.maximum()))) == 0) {
                right++;
            } else {
                partial++;
            }
        }

        GradeCounts counts() {
            return new GradeCounts(total, right, partial, wrong, pending, unrecorded);
        }
    }

    private static String scoreGroup(String pointName) {
        if (pointName == null || pointName.isBlank()) return "未分类";
        String[] segments = pointName.split(">");
        return segments.length > 1 ? segments[1] : pointName;
    }


    private record GradeWork(ExamHistory history, Map<Integer,QuestionQueryResult> questions,
                             Map<Integer,BigDecimal> marks, int version) {}
    private record GradeChanges(Map<Integer,BigDecimal> marks, Set<Integer> resetFills) {}

    @Transactional public Object saveGradeDraft(int paper, int id, GradeRequest request, int actor) {
        GradeWork work = gradeWork(paper, id, request);
        GradeChanges changes = gradeChanges(work, request);
        var db = operations.jdbc();
        db.update("delete from et_exam_mark_draft where history_id=?", id);
        long savedAt = System.currentTimeMillis();
        List<Object[]> rows = new ArrayList<>();
        changes.marks().forEach((question, score) -> rows.add(new Object[]{id, question, score, actor, savedAt}));
        changes.resetFills().forEach(question -> rows.add(new Object[]{id, question, null, actor, savedAt}));
        if (!rows.isEmpty()) {
            db.batchUpdate("insert into et_exam_mark_draft(history_id,question_id,score,actor,saved_at) values(?,?,?,?,?)",
                    rows, new int[]{Types.INTEGER, Types.INTEGER, Types.DOUBLE, Types.INTEGER, Types.BIGINT});
        }
        db.update("update et_exam_summary set version=version+1 where history_id=?", id);
        grading.stopExam(id, "review");
        return Map.of("result", "success", "version", work.version() + 1, "savedAt", savedAt);
    }

    @Transactional public Object review(int paper, int id, GradeRequest request, int actor) {
        GradeWork work = gradeWork(paper, id, request);
        GradeChanges changes = gradeChanges(work, request);
        Map<Integer,BigDecimal> marks = new LinkedHashMap<>(work.marks());
        changes.resetFills().forEach(marks::remove);
        marks.putAll(changes.marks());
        return applyMarks(paper,id,actor,work,marks,"GRADE");
    }

    void adjustOnAppeal(int paper, int id, int version, int qid, BigDecimal score, int actor) {
        var request = new GradeRequest(com.fasterxml.jackson.databind.node.IntNode.valueOf(version),Map.of(),List.of());
        GradeWork work = gradeWork(paper,id,request);
        var q = work.questions().get(qid);
        check(q != null && score.signum()>=0 && score.compareTo(maxScore(q))<=0,
                HttpStatus.BAD_REQUEST, "复核分数超出范围");
        check(operations.jdbc().queryForObject("select count(*) from et_exam_mark_draft where history_id=?",
                Integer.class,id)==0,HttpStatus.CONFLICT,"请先处理本卷暂存的人工评分");
        var marks = new LinkedHashMap<>(work.marks());
        marks.put(qid,score);
        applyMarks(paper,id,actor,work,marks,"APPEAL_GRADE");
    }

    private Object applyMarks(int paper, int id, int actor, GradeWork work, Map<Integer,BigDecimal> marks, String event) {
        check(work.questions().values().stream().noneMatch(q -> q.getQuestionTypeId() >= 5 && !marks.containsKey(q.getQuestionId())),
                HttpStatus.BAD_REQUEST, "请完成全部简答题评分");

        ExamHistory history = work.history();
        Map<Integer,AnswerSheetItem> stored = answers(history);
        BigDecimal objective = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        var db = operations.jdbc();
        List<Object[]> rows = new ArrayList<>();
        for (QuestionQueryResult q : work.questions().values()) {
            int questionId = q.getQuestionId();
            BigDecimal earned = earnedScore(q, stored, marks);
            if (q.getQuestionTypeId() < 5) objective = objective.add(earned);
            total = total.add(earned);
            if (marks.containsKey(questionId)) rows.add(new Object[]{id, questionId, earned});
            if (q.getQuestionTypeId() == 4) {
                BigDecimal oldScore = earnedScore(q, stored, work.marks());
                if (oldScore.compareTo(earned) != 0) {
                    operations.audit(paper, actor, "RESCORE_FILL", "history=" + id + ",question=" + questionId
                            + ",from=" + oldScore.toPlainString() + ",to=" + earned.toPlainString());
                }
            }
        }
        float totalFloat = total.floatValue();
        check(Float.isFinite(totalFloat), HttpStatus.BAD_REQUEST, "累计分数超出范围");
        float previous = history.getPointGet();
        db.update("delete from et_exam_mark where history_id=?", id);
        if (!rows.isEmpty()) db.batchUpdate("insert into et_exam_mark(history_id,question_id,score) values(?,?,?)", rows);
        history.setPointGet(totalFloat);
        locks.saveState(history);
        db.update("update et_exam_summary set objective_score=?,pending_count=0,grade_status='complete',version=version+1 where history_id=?",
                objective, id);
        db.update("delete from et_exam_mark_draft where history_id=?", id);
        grading.stopExam(id, "complete");
        operations.audit(paper, actor, actor == 0 ? "AI_GRADE" : event, "history=" + id + ",previous=" + previous + ",total=" + total.toPlainString());
        var result = new LinkedHashMap<String, Object>(Map.of("result", "success", "score", totalFloat, "version", work.version() + 1));
        var basis = scoreBasis(history, papers.getExamPaperById(paper));
        if (basis.scaled()) {
            basis.describe(result, total);
            result.put("finalScore", basis.finalScore(total));
        }
        return result;
    }

    private GradeWork gradeWork(int paper, int id, GradeRequest request) {
        check(request != null && request.version() != null && request.version().isIntegralNumber()
                && request.version().canConvertToInt() && request.version().intValue() >= 0,
                HttpStatus.BAD_REQUEST, "批阅版本无效");
        audience.lockScope(paper);
        ExamHistory first = exams.getUserExamHistoryByHistId(id);
        check(first != null && first.getExamPaperId() == paper, HttpStatus.NOT_FOUND, "答卷不存在");
        locks.lockUser(first.getUserId());
        ExamHistory history = exams.getUserExamHistoryByHistId(id);
        check(history.getSubmitTime() != null, HttpStatus.CONFLICT, "未交卷不能批阅");
        var db = operations.jdbc();
        var summary = db.queryForList("select version,grade_status from et_exam_summary where history_id=?", id);
        check(summary.isEmpty() || !"returned".equals(summary.get(0).get("grade_status")),
                HttpStatus.CONFLICT, "已退回的答卷仅供查阅");
        int current = summary.isEmpty() ? 0 : ((Number)summary.get(0).get("version")).intValue();
        check(current == request.version().intValue(), HttpStatus.CONFLICT, "批阅已更新，请重新打开答卷");
        check(current < Integer.MAX_VALUE, HttpStatus.CONFLICT, "批阅版本超出范围");
        Map<Integer,QuestionQueryResult> questions = new LinkedHashMap<>();
        for (QuestionQueryResult q : questions(history.getContent())) {
            check(questions.putIfAbsent(q.getQuestionId(), q) == null, HttpStatus.CONFLICT, "该答卷包含重复题号，无法批阅");
        }
        Map<Integer,BigDecimal> marks = marks(id);
        boolean legacy = summary.isEmpty() || "legacy".equals(summary.get(0).get("grade_status"));
        if (legacy) {
            check(reconciles(questions.values(), answers(history), marks, history.getPointGet()),
                    HttpStatus.CONFLICT, "历史成绩缺少可核对的逐题分，暂不能改分");
        }
        if (summary.isEmpty()) {
            index(history, state(history, papers.getExamPaperById(paper)), "legacy");
            db.update("update et_exam_summary set grade_status='legacy' where history_id=?", id);
        }
        return new GradeWork(history, questions, marks, current);
    }

    private GradeChanges gradeChanges(GradeWork work, GradeRequest request) {
        Map<String,String> scores = request.scores();
        List<JsonNode> resets = request.resetFills() == null ? List.of() : request.resetFills();
        check(scores != null && scores.size() <= work.questions().size() && resets.size() <= work.questions().size(),
                HttpStatus.BAD_REQUEST, "评分题目数量无效");

        Map<Integer,BigDecimal> values = new LinkedHashMap<>();
        for (Map.Entry<String,String> entry : scores.entrySet()) {
            String key = entry.getKey();
            check(key.matches("[1-9][0-9]{0,9}"), HttpStatus.BAD_REQUEST, "评分题号无效");
            long numericKey = Long.parseLong(key);
            check(numericKey <= Integer.MAX_VALUE, HttpStatus.BAD_REQUEST, "评分题号无效");
            int id = (int)numericKey;
            QuestionQueryResult q = work.questions().get(id);
            check(q != null && q.getQuestionTypeId() >= 4, HttpStatus.BAD_REQUEST, "只能为本答卷的填空题或主观题评分");
            String text = entry.getValue();
            check(text != null && text.length() <= 32 && text.matches("[0-9]+(?:\\.[0-9]+)?"),
                    HttpStatus.BAD_REQUEST, "请填写有效数字，未评分可暂存空白");
            BigDecimal value = new BigDecimal(text);
            BigDecimal previous = work.marks().get(id);
            check(value.stripTrailingZeros().scale() <= 1 || previous != null && value.compareTo(previous) == 0,
                    HttpStatus.BAD_REQUEST, "分数最多保留一位小数");
            check(Float.isFinite(q.getQuestionPoint()) && value.compareTo(maxScore(q)) <= 0,
                    HttpStatus.BAD_REQUEST, "分数必须在 0 和题目满分之间");
            values.put(id, value);
        }
        Set<Integer> resetFills = new LinkedHashSet<>();
        for (JsonNode value : resets) {
            check(value != null && value.isIntegralNumber() && value.canConvertToInt(),
                    HttpStatus.BAD_REQUEST, "恢复初判的题号无效");
            int id = value.intValue();
            QuestionQueryResult q = work.questions().get(id);
            check(q != null && q.getQuestionTypeId() == 4 && !values.containsKey(id) && resetFills.add(id),
                    HttpStatus.BAD_REQUEST, "只能恢复本答卷填空题初判，且不能与人工分重复");
        }
        return new GradeChanges(values, resetFills);
    }

    public GradingRecords.Feedback feedback(int id) { return grading.feedback("exam",id); }

    public String gradingStatus(int id){var rows=operations.jdbc().queryForList("select grade_status from et_exam_summary where history_id=?",String.class,id);return rows.isEmpty()?"legacy":rows.get(0);}
    @Transactional(readOnly = true) public Object adminAnswer(int paper, int id) {
        var h = exams.getUserExamHistoryByHistId(id);
        check(h != null && h.getExamPaperId() == paper, HttpStatus.NOT_FOUND, "答卷不存在");
        check(h.getSubmitTime() != null, HttpStatus.CONFLICT, "成员交卷后才能查看答卷");
        var db = operations.jdbc();
        var versions = db.queryForList("select version,grade_status from et_exam_summary where history_id=?", id);
        var questions = questions(h.getContent());
        var answers = answers(h);
        var marks = marks(id);
        var drafts = db.queryForList("select question_id,score,saved_at from et_exam_mark_draft where history_id=?", id);
        List<Map<String,Object>> recordedMarks = new ArrayList<>();
        marks.forEach((question, score) -> recordedMarks.add(Map.of("question_id", question, "score", score)));
        Map<Integer,BigDecimal> initialFills = new LinkedHashMap<>();
        for (QuestionQueryResult q : questions) {
            if (q.getQuestionTypeId() == 4) initialFills.put(q.getQuestionId(), initialScore(q, answers));
        }
        boolean legacy = versions.isEmpty() || "legacy".equals(versions.get(0).get("grade_status"));
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("historyId", id);
        result.put("feedback", grading.feedback("exam",id));
        result.put("canRequeue",grading.canRequeue(paper,id));
        result.put("version", versions.isEmpty() ? 0 : versions.get(0).get("version"));
        result.put("questions", questions);
        result.put("answers", answers);
        result.put("marks", recordedMarks);
        result.put("draftMarks", drafts);
        result.put("initialFills", initialFills);
        result.put("score", h.getPointGet());
        var basis = scoreBasis(h, papers.getExamPaperById(paper));
        if (basis.scaled()) {
            boolean pending = !versions.isEmpty() && "pending".equals(versions.get(0).get("grade_status"));
            basis.describe(result, pending ? null : h.getPointGet());
            result.put("finalScore", pending ? null : basis.finalScore(h.getPointGet()));
        }
        boolean returned = !versions.isEmpty() && "returned".equals(versions.get(0).get("grade_status"));
        result.put("returned", returned);
        result.put("canGrade", !returned && (!legacy || reconciles(questions, answers, marks, h.getPointGet())));
        return result;
    }

    public ReportGrades reportGrades(ExamHistory history, List<QuestionQueryResult> questions,
                                     Map<Integer,AnswerSheetItem> answers) {
        // Rows from one statement share the same official grade snapshot as the reported total.
        var rows = operations.jdbc().queryForList(
                "select h.point_get,coalesce(s.grade_status,'legacy') status,m.question_id,m.score "
                + "from et_user_exam_history h left join et_exam_summary s on s.history_id=h.id "
                + "left join et_exam_mark m on m.history_id=h.id where h.id=?", history.getHistId());
        check(!rows.isEmpty(), HttpStatus.NOT_FOUND, "答卷不存在");
        Object recorded = rows.get(0).get("point_get");
        float total = recorded instanceof Number value ? value.floatValue() : history.getPointGet();
        String status = Objects.toString(rows.get(0).get("status"));
        Map<Integer,BigDecimal> marks = new HashMap<>();
        for (var row : rows) {
            if (row.get("question_id") instanceof Number id && row.get("score") instanceof Number score) {
                marks.put(id.intValue(), BigDecimal.valueOf(score.doubleValue()));
            }
        }
        boolean trusted = !"legacy".equals(status) || recorded != null && reconciles(questions, answers, marks, total);
        Map<Integer,QuestionScore> result = new LinkedHashMap<>();
        ScoreCounter totals = new ScoreCounter();
        Map<String,ScoreCounter> groups = new LinkedHashMap<>();
        for (var q : questions) {
            BigDecimal earned = "pending".equals(status) ? null : trusted
                    ? earnedScore(q, answers, marks) : marks.get(q.getQuestionId());
            String scoreStatus = "pending".equals(status) ? "pending" : earned == null ? "unrecorded" : "graded";
            QuestionScore score = new QuestionScore(earned, q.getQuestionPoint(), scoreStatus);
            result.put(q.getQuestionId(), score);
            totals.add(score);
            groups.computeIfAbsent(scoreGroup(q.getPointName()), ignored -> new ScoreCounter()).add(score);
        }
        Map<String,GradeCounts> knowledgeStats = new LinkedHashMap<>();
        groups.forEach((name, counts) -> knowledgeStats.put(name, counts.counts()));
        return new ReportGrades(total, status, result, totals.counts(), knowledgeStats);
    }

    private Map<Integer,BigDecimal> marks(int id) {
        return operations.jdbc().query("select question_id,score from et_exam_mark where history_id=?", rs -> {
            Map<Integer,BigDecimal> result = new LinkedHashMap<>();
            while (rs.next()) result.put(rs.getInt("question_id"), BigDecimal.valueOf(rs.getDouble("score")));
            return result;
        }, id);
    }

    private static boolean reconciles(Collection<QuestionQueryResult> questions, Map<Integer,AnswerSheetItem> answers,
                                      Map<Integer,BigDecimal> marks, float recorded) {
        if (!Float.isFinite(recorded)) return false;
        BigDecimal total = BigDecimal.ZERO;
        for (var q : questions) {
            if (!Float.isFinite(q.getQuestionPoint())) return false;
            BigDecimal earned = earnedScore(q, answers, marks);
            if (earned == null) return false;
            total = total.add(earned);
        }
        return Math.abs(total.floatValue() - recorded) <= Math.ulp(recorded) * 2;
    }

    private static BigDecimal maxScore(QuestionQueryResult question) {
        return new BigDecimal(Float.toString(question.getQuestionPoint()));
    }

    static BigDecimal initialScore(QuestionQueryResult q, Map<Integer,AnswerSheetItem> answers) {
        AnswerSheetItem a = answers.get(q.getQuestionId());
        return a != null && canonical(q.getAnswer(), q.getQuestionTypeId()).equals(canonical(a.getAnswer(), q.getQuestionTypeId()))
                ? maxScore(q) : BigDecimal.ZERO;
    }

    private static BigDecimal earnedScore(QuestionQueryResult q, Map<Integer,AnswerSheetItem> answers,
                                          Map<Integer,BigDecimal> marks) {
        BigDecimal manual = marks.get(q.getQuestionId());
        if (manual != null) return manual;
        return q.getQuestionTypeId() < 5 ? initialScore(q, answers) : null;
    }

    private HashMap<Integer,AnswerSheetItem> normalize(List<QuestionQueryResult> questions,Map<Integer,AnswerSheetItem> input) {
        check(input!=null && input.size()<=questions.size(),HttpStatus.BAD_REQUEST,"答卷题目数量无效");
        Map<Integer,QuestionQueryResult> allowed=new HashMap<>();questions.forEach(q->allowed.put(q.getQuestionId(),q));
        HashMap<Integer,AnswerSheetItem> result=new HashMap<>();
        for(var entry:input.entrySet()) {
            QuestionQueryResult q=allowed.get(entry.getKey());AnswerSheetItem a=entry.getValue();
            check(q!=null && a!=null,HttpStatus.BAD_REQUEST,"答卷包含不属于本次考试的题目");
            String answer=Objects.toString(a.getAnswer(),"").trim();
            check(answer.length()<=8192,HttpStatus.BAD_REQUEST,"单题答案不能超过 8192 个字符");
            List<String> images=a.getImages()==null?List.of():a.getImages();
            check(images.size()<=10 && (q.getQuestionTypeId()>=4 || images.isEmpty()),HttpStatus.BAD_REQUEST,"答题图片数量或题型无效");
            List<String> safeImages=new ArrayList<>();
            for(String image:images) {
                String path=image==null?"":image.replace('\\','/');
                check(path.length()<=500 && path.matches("/?files/[\\p{L}\\p{N}_@./-]+") && !path.contains(".."),HttpStatus.BAD_REQUEST,"答题图片地址无效");
                safeImages.add(path);
            }
            if(answer.isEmpty() && images.isEmpty()) continue;
            AnswerSheetItem saved=new AnswerSheetItem();saved.setAnswer(canonical(answer,q.getQuestionTypeId()));
            saved.setPoint(q.getQuestionPoint());saved.setQuestion_type_id(q.getQuestionTypeId());saved.setImages(safeImages);result.put(q.getQuestionId(),saved);
        }
        return result;
    }
    public static String canonical(String text,int type) {
        String result=Objects.toString(text,"").trim();
        if(type==2) {result=result.replaceAll("[,，\\s]","");return result.chars().distinct().sorted().collect(StringBuilder::new,StringBuilder::appendCodePoint,StringBuilder::append).toString();}
        return result;
    }
    @SuppressWarnings("unchecked")
    List<QuestionQueryResult> questions(String content) {
        check(content!=null && content.length()<=2000000 && !content.isBlank(),HttpStatus.CONFLICT,"试卷内容为空");
        List<QuestionQueryResult> list=Object2Xml.toBean(content,List.class);
        check(list.size()<=1000 && !list.isEmpty(),HttpStatus.CONFLICT,"试卷题量无效，请联系管理员");return list;
    }
    private static void check(boolean ok,HttpStatus status,String message) {if(!ok)throw new ResponseStatusException(status,message);}
}
