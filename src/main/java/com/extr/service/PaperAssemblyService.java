package com.extr.service;

import static com.extr.controller.domain.PaperAssembly.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.extr.controller.domain.QuestionQueryResult;
import com.extr.domain.exam.ExamPaper;
import com.extr.domain.question.QuestionContent;
import com.extr.persistence.ExamPaperMapper;
import com.extr.persistence.PaperAssemblyMapper;
import com.extr.util.xml.Object2Xml;

@Service
public class PaperAssemblyService {
    public static final long TTL_MILLIS = 30 * 60 * 1000L;
    private static final Semaphore GENERATORS = new Semaphore(4);
    private final PaperAssemblyMapper mapper;
    private final ExamPaperMapper papers;
    private final ExamScoreService scores;
    public PaperAssemblyService(PaperAssemblyMapper mapper, ExamPaperMapper papers, ExamScoreService scores) {
        this.mapper = mapper; this.papers = papers; this.scores = scores;
    }
    public record Point(String name, int amount) { }
    public record Category(String name, int amount, List<Point> points) { }
    public static final class Context {
        public final int owner;
        public final long created = System.currentTimeMillis();
        public final String id = UUID.randomUUID().toString();
        public final Config config;
        public List<Item> items;
        public int revision;
        public Integer savedId;
        public boolean exhausted;
        public int excluded;
        public List<Integer> candidateCounts = List.of(0, 0, 0);
        public List<String> names = List.of("选择题", "填空题", "简答题");
        Context(int owner, Config config, List<Item> items) {
            this.owner = owner; this.config = config; this.items = items;
        }
    }

    public List<Category> categories() {
        Map<String, Map<String, Integer>> values = new LinkedHashMap<>();
        for (CategoryRow row : mapper.categories())
            values.computeIfAbsent(row.getField(), k -> new LinkedHashMap<>()).put(row.getPoint(), row.getAmount());
        List<Category> result = new ArrayList<>();
        values.forEach((field, points) -> result.add(new Category(field, points.getOrDefault("", 0),
                points.entrySet().stream().filter(p -> !p.getKey().isEmpty())
                        .map(p -> new Point(p.getKey(), p.getValue())).toList())));
        return result;
    }

    public List<Stage> stages() { return mapper.stages(); }

    private Map<String, String> stageNames() {
        Map<String, String> names = new LinkedHashMap<>();
        stages().forEach(s -> names.put(Integer.toString(s.id()), s.name()));
        return names;
    }

    public Config validate(Config c) {
        require(c != null, "请填写组卷配置");
        require(c.name() != null && !c.name().isBlank() && c.name().trim().length() <= 40, "试卷名称须为 1～40 个字符");
        units(c.total());
        require(c.passPoint() >= 0 && BigDecimal.valueOf(c.passPoint()).compareTo(c.total()) <= 0, "及格分数必须在 0 和总分之间");
        require(c.duration() > 0 && c.duration() <= 1440, "考试时间须为 1～1440 分钟的整数");
        require(List.of("1", "2", "3").contains(c.paperType()), "请选择有效试卷类型");
        String mode = c.ratioMode() == null ? "type" : c.ratioMode();
        require(List.of("type", "stage", "bank").contains(mode), "组卷比例方式无效");
        require(c.scopes() != null && !c.scopes().isEmpty() && c.scopes().size() <= 100, "请选择 1～100 个分类范围");
        Map<String, Set<String>> catalog = new HashMap<>();
        categories().forEach(f -> catalog.put(f.name(), new HashSet<>(f.points().stream().map(Point::name).toList())));
        List<Scope> scopes = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Scope s : c.scopes()) {
            require(s != null && s.field() != null && catalog.containsKey(s.field()) && seen.add(s.field()), "一级分类无效或重复，请刷新分类");
            require(s.points() != null && s.points().size() <= 100 && catalog.get(s.field()).containsAll(s.points()), "二级分类无效，请刷新分类");
            scopes.add(new Scope(s.field(), List.copyOf(new LinkedHashSet<>(s.points()))));
        }
        List<BigDecimal> ratios = List.of();
        List<Quota> quotas = List.of();
        if ("type".equals(mode)) {
            require(c.ratios() != null && c.ratios().size() == 3, "请设置三类题型的分数比例");
            validateRatios(c.ratios());
            ratios = List.copyOf(c.ratios());
        } else {
            require(c.quotas() != null && !c.quotas().isEmpty() && c.quotas().size() <= 16, "请设置 1～16 项分数比例");
            Set<String> allowed = "stage".equals(mode) ? stageNames().keySet() : seen;
            Set<String> keys = new HashSet<>();
            for (Quota quota : c.quotas())
                require(quota != null && quota.key() != null && allowed.contains(quota.key()) && keys.add(quota.key()),
                        "阶段或题库组无效、重复或未在所选范围内");
            validateRatios(c.quotas().stream().map(Quota::ratio).toList());
            quotas = List.copyOf(c.quotas());
        }
        return new Config(c.name().trim(), c.total(), c.passPoint(), c.duration(), c.paperType(),
                ratios, List.copyOf(scopes), mode, quotas, c.scaledScore(), c.aiGrading());
    }

    private static void validateRatios(List<BigDecimal> ratios) {
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal ratio : ratios) {
            require(ratio != null && ratio.scale() <= 1 && ratio.signum() >= 0 && ratio.compareTo(BigDecimal.valueOf(100)) <= 0,
                    "分数比例须为 0～100，最多一位小数");
            sum = sum.add(ratio);
        }
        require(sum.compareTo(BigDecimal.valueOf(100)) == 0, "分数比例合计必须为 100%");
    }

    private Map<Integer, Set<String>> memberships(Config config, List<Item> items) {
        if ("type".equals(config.ratioMode()) || items.isEmpty()) return Map.of();
        List<Integer> ids = items.stream().map(i -> i.question().getQuestionId()).toList();
        boolean stage = "stage".equals(config.ratioMode());
        var rows = stage ? mapper.stageMemberships(ids, config.quotas().stream().map(q -> Integer.valueOf(q.key())).toList())
                : mapper.bankMemberships(ids, config.scopes().stream()
                    .filter(s -> config.quotas().stream().anyMatch(q -> q.key().equals(s.field()))).toList());
        Map<Integer, Set<String>> result = new HashMap<>();
        for (Membership row : rows) result.computeIfAbsent(row.questionId(), id -> new HashSet<>())
                .add(stage ? row.bucket().trim() : row.bucket());
        return result;
    }

    private static boolean fitsGroup(Item original, Item next, Map<Integer, Set<String>> membership) {
        return original.ratioGroup() == null
                || membership.getOrDefault(next.question().getQuestionId(), Set.of()).contains(original.ratioGroup());
    }

    public Context generate(Config input, int owner) {
        if (!GENERATORS.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "当前组卷任务较多，请稍后重试");
        try {
            Config config = validate(input);
            List<QuestionQueryResult> raw = mapper.candidates(config.scopes());
            checkPoolSize(raw);
            List<Item> pool = parse(raw);
            int excluded = raw.size() - pool.size();
            long seed = UUID.randomUUID().getMostSignificantBits();
            if (!"type".equals(config.ratioMode())) {
                var membership = memberships(config, pool);
                var result = PaperQuotaSolver.solve(pool, membership, config.quotas(), units(config.total()), seed);
                Context context = new Context(owner, config, new ArrayList<>(result.items()));
                context.exhausted = result.exhausted();
                context.excluded = excluded;
                Map<String, String> labels = "stage".equals(config.ratioMode()) ? stageNames() : Map.of();
                context.names = config.quotas().stream().map(q -> labels.getOrDefault(q.key(), q.key())).toList();
                context.candidateCounts = config.quotas().stream().map(q ->
                        (int) membership.values().stream().filter(keys -> keys.contains(q.key())).count()).toList();
                return context;
            }
            double[] ratios = config.ratios().stream().mapToDouble(BigDecimal::doubleValue).toArray();
            var result = PaperScoreSolver.solve(pool.stream().map(Item::question).toList(), units(config.total()), ratios,
                    seed);
            Map<Integer, Item> lookup = new HashMap<>();
            pool.forEach(i -> lookup.put(i.question().getQuestionId(), i));
            Context context = new Context(owner, config, new ArrayList<>(result.questions().stream()
                    .map(q -> lookup.get(q.getQuestionId())).toList()));
            context.exhausted = result.exhausted(); context.excluded = excluded;
            context.candidateCounts = java.util.stream.IntStream.range(0, 3).mapToObj(g ->
                    (int) pool.stream().filter(i -> PaperScoreSolver.group(i.question().getQuestionTypeId()) == g).count()).toList();
            return context;
        } finally { GENERATORS.release(); }
    }

    public Preview preview(Context ctx) {
        BigDecimal total = BigDecimal.ZERO;
        boolean type = "type".equals(ctx.config.ratioMode());
        List<BigDecimal> targets = type ? ctx.config.ratios() : ctx.config.quotas().stream().map(Quota::ratio).toList();
        Map<String, Integer> indexes = new HashMap<>();
        if (!type) for (int i = 0; i < targets.size(); i++) indexes.put(ctx.config.quotas().get(i).key(), i);
        BigDecimal[] scores = new BigDecimal[targets.size()];
        Arrays.fill(scores, BigDecimal.ZERO);
        int[] counts = new int[targets.size()];
        for (Item i : ctx.items) {
            int g = type ? PaperScoreSolver.group(i.question().getQuestionTypeId()) : indexes.get(i.ratioGroup());
            BigDecimal score = decimal(i.question().getQuestionPoint());
            scores[g] = scores[g].add(score); total = total.add(score); counts[g]++;
        }
        boolean validPaper = !ctx.items.isEmpty() && ctx.items.size() <= PaperScoreSolver.MAX_QUESTIONS
                && total.compareTo(ctx.config.total()) == 0;
        boolean valid = validPaper;
        List<Stat> stats = new ArrayList<>();
        List<String> ratioDifferences = new ArrayList<>();
        for (int g = 0; g < targets.size(); g++) {
            double ratio = total.signum() == 0 ? 0 : scores[g].doubleValue() * 100 / total.doubleValue();
            BigDecimal target = targets.get(g);
            boolean ratioMatches = Math.abs(ratio - target.doubleValue()) <= 5.000001;
            valid &= ratioMatches;
            if (!ratioMatches) {
                String actual = BigDecimal.valueOf(ratio).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
                ratioDifferences.add(ctx.names.get(g) + "实际 " + actual + "%，目标 " + target.toPlainString() + "%");
            }
            valid &= target.signum() == 0 ? counts[g] == 0 : counts[g] > 0;
            stats.add(new Stat(ctx.names.get(g), ctx.config.total().multiply(target).divide(BigDecimal.valueOf(100)), scores[g], target, ratio, counts[g]));
        }
        boolean canForceSave = validPaper && !valid;
        String code = valid ? "READY" : ctx.exhausted ? "SEARCH_LIMIT" : "ADJUST_REQUIRED";
        String message = valid ? "已满足总分与分数比例要求，可手动换题后保存草稿"
                : canForceSave ? "当前总分符合要求，分数比例或分组题量未达到预设建议。"
                : ctx.exhausted ? "达到计算上限，当前为已找到的候选方案；请缩小范围、调整配置或试卷内分值"
                : "当前候选未满足要求：目标 " + ctx.config.total() + " 分，实际 " + total + " 分；请核对各类比例、可用题量并调整配置或分值";
        if (ctx.items.isEmpty()) message = ctx.exhausted ? "达到计算上限，尚未找到候选方案，请缩小分类范围后重试"
                : "所选范围无法满足设定的总分与比例，请调整范围、总分或比例";
        else if (!ratioDifferences.isEmpty())
            message += (canForceSave ? "" : "。") + "以下项目的占比偏差超过 5 个百分点。" + String.join("。", ratioDifferences) + "。";
        List<String> missing = new ArrayList<>();
        for (int g = 0; g < targets.size(); g++) if (targets.get(g).signum() > 0 && ctx.candidateCounts.get(g) == 0) missing.add(ctx.names.get(g));
        if (!missing.isEmpty()) message += (message.endsWith("。") ? "" : "。") + "缺少可用的" + String.join("、", missing) + "。";
        return new Preview(ctx.id, ctx.revision, ctx.config, List.copyOf(ctx.items), stats, total, valid, canForceSave, code, message, ctx.excluded, ctx.candidateCounts);
    }

    public Map<String, Object> candidates(Context ctx, int questionId, boolean differentScore, String search, int page) {
        require(page > 0 && page <= 1000 && search != null && search.length() <= 100, "候选搜索参数无效");
        Item old = find(ctx, questionId);
        Set<Integer> used = new HashSet<>(ctx.items.stream().map(i -> i.question().getQuestionId()).toList());
        List<QuestionQueryResult> raw = mapper.candidates(ctx.config.scopes());
        checkPoolSize(raw);
        String query = search.toLowerCase(Locale.ROOT);
        List<Item> pool = parse(raw);
        var membership = memberships(ctx.config, pool);
        List<Item> matched = pool.stream().filter(i -> !used.contains(i.question().getQuestionId())
                && i.question().getQuestionTypeId() == old.question().getQuestionTypeId()
                && fitsGroup(old, i, membership)
                && (differentScore || decimal(i.question().getQuestionPoint()).compareTo(decimal(old.question().getQuestionPoint())) == 0)
                && (i.body().getTitle() + " " + i.question().getQuestionId()).toLowerCase(Locale.ROOT).contains(query)).toList();
        int start = Math.min(matched.size(), (page - 1) * 8);
        return Map.of("items", matched.subList(start, Math.min(matched.size(), start + 8)), "total", matched.size(), "page", page);
    }

    public Preview edit(Context ctx, Edit edit) {
        require(ctx.savedId == null, "试卷已经保存，请进入试卷详情继续编辑");
        checkRevision(ctx, edit.revision());
        Item old = find(ctx, edit.questionId());
        Item replacement;
        if (edit.replacementId() != null) {
            require(ctx.items.stream().noneMatch(i -> i.question().getQuestionId() == edit.replacementId()), "该题已在试卷中");
            List<QuestionQueryResult> raw = mapper.candidates(ctx.config.scopes());
            checkPoolSize(raw);
            List<Item> pool = parse(raw);
            replacement = pool.stream().filter(i -> i.question().getQuestionId() == edit.replacementId()).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "候选题已失效或不在原分类范围，请刷新"));
            require(replacement.question().getQuestionTypeId() == old.question().getQuestionTypeId(), "替换题目的题型必须相同");
            require(fitsGroup(old, replacement, memberships(ctx.config, List.of(replacement))), "候选题不在原比例组内");
            conflict(Objects.equals(replacement.fingerprint(), edit.fingerprint()), "候选题在查看后发生变化，请刷新候选列表");
        } else {
            units(edit.score());
            QuestionQueryResult q = Object2Xml.toBean(Object2Xml.toXml(old.question()), QuestionQueryResult.class);
            q.setQuestionPoint(edit.score().floatValue());
            replacement = new Item(q, old.body(), old.fingerprint());
        }
        ctx.items.set(ctx.items.indexOf(old), replacement.inGroup(old.ratioGroup()));
        ctx.revision++; ctx.exhausted = false;
        return preview(ctx);
    }

    @Transactional
    public int save(Context ctx, int revision, boolean ignoreRatioWarning) {
        checkRevision(ctx, revision);
        if (ctx.savedId != null) return ctx.savedId;
        Preview preview = preview(ctx);
        require(preview.canSave() || (ignoreRatioWarning && preview.canForceSave()), preview.messageInfo());
        validate(ctx.config);
        List<QuestionQueryResult> raw = mapper.candidates(ctx.config.scopes());
        checkPoolSize(raw);
        Map<Integer, Item> current = new HashMap<>();
        parse(raw).forEach(i -> current.put(i.question().getQuestionId(), i));
        var membership = memberships(ctx.config, ctx.items);
        Set<Integer> unique = new HashSet<>();
        for (Item item : ctx.items) {
            int id = item.question().getQuestionId();
            Item now = current.get(id);
            conflict(now != null && Objects.equals(now.fingerprint(), item.fingerprint()), "题目 " + id + " 在预览后被修改、删除或移出范围，请重新生成");
            conflict(fitsGroup(item, item, membership), "题目 " + id + " 已移出所选阶段或题库组，请重新生成");
            require(unique.add(id), "试卷存在重复题目");
        }
        ExamPaper paper = new ExamPaper();
        paper.setName(ctx.config.name()); paper.setDuration(ctx.config.duration());
        paper.setPass_point(ctx.config.passPoint()); paper.setTotal_point(preview.actualTotal().floatValue());
        paper.setPaper_type(ctx.config.paperType()); paper.setCreator(String.valueOf(ctx.owner));
        paper.setStatus(0); paper.setIs_subjective(ctx.items.stream().anyMatch(i -> i.question().getQuestionTypeId() == 5));
        paper.setContent(Object2Xml.toXml(new ArrayList<>(ctx.items.stream().map(Item::question).toList())));
        papers.insertExamPaper(paper);
        if (ctx.config.aiGrading()) scores.setAiGrading(paper.getId(), true);
        scores.create(paper.getId(), ctx.config.total(), ctx.config.passPoint(), ctx.config.scaledScore());
        return paper.getId();
    }

    public static void checkRevision(Context ctx, int revision) {
        conflict(ctx.revision == revision, "预览已经更新，请使用最新结果重试");
    }
    private Item find(Context ctx, int id) {
        return ctx.items.stream().filter(i -> i.question().getQuestionId() == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("当前预览中不存在该题"));
    }
    private void checkPoolSize(List<QuestionQueryResult> raw) {
        require(raw.size() <= 2000, "所选范围超过 2000 道候选题，请缩小分类范围后生成");
    }
    private List<Item> parse(List<QuestionQueryResult> raw) {
        List<Item> result = new ArrayList<>();
        for (QuestionQueryResult q : raw) try {
            units(decimal(q.getQuestionPoint()));
            if (q.getContent().length() > 100_000) continue;
            QuestionContent body = Object2Xml.toBean(q.getContent(), QuestionContent.class);
            if (body.getTitle() == null || Jsoup.parse(body.getTitle()).text().isBlank()) continue;
            if (q.getQuestionTypeId() <= 2) {
                if (body.getChoiceList() == null || body.getChoiceList().size() < 2) continue;
                ArmQuestionStandard.choiceAnswer(q.getAnswer(), body.getChoiceList());
            }
            String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Object2Xml.toXml(q).getBytes(StandardCharsets.UTF_8)));
            body.setTitle(Jsoup.clean(body.getTitle(), Safelist.basicWithImages()));
            if (body.getChoiceList() != null) body.getChoiceList().replaceAll((k, v) -> Jsoup.clean(v, Safelist.basicWithImages()));
            result.add(new Item(q, body, fingerprint));
        } catch (Exception invalid) { /* Malformed imported questions are excluded, counted in the preview. */ }
        return result;
    }
    public static int units(BigDecimal score) {
        require(score != null && score.signum() > 0 && score.compareTo(BigDecimal.valueOf(1000)) <= 0,
                "分值须大于 0 且不超过 1000 分，最多一位小数");
        try { return score.movePointRight(1).intValueExact(); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("分值最多保留一位小数"); }
    }
    public static BigDecimal decimal(float score) { return new BigDecimal(Float.toString(score)).stripTrailingZeros(); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
    private static void conflict(boolean condition, String message) {
        if (!condition) throw new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
