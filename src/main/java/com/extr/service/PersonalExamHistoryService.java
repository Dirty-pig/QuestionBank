package com.extr.service;

import com.extr.controller.domain.QuestionQueryResult;
import com.extr.domain.exam.ExamHistory;
import com.extr.domain.exam.MemberExamState;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PersonalExamHistoryService {
    private static final int PAGE_SIZE = 12;
    private static final int TREND_LIMIT = 12;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final String VISIBLE = """
        from et_user_exam_history h join et_exam_paper p on p.id=h.exam_paper_id
        where h.user_id=? and h.submit_time is not null
          and not exists(select 1 from et_exam_summary r where r.history_id=h.id and r.grade_status='returned')
          and not exists(
            select 1 from et_exam_audience a where a.paper_id=h.exam_paper_id
              and not exists(select 1 from et_exam_participant m where m.paper_id=a.paper_id and m.user_id=h.user_id))
        """;
    private static final String PULL = """
        select h.id,h.exam_paper_id,h.point_get,h.submit_time,
            case when length(h.content)<=2000000 then h.content else null end content,
            case when length(h.answer_sheet)<=2000000 then h.answer_sheet else null end answer_sheet,
            p.name,p.paper_type,p.total_point,p.pass_point,
            coalesce(s.grade_status,'legacy') grade_status,g.initial_total,g.initial_pass,
            c.raw_total snapshot_total,c.raw_pass snapshot_pass
        """ + VISIBLE.replace("where h.user_id=?", """
            left join et_exam_summary s on s.history_id=h.id
            left join et_exam_score_policy g on g.paper_id=p.id and g.enabled=1
            left join et_exam_analysis_attempt c on c.history_id=h.id
                and c.grade_version=coalesce(s.version,-1) and c.grade_status=coalesce(s.grade_status,'legacy')
            where h.user_id=?
            """);
    private static final String ORDER = " order by h.submit_time desc,h.id desc";
    private static final String FINAL = " and coalesce(s.grade_status,'legacy') in ('complete','legacy')";
    private final JdbcTemplate db;
    private final MemberExamService exams;

    public PersonalExamHistoryService(JdbcTemplate db, MemberExamService exams) {
        this.db = db;
        this.exams = exams;
    }

    public record Entry(int historyId, int paperId, String name, String paperType, Instant submittedAt,
                        String status, boolean scaled, BigDecimal grade, BigDecimal raw, BigDecimal maximum,
                        BigDecimal passRate, BigDecimal rate) {}
    public record HistoryPage(List<Entry> items, int page, int pages, int total, Entry suggested) {}
    public record Topic(String name, BigDecimal earned, BigDecimal maximum, BigDecimal missed,
                        BigDecimal lossRate, int exams, int lossExams) {}
    public record Report(Entry entry, List<Topic> topics, int missingQuestions, boolean answerAvailable) {}
    public record Trends(List<Entry> exams, List<Topic> topics, int limit) {}
    private record Row(ExamHistory history, String name, String type, String gradeStatus, BigDecimal raw,
                       BigDecimal paperTotal, Integer paperPass, ExamScoreService.Policy policy,
                       BigDecimal snapshotTotal, Integer snapshotPass) {}

    public HistoryPage history(int user, int page) {
        int total = db.queryForObject("select count(*) " + VISIBLE, Integer.class, user);
        int pages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int actual = Math.min(pages, Math.max(1, page));
        var entries = db.query(PULL + ORDER + " limit ? offset ?", this::row, user, PAGE_SIZE, (actual - 1) * PAGE_SIZE)
                .stream().map(value -> summarize(value, false).entry()).toList();
        Entry suggested = entries.stream().filter(item -> item.grade() != null).findFirst().orElse(null);
        if (actual == 1 && suggested == null && total > PAGE_SIZE) {
            var latestFinal = db.query(PULL + FINAL + ORDER + " limit 1", this::row, user);
            if (!latestFinal.isEmpty()) suggested = summarize(latestFinal.get(0), false).entry();
        }
        return new HistoryPage(entries, actual, pages, total, suggested);
    }

    public Report report(int user, int historyId) {
        var rows = db.query(PULL + " and h.id=?", this::row, user, historyId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "答卷记录不存在");
        return summarize(rows.get(0), true);
    }

    public Trends trends(int user, String paperType) {
        if (!List.of("1","2","3").contains(paperType))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "试卷类型无效");
        var recent = db.query(PULL + FINAL + " and p.paper_type=?" + ORDER + " limit ?", this::row, user, paperType, TREND_LIMIT);
        var entries = new ArrayList<Entry>();
        Map<String, Topic> topics = new HashMap<>();
        for (int i = recent.size() - 1; i >= 0; i--) {
            var report = summarize(recent.get(i), true);
            if (report.entry().rate() == null) continue;
            entries.add(report.entry());
            for (var topic : report.topics()) {
                topics.merge(topic.name(), topic, (a,b) -> topic(a.name(), a.earned().add(b.earned()),
                        a.maximum().add(b.maximum()), a.exams() + b.exams(), a.lossExams() + b.lossExams()));
            }
        }
        return new Trends(entries, topics.values().stream()
                .sorted(Comparator.comparing(Topic::lossRate).reversed().thenComparing(Topic::name)).toList(), TREND_LIMIT);
    }

    private Row row(ResultSet rs, int index) throws SQLException {
        var h = new ExamHistory();
        h.setHistId(rs.getInt("id"));
        h.setExamPaperId(rs.getInt("exam_paper_id"));
        h.setSubmitTime(rs.getTimestamp("submit_time"));
        h.setContent(rs.getString("content"));
        h.setAnswerSheet(rs.getString("answer_sheet"));
        BigDecimal raw = rs.getObject("point_get") == null ? null : finite(rs.getFloat("point_get"));
        if (raw != null) h.setPointGet(raw.floatValue());
        var initial = rs.getBigDecimal("initial_total");
        var policy = initial == null ? null : new ExamScoreService.Policy(true, initial, rs.getInt("initial_pass"));
        return new Row(h, rs.getString("name"), rs.getString("paper_type"), rs.getString("grade_status"),
                raw, rs.getBigDecimal("total_point"), integer(rs,"pass_point"), policy,
                rs.getBigDecimal("snapshot_total"), integer(rs,"snapshot_pass"));
    }

    private Report summarize(Row row, boolean detail) {
        var h = row.history();
        boolean graded = "complete".equals(row.gradeStatus()) || "legacy".equals(row.gradeStatus());
        Object sheet = detail || row.snapshotTotal() == null
                ? ExamAnalysisService.parse(h.getAnswerSheet(), Object.class) : null;
        MemberExamState state = sheet instanceof MemberExamState member ? member : null;
        BigDecimal maximum = state == null ? row.snapshotTotal() : finite(state.total);
        var questions = detail || !positive(maximum) ? ExamAnalysisService.questions(h.getContent()) : List.<QuestionQueryResult>of();
        if (!positive(maximum)) {
            maximum = questions.stream().map(q -> finite(q.getQuestionPoint())).filter(PersonalExamHistoryService::positive)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        if (!positive(maximum)) maximum = positive(row.paperTotal()) ? row.paperTotal() : null;
        Integer pass = state != null ? Integer.valueOf(state.passPoint)
                : row.snapshotPass() != null ? row.snapshotPass() : row.paperPass();
        BigDecimal raw = graded && row.raw() != null && row.raw().signum() >= 0 ? row.raw() : null;
        boolean valid = raw != null && maximum != null && raw.compareTo(maximum) <= 0;
        // A legacy raw grade can still be displayed when no usable scale survived.
        BigDecimal grade = row.policy() == null ? raw : valid ? ratio(raw, maximum) : null;
        BigDecimal rate = valid ? ratio(raw, maximum) : null;
        BigDecimal passRate = row.policy() != null ? row.policy().percent()
                : maximum != null && pass != null && pass >= 0 ? ratio(BigDecimal.valueOf(pass),maximum) : null;
        var basis = valid && (row.policy() != null || passRate != null)
                ? new ExamScoreService.Basis(row.policy(),maximum,pass == null ? 0 : pass) : null;
        String status = !graded ? "pending" : basis == null ? "unavailable" : basis.passed(raw) ? "passed" : "failed";
        String name = state != null && state.name != null && !state.name.isBlank() ? state.name : row.name();
        var entry = new Entry(h.getHistId(), h.getExamPaperId(), name, row.type(), h.getSubmitTime().toInstant(),
                status, row.policy() != null, grade, raw, maximum, passRate, rate);
        var answers = detail ? ExamAnalysisService.answers(sheet) : null;
        boolean available = detail && answers != null && !questions.isEmpty();
        if (!available || !graded) return new Report(entry, List.of(), detail && graded ? questions.size() : 0, available);
        var marks = exams.reportGrades(h,questions,new HashMap<>(answers)).questions();
        Map<String, Topic> topics = new HashMap<>();
        int missing = 0;
        for (var question : questions) {
            var mark = marks.get(question.getQuestionId());
            BigDecimal full = finite(question.getQuestionPoint());
            if (mark == null || mark.earned() == null || !positive(full) || mark.earned().signum() < 0
                    || mark.earned().compareTo(full) > 0) { missing++; continue; }
            String label = question.getPointName();
            if (label == null || label.isBlank()) label = "未分类";
            topics.merge(label, topic(label,mark.earned(),full,1,mark.earned().compareTo(full)<0?1:0),
                    (a,b) -> topic(a.name(),a.earned().add(b.earned()),a.maximum().add(b.maximum()),1,
                            Math.max(a.lossExams(), b.lossExams())));
        }
        return new Report(entry, topics.values().stream()
                .sorted(Comparator.comparing(Topic::missed).reversed().thenComparing(Topic::name)).toList(), missing, available);
    }

    private static Topic topic(String name, BigDecimal earned, BigDecimal maximum, int exams, int lossExams) {
        var missed = maximum.subtract(earned);
        return new Topic(name,earned,maximum,missed,ratio(missed,maximum),exams,lossExams);
    }
    private static BigDecimal ratio(BigDecimal value, BigDecimal total) {
        return value.multiply(HUNDRED).divide(total,2,RoundingMode.HALF_UP);
    }
    private static BigDecimal finite(float value) {
        return Float.isFinite(value) ? ExamScoreService.decimal(value) : null;
    }
    private static boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
    private static Integer integer(ResultSet rs, String label) throws SQLException {
        return rs.getObject(label) instanceof Number value ? value.intValue() : null;
    }
}
