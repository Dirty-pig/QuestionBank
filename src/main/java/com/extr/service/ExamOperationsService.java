package com.extr.service;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@Service
public class ExamOperationsService {
 private final JdbcTemplate db;
 private final ExamScoreService scores;
 public JdbcTemplate jdbc(){return db;}
 public ExamOperationsService(JdbcTemplate db){this(db,new ExamScoreService(db));}
 @org.springframework.beans.factory.annotation.Autowired
 public ExamOperationsService(JdbcTemplate db,ExamScoreService scores){this.db=db;this.scores=scores;}
 public static void require(boolean ok,String message){if(!ok)throw new ResponseStatusException(HttpStatus.CONFLICT,message);}
 public Map<String,Object> config(int paper){var rows=db.queryForList("select opens_at,closes_at,version from et_exam_control where paper_id=?",paper);Map<String,Object> v=new HashMap<>();v.put("opens_at",null);v.put("closes_at",null);v.put("version",0);if(!rows.isEmpty())v.putAll(rows.get(0));return v;}
 public long deadline(int paper,long start,long duration){
  // Current locking reads prevent an older draft transaction from missing a concurrent end.
  var closes=db.queryForList("select closes_at from et_exam_control where paper_id=? for update",Long.class,paper);
  Long close=closes.isEmpty()?null:closes.get(0);long end=close==null?start+duration:Math.min(start+duration,close);
  var manual=db.queryForList("select ended_at from et_exam_end where paper_id=? for update",Long.class,paper);return manual.isEmpty()?end:Math.min(end,manual.get(0));
 }
 public void canStart(int paper){var c=config(paper);long now=System.currentTimeMillis();require(c.get("opens_at")==null||now>=((Number)c.get("opens_at")).longValue(),"考试尚未开放");require(c.get("closes_at")==null||now<((Number)c.get("closes_at")).longValue(),"考试已截止");}
 public record Settings(int version,Long opensAt,Long closesAt,boolean confirmShorten){}
 @Transactional public Object settings(int paper,Settings s,int actor){
  require(!db.queryForList("select id from et_exam_paper where id=? for update",paper).isEmpty(),"试卷不存在");
  require(s.opensAt()==null||s.closesAt()==null||s.opensAt()<s.closesAt(),"开放时间必须早于截止时间");
  var old=config(paper);
  int status=db.queryForObject("select status from et_exam_paper where id=?",Integer.class,paper);
  require(status!=2 && db.queryForObject("select count(*) from et_exam_end where paper_id=?",Integer.class,paper)==0 && !(status==1 && old.get("closes_at")!=null && ((Number)old.get("closes_at")).longValue()<=System.currentTimeMillis()),"已结束考试不能重新开放，请复制为新草稿");require(((Number)old.get("version")).intValue()==s.version(),"配置已更新，请刷新");
  Long previous=old.get("closes_at")==null?null:((Number)old.get("closes_at")).longValue();
  int active=db.queryForObject("select count(*) from et_exam_summary where paper_id=? and submitted_at is null",Integer.class,paper);
  require(s.closesAt()==null||previous!=null&&s.closesAt()>=previous||active==0||s.confirmShorten(),"缩短截止时间会影响进行中的答卷，请确认后保存");
  if(s.version()==0)db.update("insert into et_exam_control(paper_id,opens_at,closes_at,version) values(?,?,?,1)",paper,s.opensAt(),s.closesAt());
  else db.update("update et_exam_control set opens_at=?,closes_at=?,version=version+1 where paper_id=?",s.opensAt(),s.closesAt(),paper);
  // Only shorten indexed deadlines; extension is reconciled with the original duration on access.
  if(s.closesAt()!=null)db.update("update et_exam_summary set deadline=? where paper_id=? and submitted_at is null and deadline>?",s.closesAt(),paper,s.closesAt());
  audit(paper,actor,"TIME_CHANGE","old="+old+";new="+s);
  return config(paper);
 }
 public void audit(int paper,int actor,String event,String details){db.update("insert into et_exam_audit(paper_id,actor,event,details) values(?,?,?,?)",paper,actor,event,details.substring(0,Math.min(1000,details.length())));}
 @Transactional(readOnly=true) public Map<String,Object> list(int paper,int page,int size,String search,String filter){
  require(page>0&&page<=100000&&size>0&&size<=100&&search.length()<=100,"分页或搜索参数无效");
  var paperInfo=db.queryForMap("select id,name,total_point,pass_point,duration,cast(status as signed) status from et_exam_paper where id=?",paper);
  int rawPass=paperInfo.get("pass_point") instanceof Number value ? value.intValue() : 0;
  Number rawTotal=paperInfo.get("total_point") instanceof Number value ? value : null;
  var basis=scores.basis(paper,rawTotal,rawPass);
  String from=" from et_user u left join et_user_exam_history h on h.id=(select max(x.id) from et_user_exam_history x where x.user_id=u.id and x.exam_paper_id=?) left join et_exam_summary s on s.history_id=h.id where (exists(select 1 from et_exam_participant p where p.paper_id=? and p.user_id=u.id) or h.id is not null)";
  var args=new ArrayList<Object>(List.of(paper,paper));
  if(!search.isBlank()){from+=" and instr(lower(concat(u.username,' ',coalesce(u.truename,''))),lower(?))>0";args.add(search);}
  var configuration=config(paper);
  long now=System.currentTimeMillis();Object close=configuration.get("closes_at");
  boolean ended=close!=null&&((Number)close).longValue()<=now || db.queryForObject("select count(*) from et_exam_paper p where p.id=? and (p.status=2 or exists(select 1 from et_exam_end e where e.paper_id=p.id))",Integer.class,paper)>0;
  boolean canReturn=((Number)paperInfo.get("status")).intValue()==1 && !ended
    && (!(configuration.get("opens_at") instanceof Number opens) || opens.longValue()<=now);
  paperInfo.put("canReturn",canReturn);
  String state="case when h.id is null then '"+(ended?"absent":"not_started")+"'"
    +" when s.grade_status='returned' then '"+(ended?"absent":"returned")+"'"
    +" when h.submit_time is not null then 'submitted' when s.deadline<="+now+" then 'collecting' else 'in_progress' end";
  var stats=db.queryForList("select "+state+" state,count(*) amount"+from+" group by "+state,args.toArray());
  int pending=db.queryForObject("select count(*)"+from+" and s.grade_status='pending'",Integer.class,args.toArray());
  if(!filter.isBlank()){require(List.of("not_started","absent","returned","in_progress","collecting","submitted","pending","failed").contains(filter),"状态筛选无效");
   if(filter.equals("pending"))from+=" and s.grade_status='pending'";
   else if(filter.equals("failed")){
    if(basis.scaled()){
     from+=" and s.grade_status='complete' and cast(h.point_get as decimal(16,4))*?<?";
     args.add(basis.policy().initialTotal());args.add(basis.rawCutoffProduct());
    }else {from+=" and s.grade_status='complete' and h.point_get<?";args.add(rawPass);}
   }
   else {from+=" and ("+state+")=?";args.add(filter);}}
  int total=db.queryForObject("select count(*)"+from,Integer.class,args.toArray());
  var paged=new ArrayList<>(args);paged.add(size);paged.add((page-1)*size);
  var items=db.queryForList("select u.id,u.username,coalesce(nullif(u.truename,''),u.username) name,h.id history_id,h.create_time,h.submit_time,h.point_get,s.deadline,s.answered,s.objective_score,s.pending_count,s.grade_status,s.submit_kind,s.version,"
    +"(select max(r.history_id) from et_exam_summary r where r.paper_id=h.exam_paper_id and r.user_id=u.id and r.grade_status='returned') returned_id,"
    +state+" state"+from+" order by u.id limit ? offset ?",paged.toArray());
  for(var row:items) if("returned".equals(row.get("grade_status"))){
    for(String key:List.of("history_id","create_time","submit_time","point_get","deadline","answered","objective_score","pending_count","submit_kind","version"))row.put(key,null);
  }
  if(basis.scaled()){
   paperInfo.put("scaledScore",true);paperInfo.put("initialPassPercent",basis.policy().percent());
   for(var row:items){
    Number raw=row.get("point_get") instanceof Number value?value.floatValue():null;
    boolean hasFinal="submitted".equals(row.get("state"))&&!"pending".equals(row.get("grade_status"))&&raw!=null;
    row.put("raw_point_get",hasFinal?raw:null);
    row.put("point_get",hasFinal?basis.finalScore(raw):null);
    row.put("passed",hasFinal&&basis.passed(raw));
   }
  }
  return Map.of("items",items,"total",total,"page",page,"pageSize",size,"stats",stats,"pending",pending,"config",configuration,"paper",paperInfo);
 }
}
