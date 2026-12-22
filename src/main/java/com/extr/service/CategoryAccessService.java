package com.extr.service;

import com.extr.domain.question.*;
import com.extr.security.UserInfo;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.server.ResponseStatusException;

/** One authoritative scope for daily question-bank access. Exams have their own roster. */
@Service
public class CategoryAccessService {
    private final JdbcTemplate db;
    public CategoryAccessService(JdbcTemplate db) { this.db = db; }
    public record Field(int fieldId, String fieldName) {}
    public record Access(int userId, String mode, int version, List<Field> fields) {
        public String label() { return "ALL".equals(mode) ? "全部分类（含后续新增）" : fields.isEmpty() ? "暂无题库权限" : String.join("、", fields.stream().map(Field::fieldName).toList()); }
    }
    public record Selection(int version, String mode, List<Integer> fieldIds) {}
    private void check(boolean ok, HttpStatus status, String message) {
        if (!ok) throw new ResponseStatusException(status, message);
    }
    public List<Field> fields() {
        var fields = db.query("select field_id,field_name from et_field where state=1 order by field_id limit 1001", (r,n) -> new Field(r.getInt(1),r.getString(2)));
        check(fields.size()<=1000,HttpStatus.SERVICE_UNAVAILABLE,"分类数量超过管理上限，请联系维护人员");
        return fields;
    }
    private boolean administrator(int userId) {
        return db.queryForObject("select count(*) from et_r_user_role r join et_role t on t.id=r.role_id where r.user_id=? and t.authority in ('ROLE_ADMIN','ROLE_SUPER_ADMIN')",Integer.class,userId)>0;
    }
    public Access access(int userId) {
        String key = getClass().getName()+userId;
        var request = RequestContextHolder.getRequestAttributes();
        if (request!=null && request.getAttribute(key,RequestAttributes.SCOPE_REQUEST) instanceof Access cached) return cached;
        var users=db.queryForList("select enabled from et_user where id=?",String.class,userId);
        check(!users.isEmpty(),HttpStatus.NOT_FOUND,"成员不存在");
        var rows=db.queryForList("select mode,version from et_member_category_access where user_id=?",userId);
        String mode=administrator(userId)?"ALL":rows.isEmpty()?"NONE":(String)rows.get(0).get("mode");
        int version=rows.isEmpty()?0:((Number)rows.get(0).get("version")).intValue();
        List<Field> fields="ALL".equals(mode)?fields():"SELECTED".equals(mode)?db.query("select f.field_id,f.field_name from et_field f join et_member_category_grant g on g.field_id=f.field_id where g.user_id=? and f.state=1 order by f.field_id",(r,n)->new Field(r.getInt(1),r.getString(2)),userId):List.of();
        var value=new Access(userId,mode,version,fields);
        if(request!=null)request.setAttribute(key,value,RequestAttributes.SCOPE_REQUEST);
        return value;
    }
    /** Called inside submission transactions, before reading grants/history. Same lock as permission edits. */
    public void lockUser(int userId) {
        check(!db.queryForList("select id from et_user where id=? for update",Integer.class,userId).isEmpty(),HttpStatus.NOT_FOUND,"成员不存在");
        var request=RequestContextHolder.getRequestAttributes();
        if(request!=null)request.removeAttribute(getClass().getName()+userId,RequestAttributes.SCOPE_REQUEST);
    }
    private String predicate(int userId) {
        // userId is a server-authenticated integer; all external filters use bound parameters.
        return administrator(userId)?"1=1":"exists(select 1 from et_member_category_access a where a.user_id="+userId+" and (a.mode='ALL' or (a.mode='SELECTED' and exists(select 1 from et_member_category_grant g where g.user_id=a.user_id and g.field_id=k.field_id))))";
    }
    public List<KnowledgePoint> points(UserInfo user) {
        if(user==null)return List.of();
        requireEnabled(user.getUserid());
        access(user.getUserid());
        return db.query("select k.point_id,k.point_name,k.field_id,f.field_name from et_knowledge_point k join et_field f on f.field_id=k.field_id where k.state=1 and f.state=1 and "+predicate(user.getUserid())+" order by k.point_id",(r,n)->{
            var p=new KnowledgePoint();p.setPointId(r.getInt(1));p.setPointName(r.getString(2));p.setFieldId(r.getInt(3));p.setFieldName(r.getString(4));return p;
        });
    }
    public void requirePoint(UserInfo user,int pointId) {
        check(pointId>0 && points(user).stream().anyMatch(p->p.getPointId()==pointId),HttpStatus.FORBIDDEN,"没有该分类的题库权限，请联系管理员");
    }
    public void requireQuestions(UserInfo user,List<Integer> ids) {
        check(ids!=null && !ids.isEmpty() && ids.size()<=200,HttpStatus.BAD_REQUEST,"题目数量无效");
        requireEnabled(user.getUserid());
        access(user.getUserid());
        var allowed=questionPoints(user.getUserid(),ids);
        check(ids.stream().allMatch(allowed::containsKey),HttpStatus.FORBIDDEN,"题目权限已变化或题目不存在，请刷新后重试");
    }
    private void requireEnabled(int userId) {
        check(db.queryForObject("select count(*) from et_user where id=? and enabled='1'",Integer.class,userId)==1,HttpStatus.FORBIDDEN,"账号不可用");
    }
    private Map<Integer,Integer> questionPoints(int userId,List<Integer> ids) {
        Map<Integer,Integer> result=new HashMap<>();
        if(ids.isEmpty())return result;
        String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        db.query("select q.id,min(k.point_id) from et_question q join et_question_2_point p on p.question_id=q.id join et_knowledge_point k on k.point_id=p.point_id join et_field f on f.field_id=k.field_id where q.id in ("+placeholders+") and k.state=1 and f.state=1 and "+predicate(userId)+" group by q.id",r->{result.put(r.getInt(1),r.getInt(2));},ids.toArray());
        return result;
    }
    /** Filter a freshly deserialized history for display only; never persist this view. */
    public UserQuestionHistory visibleHistory(UserQuestionHistory history,UserInfo user) {
        if(history==null || history.getHistory()==null)return history;
        var ids=history.getHistory().values().stream().filter(Objects::nonNull).flatMap(m->m.keySet().stream()).distinct().toList();
        Map<Integer,Integer> points=new HashMap<>();
        for(int i=0;i<ids.size();i+=200)points.putAll(questionPoints(user.getUserid(),ids.subList(i,Math.min(i+200,ids.size()))));
        for(var bucket:history.getHistory().values())if(bucket!=null){
            bucket.entrySet().removeIf(e->e.getValue()==null || !points.containsKey(e.getKey()));
            bucket.forEach((id,item)->item.setPointId(points.get(id)));
        }
        return history;
    }
    /** Current memberships only. The same question may belong to several points or stages. */
    public List<PracticeFrequency.Membership> practiceMemberships(UserInfo user) {
        requireEnabled(user.getUserid());
        return db.query("""
            select distinct q.id,k.point_name,s.stage_id,t.name
            from et_question q
            join et_question_2_point p on p.question_id=q.id
            join et_knowledge_point k on k.point_id=p.point_id
            join et_field f on f.field_id=k.field_id
            join et_question_type t on t.id=q.question_type_id
            left join et_question_2_answer_stage a on a.question_id=q.id
            left join et_answer_stage s on s.stage_id=a.stage_id and s.state=1
            where k.state=1 and f.state=1 and q.question_type_id between 1 and 5 and
            """ + predicate(user.getUserid()), (row,n) -> new PracticeFrequency.Membership(
                row.getInt(1),row.getString(2),row.getInt(3),row.getString(4)));
    }

    public List<com.extr.controller.domain.QuestionImproveResult> stageCounts(UserInfo user) {
        return db.query("select s.stage_id,s.stage_name,q.question_type_id,t.name,count(distinct q.id) amount from et_answer_stage s join et_question_2_answer_stage a on a.stage_id=s.stage_id join et_question q on q.id=a.question_id join et_question_type t on t.id=q.question_type_id where s.state=1 and exists(select 1 from et_question_2_point p join et_knowledge_point k on k.point_id=p.point_id join et_field f on f.field_id=k.field_id where p.question_id=q.id and k.state=1 and f.state=1 and "+predicate(user.getUserid())+") group by s.stage_id,s.stage_name,q.question_type_id,t.name",(r,n)->{
            var value=new com.extr.controller.domain.QuestionImproveResult();value.setQuestionPointId(r.getInt(1));value.setQuestionPointName(r.getString(2));value.setQuestionTypeId(r.getInt(3));value.setQuestionTypeName(r.getString(4));value.setAmount(r.getInt(5));return value;
        });
    }
    @Transactional
    public Access save(int userId,Selection value,int actor) {
        lockUser(userId);
        check(db.queryForObject("select count(*) from et_r_user_role where user_id=? and role_id=3",Integer.class,userId)>0 && db.queryForObject("select count(*) from et_r_user_role where user_id=? and role_id<>3",Integer.class,userId)==0,HttpStatus.BAD_REQUEST,"仅可配置普通成员的题库权限");
        check(value!=null && Set.of("NONE","SELECTED","ALL").contains(Objects.toString(value.mode(),"")) && value.fieldIds()!=null && value.fieldIds().size()<=1000,HttpStatus.BAD_REQUEST,"权限配置无效");
        Set<Integer> ids=new TreeSet<>();
        for(Integer id:value.fieldIds())check(id!=null && id>0 && ids.add(id),HttpStatus.BAD_REQUEST,"分类编号无效或重复");
        check("SELECTED".equals(value.mode())?!ids.isEmpty():ids.isEmpty(),HttpStatus.BAD_REQUEST,"指定分类必须至少选择一项；其他模式不应携带分类");
        var available=fields().stream().map(Field::fieldId).toList();
        check(available.containsAll(ids),HttpStatus.BAD_REQUEST,"所选分类不存在或已停用");
        var rows=db.queryForList("select version from et_member_category_access where user_id=?",Integer.class,userId);
        int version=rows.isEmpty()?0:rows.get(0);
        check(version==value.version(),HttpStatus.CONFLICT,"权限已被其他管理员更新，请重新打开后调整");
        if(rows.isEmpty())db.update("insert into et_member_category_access(user_id,mode,version,modified_by,modified_at) values(?,?,?,?,CURRENT_TIMESTAMP)",userId,value.mode(),1,actor);
        else db.update("update et_member_category_access set mode=?,version=?,modified_by=?,modified_at=CURRENT_TIMESTAMP where user_id=?",value.mode(),version+1,actor,userId);
        db.update("delete from et_member_category_grant where user_id=?",userId);
        for(int id:ids)db.update("insert into et_member_category_grant(user_id,field_id) values(?,?)",userId,id);
        db.update("insert into et_member_category_audit(user_id,actor,mode,version,field_ids) values(?,?,?,?,?)",userId,actor,value.mode(),version+1,String.join(",",ids.stream().map(String::valueOf).toList()));
        var request=RequestContextHolder.getRequestAttributes();
        if(request!=null)request.removeAttribute(getClass().getName()+userId,RequestAttributes.SCOPE_REQUEST);
        // Disabled members can be configured as well, but cannot use student endpoints.
        return new Access(userId,value.mode(),version+1,fields().stream().filter(f->"ALL".equals(value.mode()) || ids.contains(f.fieldId())).toList());
    }
}
