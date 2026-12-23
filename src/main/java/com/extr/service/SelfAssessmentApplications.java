package com.extr.service;

import com.extr.controller.domain.SelfAssessment.*;
import com.extr.security.UserInfo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import static com.extr.service.SelfAssessmentService.require;

@Service
public class SelfAssessmentApplications {
    private static final int PAGE_SIZE = 20;
    private static final String APPLICATIONS = """
            select a.id,a.user_id,coalesce(nullif(u.truename,''),u.username) member_name,u.email,a.stage_id,
              s.stage_name,a.status,a.paper_id,p.name paper_name,a.requested_at,a.reviewed_at,a.review_note
            from et_self_assessment_application a join et_user u on u.id=a.user_id
              join et_answer_stage s on s.stage_id=a.stage_id left join et_exam_paper p on p.id=a.paper_id
            """;
    private static final String ELIGIBLE_PAPERS = """
            from et_exam_paper p left join et_self_assessment_exam_stage linked on linked.paper_id=p.id
            where p.paper_type=2 and p.status in (0,1) and p.content is not null and trim(p.content)<>''
              and (linked.stage_id is null or linked.stage_id=?)
              and (p.status=0 or exists(select 1 from et_exam_audience a where a.paper_id=p.id))
              and not exists(select 1 from et_exam_end e where e.paper_id=p.id)
              and not exists(select 1 from et_exam_control c where c.paper_id=p.id and c.closes_at<=?)
            """;
    private final JdbcTemplate db;
    private final CategoryAccessService access;
    private final ExamAudienceService audience;
    private final ExamOperationsService operations;

    public SelfAssessmentApplications(JdbcTemplate db, CategoryAccessService access,
                                      ExamAudienceService audience, ExamOperationsService operations) {
        this.db = db;
        this.access = access;
        this.audience = audience;
        this.operations = operations;
    }

    Map<Integer, Application> forMember(int userId) {
        Map<Integer, Application> result = new HashMap<>();
        db.query(APPLICATIONS + " where a.user_id=?", SelfAssessmentApplications::application, userId)
                .forEach(item -> result.put(item.stageId(), item));
        return result;
    }

    @Transactional
    public Application apply(UserInfo user, int stageId) {
        int userId = user.getUserid();
        access.lockUser(userId);
        requireMember(userId);
        require(db.queryForObject("select count(*) from et_answer_stage where stage_id=? and state=1",
                Integer.class, stageId) == 1, HttpStatus.BAD_REQUEST, "阶段不存在或已停用");
        var current = forMember(userId).get(stageId);
        if (current != null && !"rejected".equals(current.status())) return current;
        int count = db.queryForObject("""
                select count(*) from et_self_assessment_attempt
                where user_id=? and stage_id=? and submitted_at is not null and passed=1
                """, Integer.class, userId, stageId);
        require(count >= SelfAssessmentService.PASSES_REQUIRED, HttpStatus.CONFLICT, "该阶段累计通过3次自考后才能申请");
        long now = System.currentTimeMillis();
        if (current == null) {
            db.update("""
                    insert into et_self_assessment_application (user_id,stage_id,status,requested_at)
                    values (?,?,'pending',?)
                    """, userId, stageId, now);
        } else {
            db.update("""
                    update et_self_assessment_application set status='pending',requested_at=?,reviewed_at=null,
                      reviewed_by=null,review_note=null,paper_id=null where id=?
                    """, now, current.id());
        }
        return forMember(userId).get(stageId);
    }

    @Transactional(readOnly = true)
    public ApplicationPage list(String status, int page) {
        require(Set.of("pending", "approved", "rejected", "all").contains(status) && page > 0 && page <= 100000,
                HttpStatus.BAD_REQUEST, "申请筛选参数无效");
        boolean all = "all".equals(status);
        String where = all ? "" : " where a.status=?";
        Object[] params = all ? new Object[0] : new Object[]{status};
        int total = db.queryForObject("select count(*) from et_self_assessment_application a" + where,
                Integer.class, params);
        int totalPages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int current = Math.min(page, totalPages);
        List<Object> args = new ArrayList<>(Arrays.asList(params));
        args.add(PAGE_SIZE);
        args.add((current - 1) * PAGE_SIZE);
        var items = db.query(APPLICATIONS + where + " order by a.requested_at desc,a.id desc limit ? offset ?",
                SelfAssessmentApplications::application, args.toArray());
        return new ApplicationPage(items, current, totalPages);
    }

    @Transactional(readOnly = true)
    public List<FormalPaper> papers(int stageId) {
        require(stageId > 0, HttpStatus.BAD_REQUEST, "请选择阶段");
        return db.query("select p.id,p.name,p.status,linked.stage_id " + ELIGIBLE_PAPERS + " order by p.id desc limit 200",
                (row, n) -> new FormalPaper(row.getInt(1), row.getString(2), row.getInt(3), row.getObject(4,Integer.class)),
                stageId, System.currentTimeMillis());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Application review(int id, Review input, UserInfo reviewer) {
        require(input != null && ("approved".equals(input.decision()) || "rejected".equals(input.decision())),
                HttpStatus.BAD_REQUEST, "请选择审批结果");
        String note = Objects.toString(input.note(), "").trim();
        require(note.length() <= 200, HttpStatus.BAD_REQUEST, "审批说明最多200字");
        Application item = find(id);
        boolean approve = "approved".equals(input.decision());
        if (approve && "approved".equals(item.status()) && Objects.equals(item.paperId(), input.paperId())) return item;
        require("pending".equals(item.status()), HttpStatus.CONFLICT, "申请已处理，请刷新列表");

        if (approve) {
            require(input.paperId() != null && input.paperId() > 0, HttpStatus.BAD_REQUEST, "请选择加入的正式考试");
            addToPaper(item, input.paperId(), reviewer.getUserid());
            requireMember(item.userId());
        } else {
            access.lockUser(item.userId());
        }
        int updated = db.update("""
                update et_self_assessment_application set status=?,paper_id=?,reviewed_at=?,reviewed_by=?,review_note=?
                where id=? and status='pending' and requested_at=?
                """, input.decision(), approve ? input.paperId() : null, System.currentTimeMillis(),
                reviewer.getUserid(), note.isEmpty() ? null : note, id, item.requestedAt());
        require(updated == 1, HttpStatus.CONFLICT, "申请已更新，请刷新列表");
        return find(id);
    }

    private void addToPaper(Application item, int paperId, int actor) {
        audience.lockScope(paperId);
        int eligible = db.queryForObject("select count(*) " + ELIGIBLE_PAPERS + " and p.id=?",
                Integer.class, item.stageId(), System.currentTimeMillis(), paperId);
        require(eligible == 1, HttpStatus.CONFLICT, "试卷已结束、阶段不符或尚未设置名单，请重新选择");
        var stages = db.queryForList("select stage_id from et_self_assessment_exam_stage where paper_id=?",
                Integer.class, paperId);
        if (stages.isEmpty()) {
            db.update("insert into et_self_assessment_exam_stage(paper_id,stage_id) values (?,?)", paperId, item.stageId());
        }
        var versions = db.queryForList("select version from et_exam_audience where paper_id=?", Integer.class, paperId);
        Set<Integer> selected = new TreeSet<>(db.queryForList("""
                select user_id from et_exam_participant where paper_id=?
                union select user_id from et_user_exam_history where exam_paper_id=?
                """, Integer.class, paperId, paperId));
        selected.add(item.userId());
        audience.save(paperId, new ExamAudienceService.Selection(versions.isEmpty() ? 0 : versions.get(0),
                new ArrayList<>(selected)), false, actor);
        operations.audit(paperId, actor, "SELF_ASSESSMENT_ADMISSION",
                "application=" + item.id() + ",user=" + item.userId() + ",stage=" + item.stageId());
    }

    private void requireMember(int userId) {
        int count = db.queryForObject("""
                select count(*) from et_user u where u.id=? and u.enabled='1'
                  and exists(select 1 from et_r_user_role r where r.user_id=u.id and r.role_id=3)
                  and not exists(select 1 from et_r_user_role r where r.user_id=u.id and r.role_id<>3)
                """, Integer.class, userId);
        require(count == 1, HttpStatus.FORBIDDEN, "只有启用的普通成员可以申请正式考核");
    }

    private Application find(int id) {
        var rows = db.query(APPLICATIONS + " where a.id=?", SelfAssessmentApplications::application, id);
        require(!rows.isEmpty(), HttpStatus.NOT_FOUND, "申请不存在");
        return rows.get(0);
    }

    private static Application application(ResultSet row, int ignored) throws SQLException {
        return new Application(row.getInt("id"), row.getInt("user_id"), row.getString("member_name"),
                row.getString("email"), row.getInt("stage_id"), row.getString("stage_name"), row.getString("status"),
                row.getObject("paper_id", Integer.class), row.getString("paper_name"), row.getLong("requested_at"),
                row.getObject("reviewed_at", Long.class), row.getString("review_note"));
    }
}
