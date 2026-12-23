package com.extr.service;
import java.util.*;
import java.sql.Statement;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@Service
public class ExamLifecycleService {
 private final JdbcTemplate db;private final ExamOperationsService ops;private final ExamScoreService scores;
 private final GradingRecords grading;
 private static final String HAS_EXAM_RECORDS = """
         (exists(select 1 from et_user_exam_history h where h.exam_paper_id=p.id)
         or exists(select 1 from et_exam_summary s where s.paper_id=p.id))
         """;
 public ExamLifecycleService(JdbcTemplate db,ExamOperationsService ops,ExamScoreService scores,GradingRecords grading){
  this.db=db;this.ops=ops;this.scores=scores;this.grading=grading;
 }
 private void check(boolean value,String message){if(!value)throw new ResponseStatusException(HttpStatus.CONFLICT,message);}
 public Map<String,Object> list(String bucket,int type,String search,int page,int size){
  check(List.of("active","ended","draft","review").contains(bucket)&&type>=0&&type<=3&&search.length()<=100&&page>0&&page<=100000&&size>0&&size<=100,"试卷筛选参数无效");
  long now=System.currentTimeMillis();
  String state="case when p.status=0 then 'draft' when p.status=2 or e.paper_id is not null or c.closes_at<="+now+" then 'ended' else 'active' end";
  String from=" from et_exam_paper p left join et_exam_control c on c.paper_id=p.id left join et_exam_end e on e.paper_id=p.id where 1=1";
  List<Object> args=new ArrayList<>();if(type>0){from+=" and p.paper_type=?";args.add(String.valueOf(type));}if(!search.isBlank()){from+=" and instr(lower(p.name),lower(?))>0";args.add(search.trim());}
  Map<String,Integer> counts=new LinkedHashMap<>(Map.of("active",0,"ended",0,"draft",0));
  db.query("select "+state+" bucket,count(*) amount"+from+" group by "+state,rs->{counts.put(rs.getString("bucket"),rs.getInt("amount"));},args.toArray());
  String pending="exists(select 1 from et_exam_summary s where s.paper_id=p.id and s.grade_status='pending')";
  counts.put("review",db.queryForObject("select count(*)"+from+" and p.status<>0 and "+pending,Integer.class,args.toArray()));
  int total=counts.get(bucket);int last=Math.max(1,(total+size-1)/size);page=Math.min(page,last);
  if (bucket.equals("review")) {
   from+=" and p.status<>0 and "+pending;
  } else {
   from+=" and ("+state+")=?";
   args.add(bucket);
  }
  args.add(size);args.add((page-1)*size);
  String badge="case when p.status=0 then 'draft' when e.paper_id is not null or p.status=2 then 'manual_end' when c.closes_at<="+now+" then 'expired' when c.opens_at>"+now+" then 'scheduled' when c.closes_at is null then 'unbounded' else 'running' end";
  String order=bucket.equals("ended")?"coalesce(e.ended_at,c.closes_at,0) desc,p.id desc":"p.id desc";
  var items=db.queryForList("select p.id,p.name,p.duration,p.total_point,p.pass_point,p.paper_type,cast(p.status as signed) status,coalesce(nullif(u.truename,''),u.username,'未知用户') creator_name,c.opens_at,c.closes_at,e.ended_at,e.reason,"+badge+" badge,"
          +"case when "+HAS_EXAM_RECORDS+" then 1 else 0 end has_records,"
          +"(select count(*) from et_ai_paper ai where ai.paper_id=p.id) ai_enabled,"
          +"(select count(*) from et_exam_summary s join et_ai_job j on j.kind='exam' and j.attempt_id=s.history_id "
          +"where s.paper_id=p.id and j.state in ('queued','running')) ai_active,"
          +"(select count(*) from et_exam_summary s join et_ai_job j on j.kind='exam' and j.attempt_id=s.history_id "
          +"where s.paper_id=p.id and "+GradingRecords.RETRYABLE+") ai_retryable,"
          +"(select count(*) from et_exam_summary s where s.paper_id=p.id and s.grade_status='pending') pending_count"+from.replace(" where 1=1"," left join et_user u on u.id=p.creator where 1=1")+" order by "+order+" limit ? offset ?",args.toArray());
  return Map.of("items",items,"counts",counts,"bucket",bucket,"page",Map.of("pageNo",page,"pageSize",size,"totalRecord",total,"totalPage",last),"serverNow",now);
 }
 @Transactional
 public Map<String,Object> startAiGrading(int paper, int actor) {
  // Share the paper lock with submissions, draft saves, returns and final marks.
  var status=db.queryForList("select cast(status as signed) from et_exam_paper where id=? for update",
          Integer.class,paper);
  check(!status.isEmpty(),"试卷不存在");
  check(status.get(0)==1 || status.get(0)==2,"请先发布试卷");
  boolean enabled=scores.aiGrading(paper);
  if(!enabled) scores.setAiGrading(paper,true);
  int queued=db.update("""
          insert into et_ai_job(kind,attempt_id,state,updated_at)
          select 'exam',s.history_id,'queued',?
          from et_exam_summary s
          join et_user_exam_history h on h.id=s.history_id and h.exam_paper_id=s.paper_id
          left join et_ai_job j on j.kind='exam' and j.attempt_id=s.history_id
          where s.paper_id=? and s.grade_status='pending' and s.submitted_at is not null
            and h.submit_time is not null and j.attempt_id is null
            and not exists (select 1 from et_exam_mark_draft d where d.history_id=s.history_id)
            and not exists (select 1 from et_exam_mark m where m.history_id=s.history_id)
            and not exists (select 1 from et_grade_appeal a where a.kind='exam' and a.attempt_id=s.history_id)
          """,System.currentTimeMillis(),paper);
  var retries=db.queryForList("""
          select s.history_id from et_exam_summary s join et_ai_job j on j.kind='exam' and j.attempt_id=s.history_id
          where s.paper_id=? and
          """+GradingRecords.RETRYABLE+" order by s.history_id",Integer.class,paper);
  for(int id:retries) grading.requeue("exam",id);
  queued+=retries.size();
  if(!enabled || queued>0) ops.audit(paper,actor,"START_AI_GRADE","queued="+queued);
  return Map.of("result","success","queued",queued);
 }

 @Transactional
 public Map<String,Object> regrade(int paper,int history,int version,int actor) {
  db.queryForList("select id from et_exam_paper where id=? for update",paper);
  check(grading.canRequeue(paper,history),"答卷已在评分、已退回或含人工处理记录，不能重评");
  check(db.queryForObject("select version from et_exam_summary where history_id=?",Integer.class,history)==version,
          "评分已更新，请重新打开答卷");
  grading.requeue("exam",history);
  ops.audit(paper,actor,"REQUEUE_AI","history="+history+",version="+version);
  return Map.of("result","success","queued",1);
 }

 @Transactional public Object end(int paper,String reason,int actor){
  var rows=db.queryForList("select id,cast(status as signed) status from et_exam_paper where id=? for update",paper);check(!rows.isEmpty(),"试卷不存在");check(((Number)rows.get(0).get("status")).intValue()!=0,"草稿不能结束，请先发布");
  check(reason!=null&&reason.trim().length()<=500,"结束原因过长");
  if(db.queryForObject("select count(*) from et_exam_end where paper_id=?",Integer.class,paper)>0)return Map.of("result","success");
  long now=System.currentTimeMillis();db.update("insert into et_exam_end(paper_id,ended_at,ended_by,reason) values(?,?,?,?)",paper,now,actor,reason.trim());
  db.update("update et_exam_paper set status=2 where id=?",paper);
  db.update("update et_exam_summary set deadline=case when deadline>? then ? else deadline end where paper_id=? and submitted_at is null",now,now,paper);
  ops.audit(paper,actor,"END_EXAM",reason);return Map.of("result","success");
 }
 @Transactional public Object copy(int paper,int actor){
  var rows=db.queryForList("select name from et_exam_paper where id=? for update",paper);check(!rows.isEmpty(),"试卷不存在");
  String name=Objects.toString(rows.get(0).get("name"),"试卷");name=name.substring(0,Math.min(34,name.length()))+"（副本）";
  var key=new GeneratedKeyHolder();final String title=name;
  db.update(connection->{var statement=connection.prepareStatement("insert into et_exam_paper(name,content,duration,pass_point,total_point,status,creator,paper_type,field_id,summary,is_visible,group_id,is_subjective) select ?,content,duration,pass_point,total_point,0,?,paper_type,field_id,summary,is_visible,group_id,is_subjective from et_exam_paper where id=?",Statement.RETURN_GENERATED_KEYS);statement.setString(1,title);statement.setString(2,String.valueOf(actor));statement.setInt(3,paper);return statement;},key);
  int id=Objects.requireNonNull(key.getKey()).intValue();
  scores.copy(paper,id);
  ops.audit(id,actor,"COPY_DRAFT","sourcePaper="+paper);return Map.of("result","success","generatedId",id);
 }
 @Transactional public Object remove(int paper){
  var statuses=db.queryForList("select cast(status as signed) from et_exam_paper where id=? for update",Integer.class,paper);
  check(!statuses.isEmpty(),"试卷不存在");
  int status=statuses.get(0);
  boolean ended=status==2 || (status==1 && Boolean.TRUE.equals(db.queryForObject("""
          select exists(select 1 from et_exam_end where paper_id=?)
            or exists(select 1 from et_exam_control where paper_id=? and closes_at<=?)
          """,Boolean.class,paper,paper,System.currentTimeMillis())));
  check(status==0 || ended,"请先结束考试，再删除试卷");
  check(!Boolean.TRUE.equals(db.queryForObject("select "+HAS_EXAM_RECORDS+" from et_exam_paper p where p.id=?",
          Boolean.class,paper)),"试卷已有考试记录，不能删除");
  db.update("delete from et_exam_participant where paper_id=?",paper);
  db.update("delete from et_exam_audience where paper_id=?",paper);
  db.update("delete from et_exam_control where paper_id=?",paper);
  db.update("delete from et_exam_end where paper_id=?",paper);
  db.update("delete from et_ai_paper where paper_id=?",paper);
  db.update("delete from et_exam_score_policy where paper_id=?",paper);db.update("delete from et_exam_paper where id=?",paper);return Map.of("result","success");
 }
}
