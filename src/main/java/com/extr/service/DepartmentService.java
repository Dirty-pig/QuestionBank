package com.extr.service;

import com.extr.security.UserAccessPolicy;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DepartmentService {
    private static final int LIMIT = 1000;
    private final JdbcTemplate db;
    private final UserAccessPolicy policy;

    public DepartmentService(JdbcTemplate db, UserAccessPolicy policy) {
        this.db = db;
        this.policy = policy;
    }

    public record Department(int id, String name, int memberCount) {}

    public List<Department> list() {
        var values = db.query("select d.id,d.name,coalesce(u.member_count,0) member_count from et_department d "
                + "left join (select trim(department) name,count(*) member_count from et_user "
                + "where department is not null and trim(department)<>'' group by trim(department)) u "
                + "on u.name=d.name order by d.id limit 1001", (row, number) ->
                new Department(row.getInt("id"), row.getString("name"), row.getInt("member_count")));
        check(values.size() <= LIMIT, HttpStatus.SERVICE_UNAVAILABLE, "部门数量超过管理上限，请联系系统维护人员");
        return values;
    }

    public List<String> options() {
        var values = db.queryForList("select name from et_department order by id limit 1001", String.class);
        check(values.size() <= LIMIT, HttpStatus.SERVICE_UNAVAILABLE, "部门数量超过管理上限，请联系系统维护人员");
        return values;
    }

    @Transactional
    public void create(String input) {
        String name = normalize(input, false);
        lockDirectory();
        check(db.queryForObject("select count(*) from et_department where lower(name)=lower(?)", Integer.class, name) == 0,
                HttpStatus.CONFLICT, "该部门已存在");
        check(db.queryForObject("select count(*) from et_department", Integer.class) < LIMIT,
                HttpStatus.CONFLICT, "最多可添加1000个部门");
        try {
            db.update("insert into et_department(name) values(?)", name);
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该部门已存在");
        }
    }

    @Transactional
    public void delete(int id) {
        check(id > 0, HttpStatus.BAD_REQUEST, "部门编号无效");
        lockDirectory();
        var rows = db.queryForList("select name from et_department where id=? for update", String.class, id);
        check(!rows.isEmpty(), HttpStatus.NOT_FOUND, "部门已删除，请刷新列表");
        int members = db.queryForObject("select count(*) from et_user where trim(department)=?", Integer.class, rows.get(0));
        check(members == 0, HttpStatus.CONFLICT, "该部门仍有" + members + "个账号使用，请先调整归属后再删除");
        db.update("delete from et_department where id=?", id);
    }

    @Transactional
    public void assign(int userId, String input) {
        check(userId > 0, HttpStatus.BAD_REQUEST, "成员编号无效");
        String department = normalize(input, true);
        lockDirectory();
        check(!db.queryForList("select id from et_user where id=? for update", Integer.class, userId).isEmpty(),
                HttpStatus.NOT_FOUND, "成员不存在");
        policy.requireManageableUser(userId);
        check(db.queryForObject("select count(*) from et_r_user_role where user_id=? and role_id=3", Integer.class, userId) > 0
                        && db.queryForObject("select count(*) from et_r_user_role where user_id=? and role_id<>3", Integer.class, userId) == 0,
                HttpStatus.BAD_REQUEST, "此处仅可修改普通成员的部门");
        department = canonical(department);
        // Production add_date has ON UPDATE CURRENT_TIMESTAMP; department edits must not reset tenure.
        db.update("update et_user set add_date=add_date,department=? where id=?", department, userId);
    }

    /** The surrounding user write shares this lock with deletion until its transaction commits. */
    @Transactional(propagation = Propagation.MANDATORY)
    public String validateForWrite(String input) {
        String department = normalize(input == null ? "" : input, true);
        if (department.isEmpty()) return department;
        lockDirectory();
        return canonical(department);
    }

    private String canonical(String department) {
        if (department.isEmpty()) return department;
        // A locking read also sees deletions committed after a transaction's earlier snapshot.
        var rows = db.queryForList("select name from et_department where lower(name)=lower(?) for update", String.class, department);
        check(!rows.isEmpty(), HttpStatus.CONFLICT, "所选部门不存在或已删除，请重新选择");
        return rows.get(0);
    }

    private void lockDirectory() {
        check(!db.queryForList("select id from et_department_guard where id=1 for update", Integer.class).isEmpty(),
                HttpStatus.SERVICE_UNAVAILABLE, "部门管理尚未初始化，请联系系统维护人员");
    }

    private String normalize(String input, boolean allowEmpty) {
        check(input != null, HttpStatus.BAD_REQUEST, "请填写部门名称");
        String value = input.trim();
        check((allowEmpty || !value.isEmpty()) && value.length() <= 40,
                HttpStatus.BAD_REQUEST, "部门名称须为1至40个字符");
        check(value.codePoints().noneMatch(code -> code > 0xFFFF),
                HttpStatus.BAD_REQUEST, "部门名称暂不支持表情等特殊字符，请使用中文、字母或数字");
        check(value.codePoints().noneMatch(code -> Character.isISOControl(code)
                        || Character.getType(code) == Character.FORMAT || code == '<' || code == '>'),
                HttpStatus.BAD_REQUEST, "部门名称不能包含控制字符或尖括号");
        return value;
    }

    private static void check(boolean valid, HttpStatus status, String message) {
        if (!valid) throw new ResponseStatusException(status, message);
    }
}
