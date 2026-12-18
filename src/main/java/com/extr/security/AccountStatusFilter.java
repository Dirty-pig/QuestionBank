package com.extr.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;

/** Rejects stale API authentication while allowing a stale browser to load and use the login page. */
public class AccountStatusFilter extends OncePerRequestFilter {
    private final JdbcTemplate db;
    private final SessionRegistry sessions;
    public AccountStatusFilter(JdbcTemplate db, SessionRegistry sessions) { this.db = db; this.sessions = sessions; }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        boolean protectedApi = path.startsWith("/api/app/")
                && !path.equals("/api/app/auth/login") && !path.equals("/api/app/auth/logout");
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserInfo user) {
            var session = request.getSession(false);
            var registered = session == null ? null : sessions.getSessionInformation(session.getId());
            boolean enabled = !protectedApi || db.queryForObject("select count(*) from et_user where id=? and username=? and enabled='1'",
                    Integer.class, user.getUserid(), user.getUsername()) == 1;
            if (!enabled || registered == null || registered.isExpired()) {
                boolean replaced = enabled && registered != null && registered.isExpired();
                if (session != null) sessions.removeSessionInformation(session.getId());
                new SecurityContextLogoutHandler().logout(request, response, auth);
                if (protectedApi) {
                    response.setStatus(401);
                    response.setContentType("application/json;charset=UTF-8");
                    String reason = !enabled ? "ACCOUNT_DISABLED" : replaced ? "SESSION_REPLACED" : "SESSION_EXPIRED";
                    String message = !enabled ? "账号已停用，请联系管理员" : replaced
                            ? "账号已在其他设备登录，请重新登录" : "登录已失效，请重新登录";
                    response.getWriter().write("{\"result\":\"unauthenticated\",\"reason\":\"" + reason
                            + "\",\"messageInfo\":\"" + message + "\"}");
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }
}
