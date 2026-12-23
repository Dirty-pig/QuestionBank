package com.extr.service;

import java.util.*;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Explicit, versioned exam rosters; an absent scope row preserves legacy access. */
@Service
public class ExamAudienceService {
    private final JdbcTemplate db;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    public ExamAudienceService(JdbcTemplate db) { this(db,Clock.system(ZoneId.of("Asia/Shanghai"))); }
    public ExamAudienceService(JdbcTemplate db,Clock clock) { this.db=db;this.clock=clock; }
    public record Selection(int version, List<Integer> memberIds) { }
    @org.springframework.beans.factory.annotation.Autowired private ExamScoreService scores;
    private static void check(boolean ok, HttpStatus status, String message) {
        if (!ok) throw new ResponseStatusException(status,message);
    }
    public List<Map<String,Object>> stages() {
        var stored=db.query("select stage_id,stage_name from et_answer_stage order by stage_id",(rs,n)->Map.<String,Object>of("id",rs.getInt(1),"name",rs.getString(2)));
        List<Map<String,Object>> result=new ArrayList<>();
        result.add(Map.of("id",-1,"name","不足两周"));
        for(String name:ArmQuestionStandard.STAGES) stored.stream().filter(stage->name.equals(stage.get("name"))).findFirst().ifPresent(result::add);
        result.add(Map.of("id",-2,"name","注册时间缺失/异常"));
        return result;
    }
    private LocalDate monthCutoff(LocalDate today,int months) {
        LocalDate cutoff=today.minusMonths(months);
        // Jan 31 reaches one calendar month on Feb 28/29, including month-end anniversaries.
        return today.getDayOfMonth()==today.lengthOfMonth()?cutoff.withDayOfMonth(cutoff.lengthOfMonth()):cutoff;
    }
    private String stageExpression(List<Map<String,Object>> stages) {
        Map<String,Integer> ids=new HashMap<>();
        stages.forEach(stage->ids.put((String)stage.get("name"),((Number)stage.get("id")).intValue()));
        check(ids.keySet().containsAll(ArmQuestionStandard.STAGES),HttpStatus.SERVICE_UNAVAILABLE,"阶段配置不完整，请联系管理员");
        LocalDate today=LocalDate.now(clock);
        StringBuilder sql=new StringBuilder("case when u.add_date is null or u.add_date >= '").append(today.plusDays(1)).append("' then -2");
        int[] months={0,1,2,3,6,12,24,36};
        for(int index=7;index>=0;index--) {
            LocalDate cutoff=index==0?today.minusDays(14):monthCutoff(today,months[index]);
            sql.append(" when u.add_date < '").append(cutoff.plusDays(1)).append("' then ").append(ids.get(ArmQuestionStandard.STAGES.get(index)));
        }
        return sql.append(" else -1 end").toString();
    }
    public Map<String,Object> candidates(int stageId,String search,int page,boolean all,String department,boolean unassigned) {
        var stages=stages();
        check((stageId==0 || stages.stream().anyMatch(stage->((Number)stage.get("id")).intValue()==stageId)) && page>0 && page<=100000 && search.length()<=100,HttpStatus.BAD_REQUEST,"成员筛选参数无效");
        check(department.length()<=40 && (!unassigned || department.isEmpty()),HttpStatus.BAD_REQUEST,"组别筛选参数无效");
        String expression=stageExpression(stages);
        String where=" from et_user u where u.enabled='1' and exists(select 1 from et_r_user_role r where r.user_id=u.id and r.role_id=3) and not exists(select 1 from et_r_user_role r where r.user_id=u.id and r.role_id<>3)";
        List<Object> args=new ArrayList<>();
        if(stageId!=0){where+=" and ("+expression+")=?";args.add(stageId);}
        if(!search.isBlank()){where+=" and instr(lower(concat(coalesce(u.truename,''),' ',u.username,' ',coalesce(u.email,''))),lower(?))>0";args.add(search.trim());}
        if (unassigned) {
            where += " and coalesce(trim(u.department), '') = ''";
        } else if (!department.isEmpty()) {
            where += " and trim(u.department) = ?";
            args.add(department);
        }
        int total=db.queryForObject("select count(*)"+where,Integer.class,args.toArray());
        check(!all || total<=5000,HttpStatus.BAD_REQUEST,"筛选结果超过5000人，请缩小范围");
        String sql="select u.id,u.username,u.truename,u.enabled,"+expression+" stage_id"+where+" order by u.id limit ? offset ?";
        args.add(all?5000:20);args.add(all?0:(page-1)*20);
        var items=db.query(sql,(rs,n)->member(rs.getInt("id"),rs.getString("username"),rs.getString("truename"),rs.getString("enabled"),rs.getInt("stage_id"),false),args.toArray());
        return Map.of("items",items,"total",total,"page",page,"pageSize",20);
    }
    private Map<String,Object> member(int id,String username,String name,String enabled,int stageId,boolean started) {
        return Map.of("id",id,"username",Objects.toString(username,""),"name",name==null || name.isBlank()?Objects.toString(username,"历史成员 #"+id):name,
                "enabled","1".equals(enabled),"stageId",stageId,"started",started);
    }
    public Map<String,Object> roster(int paperId) {
        var papers=db.queryForList("select name,cast(status as signed) status from et_exam_paper where id=?",paperId);
        check(!papers.isEmpty(),HttpStatus.NOT_FOUND,"试卷不存在");
        var versions=db.queryForList("select version from et_exam_audience where paper_id=?",Integer.class,paperId);
        var stageOptions=stages();
        var members=db.query("select u.id,u.username,u.truename,u.enabled,"+stageExpression(stageOptions)+" stage_id,case when exists(select 1 from et_user_exam_history h where h.user_id=u.id and h.exam_paper_id=?) then 1 else 0 end started from et_user u where exists(select 1 from et_exam_participant p where p.user_id=u.id and p.paper_id=?) or exists(select 1 from et_user_exam_history h where h.user_id=u.id and h.exam_paper_id=?) order by u.id",
                (rs,n)->member(rs.getInt("id"),rs.getString("username"),rs.getString("truename"),rs.getString("enabled"),rs.getInt("stage_id"),rs.getInt("started")==1),paperId,paperId,paperId);
        return Map.of("paperId",paperId,"name",papers.get(0).get("name"),"status",papers.get(0).get("status"),"configured",!versions.isEmpty(),"version",versions.isEmpty()?0:versions.get(0),"members",members,"stages",stageOptions);
    }
    @Transactional
    public Map<String,Object> save(int paperId,Selection selection,boolean publish,int actor) {
        var paper=db.queryForList("select id,content,total_point,cast(status as signed) status from et_exam_paper where id=? for update",paperId);
        check(!paper.isEmpty(),HttpStatus.NOT_FOUND,"试卷不存在");
        if(publish) check(((Number)paper.get(0).get("status")).intValue()!=2 && db.queryForObject("select count(*) from et_exam_end where paper_id=?",Integer.class,paperId)==0 && db.queryForObject("select count(*) from et_exam_control where paper_id=? and closes_at<=?",Integer.class,paperId,System.currentTimeMillis())==0,HttpStatus.CONFLICT,"已结束考试请复制为草稿，不能重新上线");
        check(selection!=null && selection.memberIds()!=null && !selection.memberIds().isEmpty() && selection.memberIds().size()<=5000,HttpStatus.BAD_REQUEST,"请选择1至5000名考试成员");
        check(selection.memberIds().stream().noneMatch(Objects::isNull),HttpStatus.BAD_REQUEST,"成员编号无效");
        Set<Integer> selected=new TreeSet<>(selection.memberIds());
        check(selected.stream().allMatch(id->id>0) && selected.size()==selection.memberIds().size(),HttpStatus.BAD_REQUEST,"成员编号无效或重复");
        var versions=db.queryForList("select version from et_exam_audience where paper_id=?",Integer.class,paperId);
        int current=versions.isEmpty()?0:versions.get(0);
        check(current==selection.version(),HttpStatus.CONFLICT,"名单已被其他管理员更新，请重新打开后调整");
        Set<Integer> existing=new TreeSet<>(db.queryForList("select user_id from et_exam_participant where paper_id=?",Integer.class,paperId));
        Set<Integer> started=new TreeSet<>(db.queryForList("select distinct user_id from et_user_exam_history where exam_paper_id=?",Integer.class,paperId));
        Set<Integer> all=new TreeSet<>(existing);all.addAll(selected);all.addAll(started);
        // Same per-user lock used by starting an exam: removal cannot race with starting.
        for(int id:all) db.queryForList("select id from et_user where id=? for update",id);
        started=new TreeSet<>(db.queryForList("select user_id from et_user_exam_history where exam_paper_id=? for update",Integer.class,paperId));
        check(selected.containsAll(started),HttpStatus.CONFLICT,"已开始或提交考试的成员不能移除，请刷新名单");
        for(int id:selected) if(!existing.contains(id) && !started.contains(id)) {
            int valid=db.queryForObject("select count(*) from et_user u where u.id=? and u.enabled='1' and exists(select 1 from et_r_user_role r where r.user_id=u.id and r.role_id=3) and not exists(select 1 from et_r_user_role r where r.user_id=u.id and r.role_id<>3)",Integer.class,id);
            check(valid==1,HttpStatus.BAD_REQUEST,"所选成员已禁用、不存在或不是普通成员，请刷新名单");
        }
        if(publish) check(paper.get(0).get("content")!=null && !paper.get(0).get("content").toString().isBlank(),HttpStatus.BAD_REQUEST,"空试卷不能发布");
        if (publish) {
            var row = paper.get(0);
            var total = row.get("total_point") instanceof Number value ? value.floatValue() : 0f;
            scores.validateForPublish(paperId, row.get("content"), total);
        }
        for(int id:existing) if(!selected.contains(id)) db.update("delete from et_exam_participant where paper_id=? and user_id=?",paperId,id);
        for(int id:selected) if(!existing.contains(id)) db.update("insert into et_exam_participant(paper_id,user_id,added_by,added_at) values(?,?,?,CURRENT_TIMESTAMP)",paperId,id,actor);
        if(versions.isEmpty()) db.update("insert into et_exam_audience(paper_id,version) values(?,1)",paperId);
        else db.update("update et_exam_audience set version=version+1 where paper_id=?",paperId);
        if(publish) db.update("update et_exam_paper set status=1 where id=?",paperId);
        return Map.of("result","success","version",current+1,"memberCount",selected.size());
    }
    // Lock order is paper then users, shared with roster updates, including legacy first configuration.
    public void lockScope(int paperId) { db.queryForList("select id from et_exam_paper where id=? for update",paperId); }
    public boolean allowed(int paperId,int userId) {
        return db.queryForObject("select count(*) from et_exam_audience a where a.paper_id=? and not exists(select 1 from et_exam_participant p where p.paper_id=a.paper_id and p.user_id=?)",Integer.class,paperId,userId)==0;
    }
    public void requireAllowed(int paperId,int userId) {check(allowed(paperId,userId),HttpStatus.FORBIDDEN,"你不在本场考试名单中，请联系管理员");}
    public Set<Integer> restrictedToOthers(int userId) {
        return new HashSet<>(db.queryForList("select a.paper_id from et_exam_audience a where not exists(select 1 from et_exam_participant p where p.paper_id=a.paper_id and p.user_id=?)",Integer.class,userId));
    }
    public Map<String,Object> stageAssignments() {
        var stages=stages();
        return Map.of("automatic",true,"stages",stages,"assignments",db.query("select u.id,"+stageExpression(stages)+" stage_id from et_user u where exists(select 1 from et_r_user_role r where r.user_id=u.id and r.role_id=3)",
                (rs,n)->Map.of("userId",rs.getInt(1),"stageId",rs.getInt(2))));
    }
}
