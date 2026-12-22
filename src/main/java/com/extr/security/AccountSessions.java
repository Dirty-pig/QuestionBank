package com.extr.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.ConcurrentSessionControlAuthenticationStrategy;
import org.springframework.security.web.authentication.session.RegisterSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountSessions {
    private final JdbcTemplate db;
    private final SessionRegistry sessions;
    private final SessionAuthenticationStrategy strategy;

    public AccountSessions(JdbcTemplate db, SessionRegistry sessions) {
        this.db = db;
        this.sessions = sessions;
        var concurrent = new ConcurrentSessionControlAuthenticationStrategy(sessions);
        concurrent.setMaximumSessions(1);
        this.strategy = new CompositeSessionAuthenticationStrategy(List.of(concurrent,
                new ChangeSessionIdAuthenticationStrategy(), new RegisterSessionAuthenticationStrategy(sessions)));
    }

    /** The same user-row lock serializes login registration with disable/re-enable. */
    @Transactional
    public void establish(Authentication auth, HttpServletRequest request, HttpServletResponse response) {
        UserInfo user = (UserInfo) auth.getPrincipal();
        var enabled = db.queryForList("select enabled from et_user where id=? and username=? for update",
                String.class, user.getUserid(), user.getUsername());
        if (enabled.size() != 1 || !"1".equals(enabled.get(0))) throw new BadCredentialsException("账号已停用");
        var currentRoles = db.queryForList("""
                select t.authority from et_r_user_role r join et_role t on t.id=r.role_id
                where r.user_id=?
                """, String.class, user.getUserid());
        var authenticatedRoles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
        if (!new HashSet<>(currentRoles).equals(authenticatedRoles)) {
            throw new BadCredentialsException("账号权限已变更，请重新登录");
        }
        var previous = request.getSession(false);
        String previousId = previous == null ? null : previous.getId();
        strategy.onAuthentication(auth, request, response);
        var current = request.getSession(false);
        // Servlet session-id events normally do this too; keep registration correct without relying on them.
        if (previousId != null && current != null && !previousId.equals(current.getId())) {
            sessions.removeSessionInformation(previousId);
        }
    }

    public void revoke(int userId) {
        for (Object principal : sessions.getAllPrincipals()) {
            if (principal instanceof UserInfo user && user.getUserid() == userId) {
                sessions.getAllSessions(principal, false).forEach(session -> session.expireNow());
            }
        }
    }

    // Unregister instead of marking the login as replaced by another device.
    public void invalidateForRoleChange(int userId) {
        for (Object principal : sessions.getAllPrincipals()) {
            if (principal instanceof UserInfo user && user.getUserid() == userId) {
                sessions.getAllSessions(principal, true)
                        .forEach(session -> sessions.removeSessionInformation(session.getSessionId()));
            }
        }
    }
}
