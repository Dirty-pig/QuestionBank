package com.extr.service;

import com.extr.controller.domain.QuestionQueryResult;
import com.extr.controller.domain.PaperAssembly;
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
    private static final TypeReference<List<SelectedBank>> BANKS = new TypeReference<>() {};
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
    private record Past(int attemptId, String outcome) {
        boolean marked() { return "wrong".equals(outcome) || "blank".equals(outcome); }
    }
    private record Draw(int id, String source) {}

    @Transactional(readOnly = true)
    public Overview overview(UserInfo user) {
        int userId = user.getUserid();
        var fields = access.access(userId).fields();
        var stages = assembly.stages();
        Map<Integer, Map<Integer, Set<Integer>>> memberships = new HashMap<>();
        if (!fields.isEmpty()) {
            for (var row : assembly.selfAssessmentMemberships(fields.stream().map(CategoryAccessService.Field::fieldId).toList())) {
                memberships.computeIfAbsent(row.stageId(), ignored -> new HashMap<>())
                        .computeIfAbsent(row.fieldId(), ignored -> new HashSet<>()).add(row.questionId());
            }
        }
        Map<Integer, Integer> passed = new HashMap<>();
        db.query("select stage_id,count(*) from et_self_assessment_attempt where user_id=? and submitted_at is not null and passed=1 group by stage_id",
                rs -> { passed.put(rs.getInt(1), rs.getInt(2)); }, userId);
        Map<Integer, Attempt> active = new HashMap<>();
        for (var attempt : db.query("select * from et_self_assessment_attempt where user_id=? and submitted_at is null order by id desc",
                this::attempt, userId)) {
            active.putIfAbsent(attempt.stageId(), attempt);
        }
        var requests = applications.forMember(userId);
        var past = fields.isEmpty() ? Map.<Integer, Map<Integer, Past>>of() : past(userId, null);
        List<Stage> progress = new ArrayList<>();
        for (var stage : stages) {
            Map<Integer, Set<Integer>> scope = new HashMap<>();
            for (int stageId : scopeIds(stages, stage)) {
                memberships.getOrDefault(stageId, Map.of()).forEach((fieldId, ids) ->
                        scope.computeIfAbsent(fieldId, ignored -> new HashSet<>()).addAll(ids));
            }
            var banks = fields.stream().map(field -> new Bank(field.fieldId(), field.fieldName(),
                    scope.getOrDefault(field.fieldId(), Set.of()).size())).toList();
            int passes = passed.getOrDefault(stage.id(), 0);
            int marked = 0;
            if (passes < PASSES_REQUIRED) {
                Set<Integer> available = new HashSet<>();
                scope.values().forEach(available::addAll);
                for (var item : past.getOrDefault(stage.id(), Map.of()).entrySet()) {
                    if (available.contains(item.getKey()) && item.getValue().marked()) marked++;
                }
            }
            if (!banks.isEmpty() || passes > 0 || active.containsKey(stage.id()) || requests.containsKey(stage.id())) {
                progress.add(new Stage(stage.id(), stage.name(), banks, passes, marked,
                        active.get(stage.id()), requests.get(stage.id())));
            }
        }
        var recent = db.query("select * from et_self_assessment_attempt where user_id=? and submitted_at is not null order by id desc limit 20",
                this::attempt, userId);
        return new Overview(progress, recent, PASSES_REQUIRED);
    }

    @Transactional(readOnly = true)
    public Pool pool(UserInfo user, int stageId, List<Integer> fieldIds) {
        var stageIds = requireStageScope(stageId);
        var bankIds = selectedBanks(user.getUserid(), fieldIds).stream().map(SelectedBank::fieldId).toList();
        return new Pool(assembly.selfAssessmentPoolSize(stageIds, bankIds));
    }

    @Transactional
    public Attempt start(UserInfo user, Start input) {
        require(input != null, HttpStatus.BAD_REQUEST, "请选择阶段和题库");
        int userId = user.getUserid();
        access.lockUser(userId);
        var scope = requireStageScope(input.stageId());
        var selected = selectedBanks(userId, input.fieldIds() != null ? input.fieldIds()
                : input.fieldId() == null ? List.of() : List.of(input.fieldId()));
        var bankIds = selected.stream().map(SelectedBank::fieldId).toList();
        var ongoing = db.query("""
                select * from et_self_assessment_attempt where user_id=? and stage_id=? and submitted_at is null
                order by id desc limit 1
                """, this::attempt, userId, input.stageId());
        if (!ongoing.isEmpty()) {
            selectedBanks(userId, ongoing.get(0).banks().stream().map(SelectedBank::fieldId).toList());
            return ongoing.get(0);
        }
        var pool = assembly.selfAssessmentPool(scope, bankIds);
        require(pool.size() >= MIN_QUESTIONS, HttpStatus.CONFLICT, "所选题库合计不足15道可自动判分的题，请再选题库");

        var draw = drawQuestions(pool, past(userId, input.stageId()).getOrDefault(input.stageId(), Map.of()),
                !completed(userId, input.stageId()));
        var ids = draw.stream().map(Draw::id).toList();
        Map<Integer, QuestionQueryResult> questions = new HashMap<>();
        assembly.selfAssessmentQuestions(scope, bankIds, ids)
                .forEach(question -> questions.put(question.getQuestionId(), question));
        require(questions.keySet().containsAll(ids), HttpStatus.CONFLICT, "题库刚刚更新，请重新组卷");
        var paper = ids.stream().map(questions::get).toList();
        BigDecimal total = paper.stream().map(SelfAssessmentService::points).reduce(BigDecimal.ZERO, BigDecimal::add);
        var xml = Object2Xml.toXml(new ArrayList<>(paper));
        // The previous application only authorizes field_id. It must refuse multi-bank snapshots on rollback.
        int legacyBankId = selected.size() == 1 ? bankIds.get(0) : 0;
        String bankName = selected.size() == 1 ? selected.get(0).name() : selected.size() + " 个题库";
        String bankSelection = encode(selected);
        long now = System.currentTimeMillis();
        var key = new GeneratedKeyHolder();
        db.update(conn -> {
            var statement = conn.prepareStatement("""
                    insert into et_self_assessment_attempt
                      (user_id,stage_id,field_id,bank_name,bank_selection,paper_xml,answers_json,total_points,created_at)
                    values (?,?,?,?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setInt(1, userId);
            statement.setInt(2, input.stageId());
            statement.setInt(3, legacyBankId);
            statement.setString(4, bankName);
            statement.setString(5, bankSelection);
            statement.setString(6, xml);
            statement.setString(7, "{}");
            statement.setBigDecimal(8, total);
            statement.setLong(9, now);
            return statement;
        }, key);
        int id = Objects.requireNonNull(key.getKey()).intValue();
        db.batchUpdate("insert into et_self_assessment_item(attempt_id,question_id,source) values (?,?,?)",
                draw.stream().map(item -> new Object[]{id, item.id(), item.source()}).toList());
        return new Attempt(id, input.stageId(), legacyBankId, bankName, selected, now, null, total, null, false);
    }

    private List<Integer> requireStageScope(int stageId) {
        var stages = assembly.stages();
        var stage = stages.stream().filter(item -> item.id() == stageId).findFirst().orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "阶段不存在或已停用"));
        return scopeIds(stages, stage);
    }

    private List<Integer> scopeIds(List<PaperAssembly.Stage> stages, PaperAssembly.Stage selected) {
        int index = ArmQuestionStandard.STAGES.indexOf(selected.name());
        if (index < 0) return List.of(selected.id());
        var allowed = ArmQuestionStandard.STAGES.subList(0, index + 1);
        return stages.stream().filter(stage -> allowed.contains(stage.name())).map(PaperAssembly.Stage::id).toList();
    }

    private Map<Integer, Map<Integer, Past>> past(int userId, Integer stageId) {
        Map<Integer, Map<Integer, Past>> result = new HashMap<>();
        String stageFilter = stageId == null ? "" : " and a.stage_id=?";
        db.query("""
                select latest.stage_id,i.question_id,i.outcome,latest.attempt_id
                from (
                  select a.stage_id,i.question_id,max(a.id) attempt_id
                  from et_self_assessment_attempt a join et_self_assessment_item i on i.attempt_id=a.id
                  where a.user_id=? and a.submitted_at is not null
                """ + stageFilter + """
                  group by a.stage_id,i.question_id
                ) latest join et_self_assessment_item i
                  on i.attempt_id=latest.attempt_id and i.question_id=latest.question_id
                """, rs -> { result.computeIfAbsent(rs.getInt(1), ignored -> new HashMap<>())
                        .put(rs.getInt(2), new Past(rs.getInt(4), rs.getString(3))); },
                stageId == null ? new Object[]{userId} : new Object[]{userId,stageId});
        return result;
    }

    private boolean completed(int userId, int stageId) {
        return db.queryForObject("""
                select count(*) from et_self_assessment_attempt
                where user_id=? and stage_id=? and submitted_at is not null and passed=1
                """, Integer.class, userId, stageId) >= PASSES_REQUIRED;
    }

    private List<Draw> drawQuestions(List<Integer> pool, Map<Integer, Past> past, boolean useMarks) {
        var random = ThreadLocalRandom.current();
        var shuffled = new ArrayList<>(pool);
        Collections.shuffle(shuffled, random);
        var fresh = shuffled.stream().filter(id -> !past.containsKey(id)).toList();
        var mistakes = useMarks ? shuffled.stream().filter(id -> past.containsKey(id) && past.get(id).marked())
                .sorted(Comparator.comparingInt((Integer id) -> past.get(id).attemptId()).reversed()).toList()
                : List.<Integer>of();
        int max = Math.min(MAX_QUESTIONS, pool.size());
        int min = Math.max(MIN_QUESTIONS, Math.min(max, mistakes.size() + (fresh.isEmpty() ? 0 : 1)));
        int size = random.nextInt(min, max + 1);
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
        return sheet(owned(user, id), user.getUserid(), baseUrl);
    }

    @Transactional
    public Sheet save(UserInfo user, int id, Answers input, boolean submit, String baseUrl) {
        access.lockUser(user.getUserid());
        var stored = owned(user, id);
        if (stored.attempt().submittedAt() != null) {
            require(submit, HttpStatus.CONFLICT, "这份自考答卷已提交");
            return sheet(stored, user.getUserid(), baseUrl);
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
        return sheet(owned(user, id), user.getUserid(), baseUrl);
    }

    private static String outcome(QuestionQueryResult question, String answer) {
        int type = question.getQuestionTypeId();
        String supplied = MemberExamService.canonical(answer, type);
        if (supplied.isEmpty()) return "blank";
        return supplied.equals(MemberExamService.canonical(question.getAnswer(), type)) ? "correct" : "wrong";
    }

    private Sheet sheet(Stored stored, int userId, String baseUrl) {
        Map<Integer, String> outcomes = new HashMap<>();
        Map<String, Integer> sources = new HashMap<>();
        db.query("select question_id,source,outcome from et_self_assessment_item where attempt_id=?",
                rs -> { sources.merge(rs.getString(2), 1, Integer::sum); outcomes.put(rs.getInt(1), rs.getString(3)); },
                stored.attempt().id());
        int stageId = stored.attempt().stageId();
        Map<Integer, Past> marks = stored.attempt().submittedAt() != null && !completed(userId, stageId)
                ? past(userId, stageId).getOrDefault(stageId, Map.of()) : Map.of();
        List<Item> items = paper(stored).stream().map(question -> view(question, outcomes, marks, baseUrl)).toList();
        return new Sheet(stored.attempt(), stored.revision(), items, decode(stored.answers(), ANSWERS), sources);
    }

    @SuppressWarnings("unchecked")
    private static Item view(QuestionQueryResult question, Map<Integer, String> outcomes,
                             Map<Integer, Past> marks, String baseUrl) {
        var rendered = MemberExamService.answerableQuestion(question, baseUrl);
        String outcome = outcomes.get(question.getQuestionId());
        var latest = marks.get(question.getQuestionId());
        boolean marked = outcome != null && !"correct".equals(outcome) && latest != null && latest.marked();
        return new Item((Map<String,Object>) rendered.get("question"), (String) rendered.get("html"), outcome,
                outcome == null ? null : "correct".equals(outcome) ? points(question) : BigDecimal.ZERO, marked);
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
        selectedBanks(user.getUserid(), rows.get(0).attempt().banks().stream().map(SelectedBank::fieldId).toList());
        return rows.get(0);
    }

    private List<SelectedBank> selectedBanks(int userId, List<Integer> fieldIds) {
        require(!fieldIds.isEmpty() && fieldIds.stream().allMatch(id -> id != null && id > 0),
                HttpStatus.BAD_REQUEST, "请至少选择一个题库");
        Map<Integer, String> allowed = new HashMap<>();
        access.access(userId).fields().forEach(field -> allowed.put(field.fieldId(), field.fieldName()));
        var requested = new LinkedHashSet<>(fieldIds);
        require(allowed.keySet().containsAll(requested), HttpStatus.FORBIDDEN, "没有所选题库的权限，请联系管理员");
        return requested.stream().map(id -> new SelectedBank(id, allowed.get(id))).toList();
    }

    private Attempt attempt(ResultSet row, int ignored) throws SQLException {
        int fieldId = row.getInt("field_id");
        String bankName = row.getString("bank_name");
        String selection = row.getString("bank_selection");
        var banks = selection == null ? List.of(new SelectedBank(fieldId, bankName)) : decode(selection, BANKS);
        return new Attempt(row.getInt("id"), row.getInt("stage_id"), fieldId, bankName, banks,
                row.getLong("created_at"), row.getObject("submitted_at", Long.class), row.getBigDecimal("total_points"),
                row.getBigDecimal("earned_points"), row.getInt("passed") == 1);
    }

    private static BigDecimal points(QuestionQueryResult question) {
        return new BigDecimal(Float.toString(question.getQuestionPoint()));
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot store self-assessment data", error); }
    }

    private <T> T decode(String value, TypeReference<T> type) {
        try { return json.readValue(value, type); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot read self-assessment data", error); }
    }

    static void require(boolean condition, HttpStatus status, String message) {
        if (!condition) throw new ResponseStatusException(status, message);
    }
}
