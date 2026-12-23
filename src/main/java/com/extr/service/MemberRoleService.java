package com.extr.service;

import com.extr.security.AccountSessions;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MemberRoleService {
    private static final int ADMIN = 1;
    private static final int MEMBER = 3;
    private final JdbcTemplate db;
    private final AccountSessions sessions;

    public MemberRoleService(JdbcTemplate db, AccountSessions sessions) {
        this.db = db;
        this.sessions = sessions;
    }

    @Transactional
    public void change(int userId, int roleId) {
        if (roleId != ADMIN && roleId != MEMBER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择业务管理员或普通成员");
        }
        // Share the user-row lock with login and category permission changes.
        if (db.queryForList("select id from et_user where id=? for update", Integer.class, userId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "账号不存在");
        }
        List<Integer> roles = db.queryForList("select role_id from et_r_user_role where user_id=? for update",
                Integer.class, userId);
        int previousRole = roleId == ADMIN ? MEMBER : ADMIN;
        if (!roles.equals(List.of(previousRole))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该账号角色已变更或不支持切换，请刷新列表");
        }
        db.update("update et_r_user_role set role_id=? where user_id=? and role_id=?", roleId, userId, previousRole);
        sessions.invalidateForRoleChange(userId);
    }
}
