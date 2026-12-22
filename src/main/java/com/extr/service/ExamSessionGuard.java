package com.extr.service;

import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** A navigation lock belongs to the current login session, never to the whole account. */
@Service
public class ExamSessionGuard {
    public static final String ATTRIBUTE = "QuesBank.activeExam";
    private final JdbcTemplate db;
    private final ExamAudienceService audience;

    public ExamSessionGuard(JdbcTemplate db, ExamAudienceService audience) {
        this.db = db;
        this.audience = audience;
    }

    private record ActiveExam(int userId, int paperId, int historyId) implements Serializable {}

    public Integer activePaper(HttpSession session, int userId) {
        if (session == null) return null;
        synchronized (session) {
            Object value = session.getAttribute(ATTRIBUTE);
            if (!(value instanceof ActiveExam active)) return null;
            if (active.userId() != userId || !audience.allowed(active.paperId(), userId)
                    || db.queryForList("select id from et_user_exam_history where id=? and user_id=? "
                            + "and exam_paper_id=? and submit_time is null", Integer.class,
                            active.historyId(), userId, active.paperId()).isEmpty()) {
                session.removeAttribute(ATTRIBUTE);
                return null;
            }
            return active.paperId();
        }
    }

    public void requireCanEnter(HttpSession session, int userId, int paperId) {
        Integer active = activePaper(session, userId);
        if (active != null && active != paperId)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "正在进行另一场考试，请先完成当前考试");
    }

    public void entered(HttpSession session, int userId, Map<String, Object> payload) {
        synchronized (session) {
            if (Boolean.TRUE.equals(payload.get("submitted"))) {
                completed(session, userId, ((Number) payload.get("examHistoryId")).intValue());
            } else {
                session.setAttribute(ATTRIBUTE, new ActiveExam(userId,
                        ((Number) payload.get("examPaperId")).intValue(),
                        ((Number) payload.get("examHistoryId")).intValue()));
            }
        }
    }

    public void completed(HttpSession session, int userId, int historyId) {
        if (session == null) return;
        synchronized (session) {
            Object value = session.getAttribute(ATTRIBUTE);
            if (value instanceof ActiveExam active && active.userId() == userId && active.historyId() == historyId)
                session.removeAttribute(ATTRIBUTE);
        }
    }

    public void clear(HttpSession session) {
        if (session != null) synchronized (session) { session.removeAttribute(ATTRIBUTE); }
    }
}
