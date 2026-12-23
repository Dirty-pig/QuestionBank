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
 public ExamLifecycleService(JdbcTemplate db,ExamOperationsService ops,ExamScoreService scores){this.db=db;this.ops=ops;this.scores=scores;}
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
  var items=db.queryForList("select p.id,p.name,p.duration,p.total_point,p.pass_point,p.paper_type,cast(p.status as signed) status,coalesce(nullif(u.truename,''),u.username,'未知用户') creator_name,c.opens_at,c.closes_at,e.ended_at,e.reason,"+badge+" badge,(select count(*) from et_exam_summary s where s.paper_id=p.id and s.grade_status='pending') pending_count"+from.replace(" where 1=1"," left join et_user u on u.id=p.creator where 1=1")+" order by "+order+" limit ? offset ?",args.toArray());
  return Map.of("items",items,"counts",counts,"bucket",bucket,"page",Map.of("pageNo",page,"pageSize",size,"totalRecord",total,"totalPage",last),"serverNow",now);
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
 @Transactional public Object removeDraft(int paper){
  var rows=db.queryForList("select cast(status as signed) status from et_exam_paper where id=? for update",paper);check(!rows.isEmpty(),"试卷不存在");check(((Number)rows.get(0).get("status")).intValue()==0,"仅草稿允许删除，已发布考试请结束保留记录");
  check(db.queryForObject("select count(*) from et_user_exam_history where exam_paper_id=?",Integer.class,paper)==0,"试卷已有考试记录，不能删除");
  db.update("delete from et_exam_participant where paper_id=?",paper);db.update("delete from et_exam_audience where paper_id=?",paper);db.update("delete from et_exam_control where paper_id=?",paper);
  db.update("delete from et_ai_paper where paper_id=?",paper);
  db.update("delete from et_exam_score_policy where paper_id=?",paper);db.update("delete from et_exam_paper where id=?",paper);return Map.of("result","success");
 }
}
