package com.extr.service;

import com.extr.controller.domain.QuestionQueryResult;
import com.extr.controller.domain.SelfAssessment.*;
import com.extr.persistence.PaperAssemblyMapper;
import com.extr.security.UserInfo;
import com.extr.util.xml.Object2Xml;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SelfAssessmentService {
    public static final int PASSES_REQUIRED = 3;
    private static final BigDecimal PASS_RATE = new BigDecimal("0.70");
    private static final int MIN_QUESTIONS = 15;
    private static final int MAX_QUESTIONS = 20;
    private static final TypeReference<Map<Integer,String>> ANSWERS = new TypeReference<>() {};
    private final JdbcTemplate db;
    private final PaperAssemblyMapper assembly;
    private final CategoryAccessService access;
    private final SelfAssessmentApplications applications;
    private final ObjectMapper json;

    public SelfAssessmentService(JdbcTemplate db, PaperAssemblyMapper assembly, CategoryAccessService access,
                                 SelfAssessmentApplications applications, ObjectMapper json) {
        this.db = db;
        this.assembly = assembly;
        this.access = access;
        this.applications = applications;
        this.json = json;
    }

    private record Stored(Attempt attempt, String paper, String answers, int revision) {}
    private record Past(int attemptId, String outcome) {}
    private record Draw(int id, String source) {}

    @Transactional(readOnly = true)
    public Overview overview(UserInfo user) {
        int userId = user.getUserid();
        var fields = access.access(userId).fields();
        Map<Integer, String> bankNames = new LinkedHashMap<>();
        fields.forEach(field -> bankNames.put(field.fieldId(), field.fieldName()));
        Map<Integer, List<Bank>> stageBanks = new HashMap<>();
        if (!fields.isEmpty()) {
            for (var row : assembly.selfAssessmentBanks(new ArrayList<>(bankNames.keySet()))) {
                stageBanks.computeIfAbsent(row.stageId(), ignored -> new ArrayList<>())
                        .add(new Bank(row.fieldId(), bankNames.get(row.fieldId()), row.questionCount()));
            }
        }
        Map<Integer, Integer> passed = new HashMap<>();
        db.query("select stage_id,count(*) from et_self_assessment_attempt where user_id=? and submitted_at is not null and passed=1 group by stage_id",
                rs -> { passed.put(rs.getInt(1), rs.getInt(2)); }, userId);
        Map<Integer, Attempt> active = new HashMap<>();
        for (var attempt : db.query("select * from et_self_assessment_attempt where user_id=? and submitted_at is null order by id desc",
                SelfAssessmentService::attempt, userId)) {
            active.putIfAbsent(attempt.stageId(), attempt);
        }
        var requests = applications.forMember(userId);
        var stages = assembly.stages().stream()
                .map(stage -> new Stage(stage.id(), stage.name(), stageBanks.getOrDefault(stage.id(), List.of()),
                        passed.getOrDefault(stage.id(), 0), active.get(stage.id()), requests.get(stage.id())))
                .filter(stage -> !stage.banks().isEmpty() || stage.active() != null
                        || stage.passCount() > 0 || stage.application() != null)
                .toList();
        var recent = db.query("select * from et_self_assessment_attempt where user_id=? and submitted_at is not null order by id desc limit 20",
                SelfAssessmentService::attempt, userId);
        return new Overview(stages, recent, PASSES_REQUIRED);
    }

    @Transactional
    public Attempt start(UserInfo user, Start input) {
        require(input != null && input.stageId() > 0 && input.fieldId() > 0,
                HttpStatus.BAD_REQUEST, "请选择阶段和题库");
        int userId = user.getUserid();
        access.lockUser(userId);
        var ongoing = db.query("""
                select * from et_self_assessment_attempt where user_id=? and stage_id=? and submitted_at is null
                order by id desc limit 1
                """, SelfAssessmentService::attempt, userId, input.stageId());
        if (!ongoing.isEmpty()) {
            requireBank(userId, ongoing.get(0).fieldId());
            return ongoing.get(0);
        }
        var bank = requireBank(userId, input.fieldId());
        require(assembly.stages().stream().anyMatch(stage -> stage.id() == input.stageId()),
                HttpStatus.BAD_REQUEST, "阶段不存在或已停用");
        var pool = assembly.selfAssessmentPool(input.stageId(), input.fieldId());
        require(pool.size() >= MIN_QUESTIONS, HttpStatus.CONFLICT, "这个阶段的所选题库不足15道可自动判分的题，请换一个题库");

        var draw = drawQuestions(pool, past(userId, input.stageId()));
        var ids = draw.stream().map(Draw::id).toList();
        Map<Integer, QuestionQueryResult> questions = new HashMap<>();
        assembly.selfAssessmentQuestions(input.stageId(), input.fieldId(), ids)
                .forEach(question -> questions.put(question.getQuestionId(), question));
        require(questions.keySet().containsAll(ids), HttpStatus.CONFLICT, "题库刚刚更新，请重新组卷");
        var paper = ids.stream().map(questions::get).toList();
        BigDecimal total = paper.stream().map(SelfAssessmentService::points).reduce(BigDecimal.ZERO, BigDecimal::add);
        var xml = Object2Xml.toXml(new ArrayList<>(paper));
        long now = System.currentTimeMillis();
        var key = new GeneratedKeyHolder();
        db.update(conn -> {
            var statement = conn.prepareStatement("""
                    insert into et_self_assessment_attempt
                      (user_id,stage_id,field_id,bank_name,paper_xml,answers_json,total_points,created_at)
                    values (?,?,?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setInt(1, userId);
            statement.setInt(2, input.stageId());
            statement.setInt(3, input.fieldId());
            statement.setString(4, bank.fieldName());
            statement.setString(5, xml);
            statement.setString(6, "{}");
            statement.setBigDecimal(7, total);
            statement.setLong(8, now);
            return statement;
        }, key);
        int id = Objects.requireNonNull(key.getKey()).intValue();
        db.batchUpdate("insert into et_self_assessment_item(attempt_id,question_id,source) values (?,?,?)",
                draw.stream().map(item -> new Object[]{id, item.id(), item.source()}).toList());
        return new Attempt(id, input.stageId(), input.fieldId(), bank.fieldName(), now, null, total, null, false);
    }

    private Map<Integer, Past> past(int userId, int stageId) {
        Map<Integer, Past> result = new HashMap<>();
        db.query("""
                select i.question_id,i.outcome,latest.attempt_id
                from (
                  select i.question_id,max(a.id) attempt_id
                  from et_self_assessment_attempt a join et_self_assessment_item i on i.attempt_id=a.id
                  where a.user_id=? and a.stage_id=? and a.submitted_at is not null
                  group by i.question_id
                ) latest join et_self_assessment_item i
                  on i.attempt_id=latest.attempt_id and i.question_id=latest.question_id
                """, rs -> { result.put(rs.getInt(1), new Past(rs.getInt(3), rs.getString(2))); }, userId, stageId);
        return result;
    }

    private List<Draw> drawQuestions(List<Integer> pool, Map<Integer, Past> past) {
        var random = ThreadLocalRandom.current();
        int size = random.nextInt(MIN_QUESTIONS, Math.min(MAX_QUESTIONS, pool.size()) + 1);
        var shuffled = new ArrayList<>(pool);
        Collections.shuffle(shuffled, random);
        var fresh = shuffled.stream().filter(id -> !past.containsKey(id)).toList();
        var mistakes = shuffled.stream().filter(id -> past.containsKey(id) && !"correct".equals(past.get(id).outcome()))
                .sorted(Comparator.comparingInt((Integer id) -> past.get(id).attemptId()).reversed()).toList();
        Map<Integer, String> selected = new LinkedHashMap<>();
        take(selected, mistakes, "wrong", fresh.isEmpty() ? size : size - 1);
        take(selected, fresh, "new", size);
        var seen = shuffled.stream().filter(past::containsKey)
                .sorted(Comparator.comparingInt(id -> past.get(id).attemptId())).toList();
        take(selected, seen, "revisit", size);
        var draw = new ArrayList<>(selected.entrySet().stream()
                .map(item -> new Draw(item.getKey(), item.getValue())).toList());
        Collections.shuffle(draw, random);
        return draw;
    }

    private void take(Map<Integer, String> selected, List<Integer> pool, String source, int target) {
        for (int id : pool) {
            if (selected.size() >= target) return;
            selected.putIfAbsent(id, source);
        }
    }

    @Transactional(readOnly = true)
    public Sheet get(UserInfo user, int id, String baseUrl) {
        return sheet(owned(user, id), baseUrl);
    }

    @Transactional
    public Sheet save(UserInfo user, int id, Answers input, boolean submit, String baseUrl) {
        access.lockUser(user.getUserid());
        var stored = owned(user, id);
        if (stored.attempt().submittedAt() != null) {
            require(submit, HttpStatus.CONFLICT, "这份自考答卷已提交");
            return sheet(stored, baseUrl);
        }
        require(input != null && input.revision() != null && input.answers() != null
                        && input.answers().size() <= MAX_QUESTIONS, HttpStatus.BAD_REQUEST, "答卷数据无效");
        require(input.revision() == stored.revision(), HttpStatus.CONFLICT, "答卷已在其他页面更新，请重新打开后继续");
        var paper = paper(stored);
        Set<Integer> ids = new HashSet<>();
        paper.forEach(question -> ids.add(question.getQuestionId()));
        Map<Integer, String> answers = new LinkedHashMap<>();
        for (var entry : input.answers().entrySet()) {
            String value = entry.getValue();
            require(ids.contains(entry.getKey()) && value != null && value.length() <= 4096,
                    HttpStatus.BAD_REQUEST, "答卷包含无效题目或答案过长");
            if (!value.isBlank()) answers.put(entry.getKey(), value.trim());
        }
        if (submit) {
            BigDecimal earned = BigDecimal.ZERO;
            List<Object[]> outcomes = new ArrayList<>(paper.size());
            for (var question : paper) {
                String outcome = outcome(question, answers.get(question.getQuestionId()));
                if ("correct".equals(outcome)) earned = earned.add(points(question));
                outcomes.add(new Object[]{outcome, id, question.getQuestionId()});
            }
            boolean passed = earned.compareTo(stored.attempt().totalPoints().multiply(PASS_RATE)) >= 0;
            db.batchUpdate("update et_self_assessment_item set outcome=? where attempt_id=? and question_id=?", outcomes);
            db.update("""
                    update et_self_assessment_attempt set answers_json=?,revision=revision+1,submitted_at=?,earned_points=?,passed=?
                    where id=?
                    """, encode(answers), System.currentTimeMillis(), earned, passed ? 1 : 0, id);
        } else {
            db.update("update et_self_assessment_attempt set answers_json=?,revision=revision+1 where id=?", encode(answers), id);
        }
        return sheet(owned(user, id), baseUrl);
    }

    private static String outcome(QuestionQueryResult question, String answer) {
        int type = question.getQuestionTypeId();
        String supplied = MemberExamService.canonical(answer, type);
        if (supplied.isEmpty()) return "blank";
        return supplied.equals(MemberExamService.canonical(question.getAnswer(), type)) ? "correct" : "wrong";
    }

    private Sheet sheet(Stored stored, String baseUrl) {
        Map<Integer, String> outcomes = new HashMap<>();
        Map<String, Integer> sources = new HashMap<>();
        db.query("select question_id,source,outcome from et_self_assessment_item where attempt_id=?",
                rs -> { sources.merge(rs.getString(2), 1, Integer::sum); outcomes.put(rs.getInt(1), rs.getString(3)); },
                stored.attempt().id());
        List<Item> items = paper(stored).stream().map(question -> view(question, outcomes, baseUrl)).toList();
        return new Sheet(stored.attempt(), stored.revision(), items, decode(stored.answers()), sources);
    }

    @SuppressWarnings("unchecked")
    private static Item view(QuestionQueryResult question, Map<Integer, String> outcomes, String baseUrl) {
        var rendered = MemberExamService.answerableQuestion(question, baseUrl);
        String outcome = outcomes.get(question.getQuestionId());
        return new Item((Map<String,Object>) rendered.get("question"), (String) rendered.get("html"), outcome,
                outcome == null ? null : "correct".equals(outcome) ? points(question) : BigDecimal.ZERO);
    }

    @SuppressWarnings("unchecked")
    private static List<QuestionQueryResult> paper(Stored stored) {
        return Object2Xml.toBean(stored.paper(), List.class);
    }

    private Stored owned(UserInfo user, int id) {
        var rows = db.query("select * from et_self_assessment_attempt where id=? and user_id=?",
                (rs, row) -> new Stored(attempt(rs, row), rs.getString("paper_xml"), rs.getString("answers_json"),
                        rs.getInt("revision")), id, user.getUserid());
        require(!rows.isEmpty(), HttpStatus.NOT_FOUND, "自考答卷不存在");
        requireBank(user.getUserid(), rows.get(0).attempt().fieldId());
        return rows.get(0);
    }

    private CategoryAccessService.Field requireBank(int userId, int fieldId) {
        return access.access(userId).fields().stream().filter(field -> field.fieldId() == fieldId).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "没有该题库权限，请联系管理员"));
    }

    private static Attempt attempt(ResultSet row, int ignored) throws SQLException {
        return new Attempt(row.getInt("id"), row.getInt("stage_id"), row.getInt("field_id"), row.getString("bank_name"),
                row.getLong("created_at"), row.getObject("submitted_at", Long.class), row.getBigDecimal("total_points"),
                row.getBigDecimal("earned_points"), row.getInt("passed") == 1);
    }

    private static BigDecimal points(QuestionQueryResult question) {
        return new BigDecimal(Float.toString(question.getQuestionPoint()));
    }

    private String encode(Map<Integer, String> answers) {
        try { return json.writeValueAsString(answers); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot store self-assessment answers", error); }
    }

    private Map<Integer, String> decode(String answers) {
        try { return json.readValue(answers, ANSWERS); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot read self-assessment answers", error); }
    }

    static void require(boolean condition, HttpStatus status, String message) {
        if (!condition) throw new ResponseStatusException(status, message);
    }
}
