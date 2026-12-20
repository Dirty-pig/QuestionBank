package com.extr.service;

import com.extr.controller.domain.AnswerSheetItem;
import com.extr.controller.domain.QuestionQueryResult;
import com.extr.domain.exam.ExamHistory;
import com.extr.domain.exam.ExamPaper;
import com.extr.domain.exam.MemberExamState;
import com.extr.domain.question.QuestionContent;
import com.extr.persistence.ExamPaperMapper;
import com.extr.util.xml.Object2Xml;
import com.thoughtworks.xstream.XStreamException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ExamAnalysisService {
    private static final int BACKFILL_BATCH = 24;
    private static final int MAX_XML = 2_000_000;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    // Use the last submitted attempt by the same history ordering used elsewhere for a member.
    private static final String LATEST = """
        from et_user_exam_history h
        join (select max(id) id from et_user_exam_history
              where exam_paper_id=? and submit_time is not null group by user_id) recent on recent.id=h.id
        left join et_exam_summary s on s.history_id=h.id
        """;
    private static final String CURRENT = """
        a.history_id=h.id and a.grade_version=coalesce(s.version,-1)
          and a.grade_status=coalesce(s.grade_status,'legacy')
        """;
    private static final String FINAL = "coalesce(s.grade_status,'legacy') in ('complete','legacy')";
    private final JdbcTemplate db;
    private final ExamPaperMapper papers;
    private final MemberExamService exams;
    private final ExamScoreService scores;
    private final TransactionTemplate write;
    private final TransactionTemplate read;
    private final Semaphore backfill = new Semaphore(2);

    public ExamAnalysisService(JdbcTemplate db, ExamPaperMapper papers, MemberExamService exams,
                               ExamScoreService scores, PlatformTransactionManager transactions) {
        this.db = db;
        this.papers = papers;
        this.exams = exams;
        this.scores = scores;
        write = new TransactionTemplate(transactions);
        write.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public record Paper(String name, boolean scaledScore, BigDecimal total, BigDecimal passRate) {}
    public record Summary(Integer assigned, int submitted, int graded, int pending, int unavailable,
                          int indexing, int passed, BigDecimal mean, BigDecimal median, BigDecimal meanRate) {}
    public record Band(int from, int to, int count, int passed) {}
    public record Item(int id, int number, String title, int type, String topic, BigDecimal maximum,
                       int samples, int zero, int partial, int full, BigDecimal average, BigDecimal rate) {}
    public record Topic(String label, int questions, int samples, BigDecimal earned, BigDecimal possible,
                        BigDecimal rate, Integer lowestQuestionId) {}
    public record Result(Paper paper, Summary summary, List<Band> bands, List<Item> questions, List<Topic> topics) {}
    private record Attempt(BigDecimal raw, BigDecimal maximum, int pass, boolean complete, boolean indexed) {}
    private record Definition(int id, int number, String title, int type, String topic, BigDecimal maximum, String key) {}
    private record Totals(BigDecimal earned, BigDecimal possible, int samples, int zero, int full) {}
    private record Snapshot(String content, String answers, int version, String status) {}

    public Result analyze(int paperId) {
        ExamPaper paper = papers.getExamPaperById(paperId);
        if (paper == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "试卷不存在");
        if (!ended(paper)) throw new ResponseStatusException(HttpStatus.CONFLICT, "考试结束后可查看统计分析");
        if (backfill.tryAcquire()) {
            try {
                var missing = db.queryForList("select h.id " + LATEST + " left join et_exam_analysis_attempt a on "
                        + CURRENT + " where " + FINAL + " and a.history_id is null order by h.id limit " + BACKFILL_BATCH,
                        Integer.class, paperId);
                for (int historyId : missing) write.executeWithoutResult(transaction -> index(historyId, paper));
            } finally {
                backfill.release();
            }
        }
        return read.execute(transaction -> report(paper));
    }

    private boolean ended(ExamPaper paper) {
        if (paper.getStatus() == 2) return true;
        return paper.getStatus() == 1 && db.queryForObject("""
            select count(*) from et_exam_paper p left join et_exam_control c on c.paper_id=p.id
            left join et_exam_end e on e.paper_id=p.id
            where p.id=? and (e.paper_id is not null or c.closes_at<=?)
            """, Integer.class, paper.getId(), System.currentTimeMillis()) > 0;
    }

    private void index(int historyId, ExamPaper paper) {
        // Serialize projection refreshes. The version gate discards a projection after a later regrade.
        if (db.queryForList("select id from et_user_exam_history where id=? for update", Integer.class, historyId).isEmpty()) return;
        var rows = db.query("""
            select case when length(h.content)<=? then h.content else null end content,
                   case when length(h.answer_sheet)<=? then h.answer_sheet else null end answer_sheet,
                   coalesce(s.version,-1) grade_version, coalesce(s.grade_status,'legacy') grade_status
            from et_user_exam_history h left join et_exam_summary s on s.history_id=h.id
            where h.id=? and h.exam_paper_id=? and h.submit_time is not null
            """, (rs, i) -> new Snapshot(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4)),
                MAX_XML, MAX_XML, historyId, paper.getId());
        if (rows.isEmpty()) return;
        Snapshot snapshot = rows.get(0);
        if (!"complete".equals(snapshot.status()) && !"legacy".equals(snapshot.status())) return;
        if (db.queryForObject("""
            select count(*) from et_exam_analysis_attempt where history_id=? and grade_version=? and grade_status=?
            """, Integer.class, historyId, snapshot.version(), snapshot.status()) > 0) return;

        List<QuestionQueryResult> questions = questions(snapshot.content());
        Object sheet = parse(snapshot.answers(), Object.class);
        int pass = sheet instanceof MemberExamState state ? state.passPoint : paper.getPass_point();
        BigDecimal maximum = sheet instanceof MemberExamState state ? points(state.total) : null;
        if (maximum == null || maximum.signum() <= 0) {
            maximum = questions.stream().map(q -> points(q.getQuestionPoint())).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        if (maximum.signum() <= 0) maximum = points(paper.getTotal_point());
        Map<Integer, AnswerSheetItem> answers = answers(sheet);
        // Missing answer data cannot attest a zero; a saved empty answer map can.
        boolean trustedAnswers = answers != null;
        ExamHistory history = new ExamHistory();
        history.setHistId(historyId);
        List<Object[]> projected = new ArrayList<>();
        if (trustedAnswers && !questions.isEmpty()) {
            var grades = exams.reportGrades(history, questions, new HashMap<>(answers)).questions();
            for (var q : questions) {
                var grade = grades.get(q.getQuestionId());
                var full = points(q.getQuestionPoint());
                if (grade == null || grade.earned() == null || full == null || full.signum() <= 0
                        || grade.earned().signum() < 0 || grade.earned().compareTo(full) > 0) continue;
                projected.add(new Object[]{historyId, q.getQuestionId(), key(q), grade.earned(), full});
            }
        }
        db.update("delete from et_exam_analysis_attempt where history_id=?", historyId);
        db.update("""
            insert into et_exam_analysis_attempt(history_id,grade_version,grade_status,raw_total,raw_pass) values (?,?,?,?,?)
            """, historyId, snapshot.version(), snapshot.status(), maximum, pass);
        if (!projected.isEmpty()) db.batchUpdate("""
            insert into et_exam_analysis_score(history_id,question_id,question_key,earned,maximum) values (?,?,?,?,?)
            """, projected);
    }

    private Result report(ExamPaper paper) {
        int id = paper.getId();
        var policy = scores.policy(id);
        boolean scaled = policy != null && policy.enabled();
        BigDecimal paperTotal = points(paper.getTotal_point());
        BigDecimal passRate = scaled ? policy.percent() : rate(BigDecimal.valueOf(paper.getPass_point()), paperTotal);
        boolean roster = db.queryForObject("select count(*) from et_exam_audience where paper_id=?", Integer.class, id) > 0;
        int members = db.queryForObject("select count(*) from et_exam_participant where paper_id=?", Integer.class, id);
        Integer assigned = roster || members > 0 ? members : null;
        var attempts = db.query("""
            select h.point_get, a.raw_total, a.raw_pass, a.history_id,
                   coalesce(s.grade_status,'legacy') grade_status
            """ + LATEST + " left join et_exam_analysis_attempt a on " + CURRENT
                + " where coalesce(s.grade_status,'legacy') <> 'returned'", (rs, n) -> {
            var raw = rs.getObject(1);
            var status = rs.getString(5);
            return new Attempt(raw instanceof Number nRaw ? points(nRaw.floatValue()) : null,
                    rs.getBigDecimal(2), rs.getInt(3), "complete".equals(status) || "legacy".equals(status),
                    rs.getObject(4) != null);
        }, id);
        List<BigDecimal> finalScores = new ArrayList<>();
        BigDecimal rateSum = BigDecimal.ZERO;
        int passed = 0, pending = 0, indexing = 0, unavailable = 0;
        int[] bands = new int[10], bandPasses = new int[10];
        for (Attempt attempt : attempts) {
            if (!attempt.complete()) { pending++; continue; }
            if (!attempt.indexed()) { indexing++; continue; }
            var raw = attempt.raw();
            var total = attempt.maximum();
            if (raw == null || raw.signum() < 0 || total == null || total.signum() <= 0 || raw.compareTo(total) > 0) {
                unavailable++;
                continue;
            }
            var basis = new ExamScoreService.Basis(policy, total, attempt.pass());
            var finalScore = ExamScoreService.decimal(basis.finalScore(raw));
            finalScores.add(finalScore);
            rateSum = rateSum.add(raw.multiply(HUNDRED).divide(total, 8, RoundingMode.HALF_UP));
            int band = Math.min(9, raw.multiply(BigDecimal.TEN).divideToIntegralValue(total).intValue());
            bands[band]++;
            if (basis.passed(raw)) { passed++; bandPasses[band]++; }
        }
        int graded = finalScores.size();
        var summary = new Summary(assigned, attempts.size(), graded, pending, unavailable, indexing, passed,
                average(finalScores.stream().reduce(BigDecimal.ZERO, BigDecimal::add), graded),
                median(finalScores), average(rateSum, graded));
        List<Band> distribution = new ArrayList<>();
        for (int i = 0; i < bands.length; i++) distribution.add(new Band(i * 10, (i + 1) * 10, bands[i], bandPasses[i]));

        var totals = new HashMap<String, Totals>();
        // The same version gate excludes stale question marks and incomplete or invalid grades.
        db.query("""
            select aqs.question_key,sum(aqs.earned),sum(aqs.maximum),count(*),
              sum(case when aqs.earned=0 then 1 else 0 end),
              sum(case when aqs.earned=aqs.maximum then 1 else 0 end)
            """ + LATEST + " join et_exam_analysis_attempt a on " + CURRENT
                + """
                  join et_exam_analysis_score aqs on aqs.history_id=a.history_id
                  where h.point_get>=0 and cast(h.point_get as decimal(16,1))<=a.raw_total and a.raw_total>0 and
                  """ + " " + FINAL + " group by aqs.question_key", rs ->
                { totals.put(rs.getString(1), new Totals(rs.getBigDecimal(2), rs.getBigDecimal(3),
                        rs.getInt(4), rs.getInt(5), rs.getInt(6))); }, id);
        List<Item> items = new ArrayList<>();
        var byTopic = new LinkedHashMap<String, List<Item>>();
        var definitions = definitions(paper);
        for (Definition q : definitions) {
            Totals t = totals.getOrDefault(q.key(), new Totals(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, 0));
            var item = new Item(q.id(), q.number(), q.title(), q.type(), q.topic(), q.maximum(), t.samples(),
                    t.zero(), t.samples() - t.zero() - t.full(), t.full(), average(t.earned(), t.samples()), rate(t.earned(), t.possible()));
            items.add(item);
            byTopic.computeIfAbsent(q.topic(), ignored -> new ArrayList<>()).add(item);
        }
        var keyById = new HashMap<Integer, String>();
        definitions.forEach(q -> keyById.put(q.id(), q.key()));
        List<Topic> topics = new ArrayList<>();
        byTopic.forEach((label, rows) -> {
            BigDecimal earned = BigDecimal.ZERO, possible = BigDecimal.ZERO;
            int samples = 0;
            Item lowest = null;
            for (Item row : rows) {
                var t = totals.get(keyById.get(row.id()));
                if (t == null) continue;
                earned = earned.add(t.earned());
                possible = possible.add(t.possible());
                samples += t.samples();
                if (row.rate() != null && (lowest == null || row.rate().compareTo(lowest.rate()) < 0)) lowest = row;
            }
            topics.add(new Topic(label, rows.size(), samples, earned, possible, rate(earned, possible), lowest == null ? null : lowest.id()));
        });
        topics.sort(Comparator.comparing(Topic::rate, Comparator.nullsLast(BigDecimal::compareTo)).thenComparing(Topic::label));
        return new Result(new Paper(paper.getName(), scaled, paperTotal, passRate), summary, distribution, items, topics);
    }

    private static List<Definition> definitions(ExamPaper paper) {
        List<Definition> result = new ArrayList<>();
        int number = 0;
        for (var q : questions(paper.getContent())) {
            number++;
            BigDecimal maximum = points(q.getQuestionPoint());
            if (maximum == null || maximum.signum() <= 0) continue;
            QuestionContent body = parse(q.getContent(), QuestionContent.class);
            String title = body == null || body.getTitle() == null ? "" : body.getTitle().replaceAll("<[^>]*>", " ").strip();
            if (title.isBlank()) title = "第 " + number + " 题";
            else if (title.length() > 96) title = title.substring(0, 96) + "…";
            String topic = q.getPointName() == null || q.getPointName().isBlank() ? "未分类" : q.getPointName();
            result.add(new Definition(q.getQuestionId(), number, title, q.getQuestionTypeId(), topic, maximum, key(q)));
        }
        return result;
    }

    static List<QuestionQueryResult> questions(String xml) {
        List<?> parsed = parse(xml, List.class);
        if (parsed == null || parsed.size() > 1000) return List.of();
        List<QuestionQueryResult> rows = new ArrayList<>();
        Set<Integer> ids = new HashSet<>();
        for (Object value : parsed) {
            if (!(value instanceof QuestionQueryResult q) || q.getQuestionId() <= 0 || !ids.add(q.getQuestionId())) return List.of();
            rows.add(q);
        }
        return rows;
    }

    static Map<Integer, AnswerSheetItem> answers(Object sheet) {
        Object source = sheet instanceof MemberExamState state ? state.answers : sheet;
        if (!(source instanceof Map<?, ?> values)) return null;
        Map<Integer, AnswerSheetItem> answers = new HashMap<>();
        for (var entry : values.entrySet()) {
            if (!(entry.getKey() instanceof Integer id) || !(entry.getValue() instanceof AnswerSheetItem answer)) return null;
            answers.put(id, answer);
        }
        return answers;
    }

    private static String key(QuestionQueryResult q) {
        String value = q.getQuestionId() + "\u001f" + q.getQuestionTypeId() + "\u001f" + q.getQuestionPoint()
                + "\u001f" + Objects.toString(q.getContent(), "") + "\u001f" + Objects.toString(q.getAnswer(), "");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static <T> T parse(String xml, Class<T> type) {
        if (xml == null || xml.isBlank() || xml.length() > MAX_XML) return null;
        try { return type.cast(Object2Xml.toBean(xml, type)); }
        catch (XStreamException | ClassCastException e) { return null; }
    }

    private static BigDecimal points(float value) {
        return Float.isFinite(value) && Math.abs(value) <= 1_000_000 ? ExamScoreService.decimal(value) : null;
    }
    private static BigDecimal average(BigDecimal sum, int size) {
        return size == 0 ? null : sum.divide(BigDecimal.valueOf(size), 2, RoundingMode.HALF_UP);
    }
    private static BigDecimal rate(BigDecimal earned, BigDecimal possible) {
        return possible == null || possible.signum() <= 0 ? null : earned.multiply(HUNDRED).divide(possible, 2, RoundingMode.HALF_UP);
    }
    private static BigDecimal median(List<BigDecimal> values) {
        if (values.isEmpty()) return null;
        values.sort(BigDecimal::compareTo);
        int middle = values.size() / 2;
        return values.size() % 2 == 1 ? values.get(middle) : average(values.get(middle).add(values.get(middle - 1)), 2);
    }
}
