package com.extr.service;

import com.extr.domain.exam.ExamHistory;
import com.extr.domain.question.KnowledgePoint;
import com.extr.domain.question.QuestionHistory;
import com.extr.domain.question.UserQuestionHistory;
import com.extr.persistence.ExamMapper;
import com.extr.persistence.QuestionMapper;
import com.extr.security.UserInfo;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.stereotype.Service;

/** Read-only workbench data, using the same knowledge scope as the practice entry. */
@Service
public class DashboardService {
    private final QuestionMapper questions;
    private final CategoryAccessService access;
    private final ExamMapper exams;
    private final QuestionService questionService;
    private final ExamScoreService scores;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.of("Asia/Shanghai"));

    public DashboardService(QuestionMapper questions, ExamMapper exams, QuestionService questionService, CategoryAccessService access,
            ExamScoreService scores) {
        this.questions = questions; this.access = access;
        this.exams = exams;
        this.questionService = questionService;
        this.scores = scores;
    }

    public Map<String, Object> build(UserInfo user, List<KnowledgePoint> points) {
        Map<Integer, String> names = new TreeMap<>();
        if (points != null) for (KnowledgePoint point : points) names.put(point.getPointId(), point.getPointName());
        List<Integer> pointIds = new ArrayList<>(names.keySet());
        int total = pointIds.isEmpty() ? 0 : questions.countDashboardQuestions(pointIds);
        UserQuestionHistory history = user == null ? null : access.visibleHistory(questionService.getUserQuestionHistoryByUserId(user.getUserid()),user);
        Map<Integer, QuestionHistory> wrong = history == null || history.getHistory() == null
                ? Collections.emptyMap() : history.getHistory().getOrDefault(0, Collections.emptyMap());
        List<QuestionHistory> candidates = wrong.values().stream()
                .filter(item -> item != null && names.containsKey(item.getPointId())).toList();
        Set<Integer> validIds = new HashSet<>();
        // Bound SQL parameters even for a long-lived account's history.
        for (int start = 0; start < candidates.size(); start += 200) {
            validIds.addAll(questions.getDashboardWrongQuestionIds(pointIds,
                    candidates.subList(start, Math.min(start + 200, candidates.size()))));
        }
        Map<Integer, Integer> counts = new TreeMap<>();
        Set<Integer> counted = new HashSet<>();
        for (QuestionHistory item : candidates) {
            if (validIds.contains(item.getQuestionId()) && counted.add(item.getQuestionId())) {
                counts.merge(item.getPointId(), 1, Integer::sum);
            }
        }
        List<Map<String, Object>> groups = new ArrayList<>();
        counts.forEach((id, count) -> groups.add(Map.of("pointId", id, "pointName", names.get(id), "amount", count)));
        List<Map<String, Object>> recent = new ArrayList<>();
        List<ExamHistory> histories = user == null ? List.of() : exams.getDashboardRecentExams(user.getUserid());
        var displays = scores.historyDisplays(histories);
        for (ExamHistory exam : histories) {
            var item = new LinkedHashMap<String, Object>(Map.of("histId", exam.getHistId(), "examPaperId", exam.getExamPaperId(),
                    "paperName", exam.getPaperName(), "pointGet", exam.getPointGet(),
                    "submitTime", TIME.format(exam.getSubmitTime().toInstant())));
            var display = displays.get(exam.getHistId());
            if (display != null) {
                item.put("pointGet", display.finalScore(exam.getPointGet()));
                item.put("scaledScore", true);
            }
            recent.add(item);
        }
        return Map.of("practiceQuestionCount", total, "wrongQuestionCount", counted.size(),
                "wrongGroups", groups, "recentExams", recent);
    }
}
