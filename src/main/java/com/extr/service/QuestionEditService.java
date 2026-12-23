package com.extr.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.parser.Parser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.extr.domain.question.Question;
import com.extr.domain.question.QuestionAnswerStage;
import com.extr.domain.question.QuestionContent;
import com.extr.persistence.QuestionMapper;
import com.extr.util.xml.Object2Xml;

@Service
public class QuestionEditService {
    private static final BigDecimal MAX_POINTS = BigDecimal.valueOf(1000);
    private static final int CONTENT_LIMIT = 2000;
    private static final Pattern IMAGE_PATH = Pattern.compile(
            "(?i)files/question/[\\p{L}\\p{N}_.@+ -]+/[\\p{L}\\p{N}_. -]+\\.(?:jpg|jpeg|png)");

    private final JdbcTemplate db;
    private final QuestionMapper mapper;
    private final QuestionCatalogService catalog;

    public QuestionEditService(JdbcTemplate db, QuestionMapper mapper, QuestionCatalogService catalog) {
        this.db = db;
        this.mapper = mapper;
        this.catalog = catalog;
    }

    public record Form(Long version, BigDecimal points, Float difficulty, String answer, String analysis,
            String categoryL1, String categoryL2, String stageName, String categoryL3, String authorName,
            String sourceGroup, QuestionContent questionContent) {}

    public record View(int questionId, int questionTypeId, Form values) {}

    private record Classification(String field, String point) {}

    private record Current(Question stored, QuestionContent content, Classification classification,
            String stageName, long version) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public View load(int questionId) {
        Current current = current(questionId);
        Question stored = current.stored();
        return new View(questionId, stored.getQuestion_type_id(), new Form(
                current.version(), new BigDecimal(Float.toString(stored.getPoints())), stored.getDifficulty(),
                stored.getAnswer(), stored.getAnalysis(), current.classification().field(),
                current.classification().point(), current.stageName(), stored.getCategoryL3(),
                stored.getAuthorName(), stored.getSourceGroup(), asFormContent(current.content())));
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(int questionId, int actor, Form input) throws Exception {
        require(input != null && input.version() != null, "缺少试题版本，请重新打开编辑页面");
        lock(questionId);
        Current current = current(questionId);
        if (input.version() != current.version()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "试题已被修改，请重新打开后再编辑");
        }

        Question stored = current.stored();
        int type = stored.getQuestion_type_id();
        require(type >= 1 && type <= 7, "该试题题型暂不支持编辑");
        QuestionContent content = toStoredContent(input.questionContent(), current.content(), type);
        String answer = validateAnswer(input.answer(), stored.getAnswer(), content, type);
        String analysis = plainField(input.analysis(), stored.getAnalysis(), "解析", 100_000);
        int points = validatePoints(input.points());
        String xml = sameContent(content, current.content()) ? stored.getContent() : Object2Xml.toXml(content);
        require(xml.codePointCount(0, xml.length()) <= CONTENT_LIMIT,
                "保存后的题目内容超过 2000 个字符，请缩短题干或选项");
        Float difficulty = input.difficulty();
        require(difficulty != null && Float.isFinite(difficulty) && (difficulty == stored.getDifficulty()
                || List.of(1f, 2f, 3f).contains(difficulty)), "试题难度无效");

        Classification classification = new Classification(
                bounded(input.categoryL1(), "一级分类", 64), bounded(input.categoryL2(), "二级分类", 64));
        String stage = bounded(input.stageName(), "适用阶段", 128);
        boolean classificationChanged = !classification.equals(current.classification());
        boolean stageChanged = !stage.equals(current.stageName());
        Integer pointId = null;
        Integer stageId = null;
        try {
            if (classificationChanged) {
                require(!classification.field().isBlank() && !classification.point().isBlank(), "请选择一级和二级分类");
                pointId = catalog.requirePoint(catalog.requireField(classification.field()), classification.point());
            }
            if (stageChanged) {
                require(!stage.isBlank(), "请选择适用阶段");
                stageId = catalog.requireStage(stage);
            }
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }

        String title = input.questionContent().getTitle().strip();
        String name = title.substring(0, title.offsetByCodePoints(0, Math.min(10, title.codePointCount(0, title.length()))));
        db.update("""
                update et_question set name=?, content=?, answer=?, analysis=?, points=?, difficulty=?,
                    category_l1=?, category_l2=?, category_l3=?, author_name=?, source_group=?,
                    last_modify=CURRENT_TIMESTAMP where id=?
                """,
                title.equals(formText(current.content().getTitle())) ? stored.getName() : name,
                xml, answer, analysis, points, difficulty,
                classificationChanged ? classification.field() : stored.getCategoryL1(),
                classificationChanged ? classification.point() : stored.getCategoryL2(),
                bounded(input.categoryL3(), "三级分类", 255), bounded(input.authorName(), "出题人", 255),
                bounded(input.sourceGroup(), "来源小组", 64), questionId);

        if (pointId != null) {
            mapper.deleteQuestionPointByQuestionId(questionId);
            mapper.addQuestionKnowledgePoint(questionId, pointId);
        }
        if (stageId != null) {
            mapper.deleteQuestionAnswerStageByQuestionId(questionId);
            var relation = new QuestionAnswerStage();
            relation.setQuestionId(questionId);
            relation.setStageId(stageId);
            relation.setCreator(actor);
            mapper.addQuestionAnswerStage(relation);
        }
        audit(questionId, current.version() + 1, actor, "EDIT");
    }

    // The existing classification API and the full editor serialize on the same question row.
    public void lock(int questionId) {
        if (db.queryForList("select id from et_question where id=? for update", Integer.class, questionId).isEmpty()) {
            throw missingQuestion();
        }
    }

    public void recordClassificationEdit(int questionId, int actor) {
        audit(questionId, version(questionId) + 1, actor, "CLASSIFICATION");
    }

    private void audit(int questionId, long version, int actor, String action) {
        db.update("insert into et_question_edit_audit(question_id,version,actor,action) values(?,?,?,?)",
                questionId, version, actor, action);
    }

    private long version(int questionId) {
        return db.queryForObject("select coalesce(max(version),0) from et_question_edit_audit where question_id=?",
                Long.class, questionId);
    }

    private Current current(int questionId) {
        Question stored = mapper.getQuestionByQuestionId(questionId);
        if (stored == null) {
            throw missingQuestion();
        }
        QuestionContent content;
        try {
            content = Object2Xml.toBean(stored.getContent(), QuestionContent.class);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "旧试题内容格式无法安全编辑，请先核对源题", ex);
        }
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "旧试题没有可编辑的题干内容");
        }

        List<Classification> links = db.query("""
                select f.field_name,k.point_name from et_question_2_point r
                join et_knowledge_point k on k.point_id=r.point_id
                join et_field f on f.field_id=k.field_id
                where r.question_id=? order by
                    case when f.field_name=? and k.point_name=? then 0 else 1 end,k.point_id
                """, (rs, row) -> new Classification(rs.getString(1), rs.getString(2)),
                questionId, stored.getCategoryL1(), stored.getCategoryL2());
        Classification classification = links.isEmpty()
                ? new Classification(Objects.toString(stored.getCategoryL1(), ""), Objects.toString(stored.getCategoryL2(), ""))
                : links.get(0);
        QuestionAnswerStage stage = mapper.getQuestionAnswerStageByQuestionId(questionId);
        return new Current(stored, content, classification, stage == null ? "" : stage.getStageName(), version(questionId));
    }

    private static QuestionContent asFormContent(QuestionContent stored) {
        QuestionContent result = new QuestionContent();
        result.setTitle(formText(stored.getTitle()));
        result.setTitleImg(stored.getTitleImg());
        var options = new LinkedHashMap<String, String>();
        if (stored.getChoiceList() != null) {
            stored.getChoiceList().forEach((key, value) -> options.put(key, formText(value)));
        }
        result.setChoiceList(options);
        result.setChoiceImgList(stored.getChoiceImgList());
        return result;
    }

    private static QuestionContent toStoredContent(QuestionContent input, QuestionContent original, int type) {
        require(input != null, "请填写题干");
        String title = bounded(input.getTitle(), "题干", 20_000);
        require(!title.isBlank(), "请填写题干");
        QuestionContent result = new QuestionContent();
        result.setTitle(storedText(title, original.getTitle()));
        result.setTitleImg(image(input.getTitleImg(), original.getTitleImg()));
        if (type == 1 || type == 2) {
            Map<String, String> rawOptions = input.getChoiceList();
            Map<String, String> rawImages = input.getChoiceImgList() == null ? Map.of() : input.getChoiceImgList();
            require(rawOptions != null && rawOptions.size() >= 2 && rawOptions.size() <= 26, "请选择 2 至 26 个选项");
            require(rawOptions.keySet().containsAll(rawImages.keySet()), "选项图片必须关联已有选项");
            var options = new LinkedHashMap<String, String>();
            var images = new LinkedHashMap<String, String>();
            rawOptions.forEach((key, text) -> {
                require(key != null && key.matches("[A-Z]"), "选项编号须为 A 至 Z");
                String label = bounded(text, "选项 " + key, 4000);
                String path = image(rawImages.get(key), oldOption(original.getChoiceImgList(), key));
                require(!label.isBlank() || !path.isBlank(), "请填写选项 " + key + " 或上传图片");
                options.put(key, storedText(label, oldOption(original.getChoiceList(), key)));
                if (!path.isBlank()) {
                    images.put(key, path);
                }
            });
            result.setChoiceList(options);
            result.setChoiceImgList(images.isEmpty() && original.getChoiceImgList() == null ? null : images);
        } else {
            // Preserve any legacy auxiliary content on a non-choice question.
            result.setChoiceList(original.getChoiceList());
            result.setChoiceImgList(original.getChoiceImgList());
        }
        return result;
    }

    private static String validateAnswer(String input, String previous, QuestionContent content, int type) {
        String answer = plainField(input, previous, "参考答案", type >= 5 ? 2000 : 255);
        require(!Objects.toString(answer, "").isBlank(), "请填写参考答案");
        if (type == 1 || type == 2) {
            try {
                String normalized = ArmQuestionStandard.validateChoiceAnswer(answer, content.getChoiceList());
                require(type != 1 || normalized.length() == 1, "单选题只能选择一个参考答案");
                return normalized;
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
            }
        }
        if (type == 3) {
            require(List.of("T", "F", "true", "false", "对", "错", "正确", "错误").contains(answer), "判断题答案应为正确或错误");
        }
        if (type == 4 && !Objects.equals(answer, previous)) {
            require(java.util.Arrays.stream(answer.split("\\|", -1)).noneMatch(String::isBlank), "每个填空都应填写参考答案");
        }
        return answer;
    }

    private static int validatePoints(BigDecimal points) {
        require(points != null, "请填写题目总分");
        require(points.signum() > 0 && points.compareTo(MAX_POINTS) <= 0
                && points.stripTrailingZeros().scale() <= 0, "题目总分须为 1 至 1000 的整数");
        return points.intValueExact();
    }

    private static boolean sameContent(QuestionContent edited, QuestionContent saved) {
        return Objects.equals(edited.getTitle(), saved.getTitle())
                && Objects.equals(edited.getTitleImg(), saved.getTitleImg())
                && Objects.equals(edited.getChoiceList(), saved.getChoiceList())
                && Objects.equals(edited.getChoiceImgList(), saved.getChoiceImgList())
                && optionOrder(edited).equals(optionOrder(saved));
    }

    private static List<String> optionOrder(QuestionContent content) {
        return content.getChoiceList() == null ? List.of() : List.copyOf(content.getChoiceList().keySet());
    }

    private static String oldOption(Map<String, String> options, String key) {
        return options == null ? null : options.get(key);
    }

    private static String formText(String value) {
        return value == null ? "" : Parser.unescapeEntities(value, false);
    }

    private static String storedText(String submitted, String previous) {
        return submitted.equals(formText(previous)) && previous != null ? previous : ArmQuestionStandard.escapeHtml(submitted);
    }

    private static String image(String submitted, String previous) {
        String path = Objects.toString(submitted, "").strip();
        if (path.isEmpty() || path.equals(previous)) {
            return path;
        }
        require(path.length() <= 512 && IMAGE_PATH.matcher(path).matches()
                && !List.of(path.split("/")).contains("..") && !List.of(path.split("/")).contains("."),
                "图片地址无效，请重新上传图片");
        return path;
    }

    private static String plainField(String value, String previous, String label, int max) {
        if (Objects.equals(value, previous)) {
            return previous;
        }
        String text = bounded(value, label, max);
        require(Jsoup.parseBodyFragment(text).body().children().isEmpty(), label + "请填写纯文本");
        return text;
    }

    private static String bounded(String value, String label, int max) {
        String text = Objects.toString(value, "").strip();
        require(text.length() <= max, label + "不能超过 " + max + " 字符");
        return text;
    }

    private static void require(boolean valid, String reason) {
        if (!valid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
        }
    }

    private static ResponseStatusException missingQuestion() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "试题不存在");
    }
}
