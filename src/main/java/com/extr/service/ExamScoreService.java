package com.extr.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.extr.domain.exam.ExamHistory;
import com.extr.domain.exam.ExamPaper;

/** The database keeps raw marks. A published paper's immutable policy defines its reported scale. */
@Service
public class ExamScoreService {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private final JdbcTemplate db;

    public ExamScoreService(JdbcTemplate db) { this.db = db; }

    public record Policy(boolean enabled, BigDecimal initialTotal, int initialPass) {
        public BigDecimal percent() {
            return BigDecimal.valueOf(initialPass).multiply(HUNDRED).divide(initialTotal, 2, RoundingMode.HALF_UP).stripTrailingZeros();
        }
    }

    public record Basis(Policy policy, BigDecimal rawTotal, int rawPass) {
        public boolean scaled() { return policy != null && policy.enabled(); }
        public Number finalScore(Number raw) {
            if (raw == null || !scaled()) return raw;
            return decimal(raw).multiply(HUNDRED).divide(rawTotal, 2, RoundingMode.HALF_UP);
        }
        public boolean passed(Number raw) {
            if (raw == null) return false;
            return scaled()
                    ? decimal(raw).multiply(policy.initialTotal()).compareTo(rawCutoffProduct()) >= 0
                    : decimal(raw).compareTo(BigDecimal.valueOf(rawPass)) >= 0;
        }
        public BigDecimal rawCutoffProduct() { return rawTotal.multiply(BigDecimal.valueOf(policy.initialPass())); }
        public void describe(Map<String, Object> payload, Number raw) {
            if (!scaled()) return;
            payload.put("scaledScore", true);
            payload.put("scoreMax", 100);
            payload.put("rawTotal", rawTotal);
            payload.put("rawPointGet", raw);
            payload.put("passPercent", policy.percent());
        }
    }

    public Policy policy(int id) {
        var found = db.query("select enabled,initial_total,initial_pass from et_exam_score_policy where paper_id=?",
                (r, i) -> new Policy(r.getBoolean("enabled"), r.getBigDecimal("initial_total"), r.getInt("initial_pass")), id);
        return found.isEmpty() ? null : found.get(0);
    }

    public Basis basis(int paper, Number rawTotal, int rawPass) {
        return new Basis(policy(paper), decimal(rawTotal), rawPass);
    }

    public boolean aiGrading(int paper) {
        return db.queryForObject("select count(*) from et_ai_paper where paper_id=?", Integer.class, paper) > 0;
    }

    public void setAiGrading(int paper, boolean enabled) {
        if (aiGrading(paper) == enabled) return;
        if (enabled) db.update("insert into et_ai_paper(paper_id) values(?)", paper);
        else db.update("delete from et_ai_paper where paper_id=?", paper);
    }

    public void decorate(ExamPaper paper) {
        if (paper == null) return;
        paper.setAiGrading(aiGrading(paper.getId()));
        Policy stored = policy(paper.getId());
        if (stored != null) {
            paper.setScaledScore(stored.enabled());
            paper.setInitialPassPercent(stored.percent());
        }
    }

    /** Called in the same transaction as the insert, or while holding the draft paper's lock. */
    public void create(int paper, BigDecimal total, int pass, boolean enabled) {
        if (total.signum() <= 0 || total.compareTo(BigDecimal.valueOf(1_000_000)) > 0
                || pass < 0 || total.compareTo(BigDecimal.valueOf(pass)) < 0
                || total.stripTrailingZeros().scale() > 6) {
            if (!enabled) return; // Compatibility for old empty, unconfigured drafts.
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "启用百分制前请设置有效的初始卷面满分和及格分");
        }
        db.update("insert into et_exam_score_policy(paper_id,enabled,initial_total,initial_pass) values(?,?,?,?)",
                paper, enabled ? 1 : 0, total, pass);
    }

    public void setMode(ExamPaper current, boolean enabled) {
        Policy stored = policy(current.getId());
        if (stored == null) create(current.getId(), decimal(current.getTotal_point()), current.getPass_point(), enabled);
        else db.update("update et_exam_score_policy set enabled=? where paper_id=?", enabled ? 1 : 0, current.getId());
    }

    public void copy(int from, int to) {
        db.update("insert into et_ai_paper(paper_id) select ? from et_ai_paper where paper_id=?", to, from);
        db.update("insert into et_exam_score_policy(paper_id,enabled,initial_total,initial_pass) "
                + "select ?,enabled,initial_total,initial_pass from et_exam_score_policy where paper_id=?", to, from);
    }

    public void validateForPublish(int paper, Object content, Number storedTotal) {
        Policy stored = policy(paper);
        if (stored == null || !stored.enabled()) return;
        BigDecimal actual = BigDecimal.ZERO;
        try {
            if (content == null) throw new IllegalArgumentException();
            String xml;
            if (content instanceof java.sql.Clob clob) {
                if (clob.length() > 2_000_000) throw new IllegalArgumentException();
                xml = clob.getSubString(1, (int) clob.length());
            } else xml = content.toString();
            if (xml.length() > 2_000_000) throw new IllegalArgumentException();
            var list = com.extr.util.xml.Object2Xml.toBean(xml, List.class);
            if (list.isEmpty() || list.size() > 1000) throw new IllegalArgumentException();
            Set<Integer> ids = new HashSet<>();
            for (Object value : list) {
                var q = (com.extr.controller.domain.QuestionQueryResult) value;
                var point = decimal(q.getQuestionPoint());
                PaperAssemblyService.units(point);
                if (!ids.add(q.getQuestionId())) throw new IllegalArgumentException();
                actual = actual.add(point);
            }
            if (actual.compareTo(decimal(storedTotal)) == 0) return;
        } catch (RuntimeException | java.sql.SQLException invalid) {
            // Report the same corrective action for invalid snapshots or inconsistent totals.
        }
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                "卷面总分或题目分值无效，请在试卷详情重新保存题目后发布");
    }

    public record HistoryDisplay(Basis basis, boolean pending) {
        public Number finalScore(Number raw) { return pending ? null : basis.finalScore(raw); }
    }

    /** List pages stay light and never have to parse the exam snapshots. */
    public Map<Integer, HistoryDisplay> historyDisplays(List<ExamHistory> history) {
        if (history.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(history.size(), "?"));
        Map<Integer, HistoryDisplay> map = new HashMap<>();
        db.query("select h.id,p.total_point,p.pass_point,g.initial_total,g.initial_pass,s.grade_status "
                + "from et_user_exam_history h join et_exam_paper p on p.id=h.exam_paper_id "
                + "join et_exam_score_policy g on g.paper_id=p.id and g.enabled=1 "
                + "left join et_exam_summary s on s.history_id=h.id where h.id in (" + placeholders + ")", r -> {
            Policy policy = new Policy(true, r.getBigDecimal("initial_total"), r.getInt("initial_pass"));
            var basis = new Basis(policy, decimal(r.getBigDecimal("total_point")), r.getInt("pass_point"));
            map.put(r.getInt("id"), new HistoryDisplay(basis, "pending".equals(r.getString("grade_status"))));
        }, history.stream().map(ExamHistory::getHistId).toArray());
        return map;
    }

    public static BigDecimal decimal(Number value) {
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }
}
