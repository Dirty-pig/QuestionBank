package com.extr.service;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class QuestionCatalogService {
    public record FieldOption(int fieldId, String fieldName, String memo, boolean state) {}
    public record PointOption(int pointId, String pointName, int fieldId, String memo, int state) {}
    public record SharedPointOption(int pointId, String pointName, String memo, int state, boolean stateConflict) {}
    public record StageOption(int stageId, String stageName, String memo, int state, boolean systemStage) {}
    public record Catalog(List<FieldOption> fields, List<PointOption> points, List<StageOption> stages,
                          List<SharedPointOption> sharedPoints) {}

    private final JdbcTemplate db;
    private final TransactionTemplate transaction;

    public QuestionCatalogService(JdbcTemplate db, PlatformTransactionManager transactionManager) {
        this.db = db;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public Catalog catalog() {
        List<FieldOption> fields = db.query(
                "select field_id,field_name,memo,state from et_field order by field_id",
                (r, n) -> new FieldOption(r.getInt(1), r.getString(2), r.getString(3), r.getBoolean(4)));
        List<PointOption> points = db.query(
                "select point_id,point_name,field_id,memo,state from et_knowledge_point order by field_id,point_id",
                (r, n) -> new PointOption(r.getInt(1), r.getString(2), r.getInt(3), r.getString(4), r.getInt(5)));
        List<StageOption> stages = db.query(
                "select stage_id,stage_name,memo,state from et_answer_stage order by stage_id",
                (r, n) -> new StageOption(r.getInt(1), r.getString(2), r.getString(3), r.getInt(4),
                        ArmQuestionStandard.STAGES.contains(r.getString(2))));
        return new Catalog(fields, points, stages, sharedPoints());
    }

    private List<SharedPointOption> sharedPoints() {
        // Group with the database's collation, matching name lookup and duplicate validation.
        return db.query("""
                select p.point_id,p.point_name,p.memo,g.minimum_state,g.maximum_state,g.present_count,g.state_count
                from et_knowledge_point p join (
                    select min(point_id) representative_id,min(state) minimum_state,max(state) maximum_state,
                           count(*) present_count,count(state) state_count
                    from et_knowledge_point group by point_name
                ) g on p.point_id=g.representative_id order by p.point_id
                """, (row, index) -> {
                    int state = row.getInt(4);
                    boolean conflict = state != row.getInt(5) || row.getLong(6) != row.getLong(7)
                            || state < 0 || state > 1;
                    return new SharedPointOption(row.getInt(1), row.getString(2), row.getString(3),
                            conflict ? -1 : state, conflict);
                });
    }

    public int requireField(String name) {
        return oneEnabledId(db.queryForList(
                "select field_id from et_field where field_name=? and state=1 for update",
                Integer.class, name), "一级分类", name);
    }

    public void requireField(int id) {
        oneEnabledId(db.queryForList("select field_id from et_field where field_id=? and state=1 for update",
                Integer.class, id), "一级分类", Integer.toString(id));
    }

    public int requirePoint(int fieldId, String name) {
        requireField(fieldId);
        List<Integer> states = db.queryForList(
                "select state from et_knowledge_point where point_name=? order by point_id for update",
                Integer.class, name);
        if (states.isEmpty() || states.stream().allMatch(state -> state != null && state == 0))
            throw new IllegalArgumentException("二级分类不存在或未启用：「" + name + "」，请到题库目录管理");
        if (states.stream().anyMatch(state -> state == null || state != 1))
            throw new IllegalArgumentException("二级分类状态不一致，请先在题库目录统一状态：「" + name + "」");
        return oneEnabledId(db.queryForList(
                "select point_id from et_knowledge_point where field_id=? and point_name=? and state=1 for update",
                Integer.class, fieldId, name), "当前题库的共享二级分类", name);
    }

    public int requireStage(String name) {
        return oneEnabledId(db.queryForList(
                "select stage_id from et_answer_stage where stage_name=? and state=1 for update",
                Integer.class, name), "适用阶段", name);
    }

    private int oneEnabledId(List<Integer> ids, String kind, String value) {
        if (ids.isEmpty()) throw new IllegalArgumentException(kind + "不存在或未启用：「" + value + "」，请到题库目录管理");
        if (ids.size() > 1) throw new IllegalArgumentException(kind + "存在重名，请先核对题库目录：「" + value + "」");
        return ids.get(0);
    }

    // Keep the monitor until the transaction commits. Parent row locks order concurrent catalog changes and imports.
    public synchronized void addField(String value, String memo) {
        String name = name(value);
        transaction.executeWithoutResult(status -> {
            lockCatalogFields();
            List<SharedPointOption> shared = consistentSharedPoints();
            rejectReference("select count(*) from et_field where field_name=?", "一级分类名称已存在", name);
            db.update("insert into et_field(field_name,memo,state) values(?,?,1)", name, memo(memo));
            int id = oneEnabledId(db.queryForList("select field_id from et_field where field_name=?",
                    Integer.class, name), "一级分类", name);
            for (SharedPointOption point : shared) {
                db.update("insert into et_knowledge_point(field_id,point_name,memo,state) values(?,?,?,?)",
                        id, point.pointName(), point.memo(), point.state());
            }
        });
    }

    public synchronized void addPoint(String value, String memo) {
        String name = name(value);
        transaction.executeWithoutResult(status -> {
            List<Integer> fields = lockCatalogFields();
            if (fields.isEmpty()) throw new IllegalArgumentException("请先创建一级分类，再添加共享二级分类");
            consistentSharedPoints();
            rejectReference("select count(*) from et_knowledge_point where point_name=?",
                    "共享二级分类名称已存在", name);
            String description = memo(memo);
            for (int fieldId : fields) {
                db.update("insert into et_knowledge_point(field_id,point_name,memo,state) values(?,?,?,1)",
                        fieldId, name, description);
            }
        });
    }

    /** Add missing bank/name pairs only. Existing identifiers, references and states stay intact. */
    public synchronized void synchronizeSharedPoints() {
        transaction.executeWithoutResult(status -> {
            List<Integer> fields = lockCatalogFields();
            List<SharedPointOption> shared = consistentSharedPoints();
            for (int fieldId : fields) {
                for (SharedPointOption point : shared) {
                    if (db.queryForObject("select count(*) from et_knowledge_point where field_id=? and point_name=?",
                            Integer.class, fieldId, point.pointName()) == 0) {
                        db.update("insert into et_knowledge_point(field_id,point_name,memo,state) values(?,?,?,?)",
                                fieldId, point.pointName(), point.memo(), point.state());
                    }
                }
            }
        });
    }

    private List<Integer> lockCatalogFields() {
        return db.queryForList("select field_id from et_field order by field_id for update", Integer.class);
    }

    private List<SharedPointOption> consistentSharedPoints() {
        db.queryForList("select point_id from et_knowledge_point order by point_id for update", Integer.class);
        List<String> duplicateNames = db.queryForList("""
                select point_name from et_knowledge_point group by field_id,point_name
                having count(*) > 1
                """, String.class);
        if (!duplicateNames.isEmpty())
            throw new IllegalArgumentException("同一题库存在重复二级分类，请先核对：「" + duplicateNames.get(0) + "」");
        List<SharedPointOption> shared = sharedPoints();
        for (SharedPointOption point : shared) {
            if (point.stateConflict() || point.state() < 0 || point.state() > 1)
                throw new IllegalArgumentException("二级分类状态不一致，请先在题库目录统一状态：「" + point.pointName() + "」");
        }
        return shared;
    }

    public synchronized void addStage(String value, String memo, int actorId) {
        String name = name(value);
        transaction.executeWithoutResult(status -> {
            rejectReference("select count(*) from et_answer_stage where stage_name=?", "适用阶段名称已存在", name);
            db.update("insert into et_answer_stage(stage_name,memo,state,creator) values(?,?,1,?)",
                    name, memo(memo), actorId);
        });
    }

    public synchronized void setState(String kind, int id, boolean enabled) {
        transaction.executeWithoutResult(status -> {
            switch (kind) {
                case "fields" -> setFieldState(id, enabled);
                case "points" -> setPointState(id, enabled);
                case "stages" -> setStageState(id, enabled);
                default -> throw new IllegalArgumentException("未知目录类型");
            }
        });
    }

    public synchronized void updateMemo(String kind, int id, String value) {
        String description = memo(value);
        transaction.executeWithoutResult(status -> {
            switch (kind) {
                case "fields" -> {
                    lockCatalogFields();
                    oneEnabledId(db.queryForList("select field_id from et_field where field_id=?",
                            Integer.class, id), "一级分类", Integer.toString(id));
                    db.update("update et_field set memo=? where field_id=?", description, id);
                }
                case "points" -> {
                    lockCatalogFields();
                    List<String> names = db.queryForList(
                            "select point_name from et_knowledge_point where point_id=?", String.class, id);
                    if (names.isEmpty()) throw new IllegalArgumentException("二级分类不存在");
                    db.queryForList(
                            "select point_id from et_knowledge_point where point_name=? order by point_id for update",
                            Integer.class, names.get(0));
                    db.update("update et_knowledge_point set memo=? where point_name=?", description, names.get(0));
                }
                case "stages" -> {
                    oneEnabledId(db.queryForList("select stage_id from et_answer_stage where stage_id=? for update",
                            Integer.class, id), "适用阶段", Integer.toString(id));
                    db.update("update et_answer_stage set memo=? where stage_id=?", description, id);
                }
                default -> throw new IllegalArgumentException("未知目录类型");
            }
        });
    }

    private void setFieldState(int id, boolean enabled) {
        oneEnabledId(db.queryForList("select field_id from et_field where field_id=? for update",
                Integer.class, id), "一级分类", Integer.toString(id));
        if (!enabled) {
            rejectReference("select count(*) from et_member_category_grant where field_id=?",
                    "该一级分类仍被成员权限引用", id);
            rejectReference("""
                    select count(*) from et_question_2_point r
                    join et_knowledge_point p on p.point_id=r.point_id where p.field_id=?
                    """, "该一级分类仍被试题使用", id);
        }
        db.update("update et_field set state=? where field_id=?", enabled ? 1 : 0, id);
    }

    private void setPointState(int id, boolean enabled) {
        lockCatalogFields();
        List<String> names = db.queryForList(
                "select point_name from et_knowledge_point where point_id=?", String.class, id);
        if (names.isEmpty()) throw new IllegalArgumentException("二级分类不存在");
        String name = names.get(0);
        db.queryForList("select point_id from et_knowledge_point where point_name=? order by point_id for update",
                Integer.class, name);
        if (!enabled) rejectReference("""
                select count(*) from et_question_2_point r
                join et_knowledge_point p on p.point_id=r.point_id where p.point_name=?
                """, "该共享二级分类仍被试题使用", name);
        db.update("update et_knowledge_point set state=? where point_name=?", enabled ? 1 : 0, name);
    }

    private void setStageState(int id, boolean enabled) {
        List<String> names = db.queryForList("select stage_name from et_answer_stage where stage_id=? for update",
                String.class, id);
        if (names.isEmpty()) throw new IllegalArgumentException("适用阶段不存在");
        if (!enabled) {
            if (ArmQuestionStandard.STAGES.contains(names.get(0)))
                throw new IllegalArgumentException("系统阶段用于考试发布筛选，不能停用");
            rejectReference("select count(*) from et_question_2_answer_stage where stage_id=?",
                    "该适用阶段仍被试题使用", id);
        }
        db.update("update et_answer_stage set state=? where stage_id=?", enabled ? 1 : 0, id);
    }

    private void rejectReference(String sql, String reason, Object... args) {
        Long count = db.queryForObject(sql, Long.class, args);
        if (count != null && count > 0) throw new IllegalArgumentException(reason);
    }

    private String name(String value) {
        String normalized = value == null ? "" : value.strip();
        if (normalized.isEmpty()) throw new IllegalArgumentException("请输入名称");
        if (normalized.length() > 50 || normalized.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("名称最多 50 个字符，且不能包含控制字符");
        return normalized;
    }

    private String memo(String value) {
        String normalized = value == null ? "" : value.strip();
        if (normalized.length() > 100) throw new IllegalArgumentException("说明最多 100 个字符");
        return normalized;
    }
}