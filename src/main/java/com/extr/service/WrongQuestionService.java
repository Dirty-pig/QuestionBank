package com.extr.service;

import com.extr.controller.domain.QuestionQueryResult;
import com.extr.controller.domain.QuestionImproveResult;
import com.extr.controller.domain.WrongQuestionItem;
import com.extr.domain.question.KnowledgePoint;
import com.extr.domain.question.QuestionHistory;
import com.extr.domain.question.UserQuestionHistory;
import com.extr.persistence.QuestionMapper;
import com.extr.security.UserInfo;
import jakarta.servlet.http.HttpSession;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WrongQuestionService {
    public static final int LIST_LIMIT = 20;
    public static final int TRAINING_LIMIT = 5;
    private static final int SCAN_LIMIT = 200;
    private static final int PRACTICE_SCAN_WINDOWS = 5;
    private final Semaphore readers = new Semaphore(8);
    private final QuestionService service;
    private final QuestionMapper mapper;
    private final CategoryAccessService access;

    public WrongQuestionService(QuestionService service, QuestionMapper mapper, CategoryAccessService access) {
        this.service = service;
        this.mapper = mapper; this.access = access;
    }

    /** Nonblocking global concurrency cap plus a session-local, bounded rate window. */
    public Guard acquire(HttpSession session) {
        synchronized (session) {
            long now = System.currentTimeMillis();
            long[] window = (long[]) session.getAttribute("wrong-question-rate");
            if (window == null || now - window[0] >= 10000) window = new long[]{now, 0};
            if (window[1] >= 30) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "请求较频繁，请稍后重试");
            window[1]++;
            session.setAttribute("wrong-question-rate", window);
        }
        if (!readers.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "训练服务繁忙，请稍后重试");
        return new Guard();
    }

    public final class Guard implements AutoCloseable {
        private boolean closed;
        @Override public void close() { if (!closed) { closed = true; readers.release(); } }
    }

    public List<KnowledgePoint> allowedPoints(UserInfo user) {
        return access.points(user);
    }

    public List<KnowledgePoint> allowedPoints(UserInfo user, int fieldId) {
        if (fieldId == 0) return allowedPoints(user);
        if (fieldId < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "题库参数无效");
        if (access.access(user.getUserid()).fields().stream().noneMatch(field -> field.fieldId() == fieldId))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "没有该题库的访问权限");
        return allowedPoints(user).stream().filter(point -> point.getFieldId() == fieldId).toList();
    }

    public List<QuestionImproveResult> countByPointName(List<KnowledgePoint> points) {
        return countByPointName(points, 0);
    }

    public List<QuestionImproveResult> countByPointName(List<KnowledgePoint> points, int stageId) {
        List<Integer> pointIds = points.stream().map(KnowledgePoint::getPointId).distinct().toList();
        return pointIds.isEmpty() ? List.of() : mapper.countTrainingQuestionsByPointName(pointIds, stageId);
    }

    public record Batch(List<WrongQuestionItem> items, int nextCursor, boolean hasMore,
                        List<KnowledgePoint> points, int pageSize) {}

    /** Cursor is a question ID, not an offset into a changing wrong-answer collection. */
    public Batch page(UserInfo user, int after, int pointId, int typeId, int requested,
                      boolean wrongOnly, boolean training, List<Integer> selected) {
        return page(user, after, pointId, typeId, requested, wrongOnly, training, selected, null);
    }

    public Batch page(UserInfo user, int after, int pointId, int typeId, int requested,
                      boolean wrongOnly, boolean training, List<Integer> selected, String pointName) {
        return page(user, after, pointId, typeId, requested, wrongOnly, training, selected, pointName, null, 0, 0);
    }

    public Batch page(UserInfo user, int after, int pointId, int typeId, int requested,
                      boolean wrongOnly, boolean training, List<Integer> selected, String pointName,
                      UserQuestionHistory practicedHistory, int fieldId, int stageId) {
        if (stageId < 0 || (wrongOnly && (fieldId != 0 || stageId != 0)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "练习筛选参数无效");
        if (pointName != null && (pointId != 0 || pointName.isBlank() || pointName.length() > 100))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "练习知识点参数无效");
        if (after < 0 || pointId < 0 || typeId < 0 || typeId > 7 || requested < 1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页或筛选参数无效");
        int size = Math.min(requested, training ? TRAINING_LIMIT : LIST_LIMIT);
        List<KnowledgePoint> points = allowedPoints(user, fieldId);
        if(pointId>0) access.requirePoint(user,pointId);
        if(selected!=null) access.requireQuestions(user,selected);
        List<Integer> scope = points.stream()
                .filter(p -> pointId == 0 || p.getPointId() == pointId)
                .filter(p -> pointName == null || pointName.equals(p.getPointName()))
                .map(KnowledgePoint::getPointId).distinct().toList();
        if (scope.isEmpty()) return new Batch(List.of(), after, false, points, size);
        if (!wrongOnly && selected == null && practicedHistory != null && practicedHistory.getHistory() != null) {
            return unpracticedPage(scope, after, typeId, size, points, practicedHistory, stageId);
        }
        List<WrongQuestionItem> rows;
        boolean remaining = false;
        int scannedThrough = after;
        if (wrongOnly) {
            UserQuestionHistory history = service.getUserQuestionHistoryByUserId(user.getUserid());
            Map<Integer, QuestionHistory> wrong = history == null || history.getHistory() == null
                    ? Collections.emptyMap() : history.getHistory().getOrDefault(0, Collections.emptyMap());
            Set<Integer> allowed = new HashSet<>(scope);
            // The legacy history is one XML value. Only scan a bounded candidate batch into SQL;
            // never fetch all question bodies or send this collection to the client.
            List<QuestionHistory> candidates = wrong.values().stream().filter(Objects::nonNull)
                    .filter(q -> q.getQuestionId() > after)
                    .filter(q -> typeId == 0 || q.getQuestionTypeId() == typeId || (typeId == 1 && q.getQuestionTypeId() == 2))
                    .filter(q -> selected == null || selected.contains(q.getQuestionId()))
                    .sorted(Comparator.comparingInt(QuestionHistory::getQuestionId))
                    .limit(SCAN_LIMIT + 1).toList();
            remaining = candidates.size() > SCAN_LIMIT;
            List<QuestionHistory> scan = candidates.subList(0, Math.min(candidates.size(), SCAN_LIMIT));
            if (scan.isEmpty()) return new Batch(List.of(), after, false, points, size);
            scannedThrough = scan.get(scan.size() - 1).getQuestionId();
            rows = mapper.getPracticeTrainingPage(scope, after, typeId, size + 1, scan.stream().map(QuestionHistory::getQuestionId).toList(), 0);
        } else {
            rows = mapper.getPracticeTrainingPage(scope, after, typeId, size + 1, selected, stageId);
        }
        boolean extra = rows.size() > size;
        List<WrongQuestionItem> items = rows.subList(0, Math.min(rows.size(), size));
        int cursor = extra || !wrongOnly ? (items.isEmpty() ? after : items.get(items.size() - 1).questionId()) : scannedThrough;
        return new Batch(new ArrayList<>(items), cursor, extra || remaining, points, size);
    }

    private Batch unpracticedPage(List<Integer> scope, int after, int typeId, int size,
                                 List<KnowledgePoint> points, UserQuestionHistory history, int stageId) {
        List<WrongQuestionItem> items = new ArrayList<>(size);
        int cursor = after;
        for (int window = 0; window < PRACTICE_SCAN_WINDOWS; window++) {
            var rows = mapper.getPracticeTrainingPage(scope, cursor, typeId, SCAN_LIMIT + 1, null, stageId);
            boolean hasMore = rows.size() > SCAN_LIMIT;
            for (var question : rows.subList(0, Math.min(rows.size(), SCAN_LIMIT))) {
                if (!practiced(history, question.questionId())) {
                    if (items.size() == size) return new Batch(items, cursor, true, points, size);
                    items.add(question);
                }
                cursor = question.questionId();
            }
            if (!hasMore) return new Batch(items, cursor, false, points, size);
        }
        return new Batch(items, cursor, true, points, size);
    }

    private boolean practiced(UserQuestionHistory history, int questionId) {
        for (var bucket : history.getHistory().values()) {
            var record = bucket == null ? null : bucket.get(questionId);
            if (record != null && record.recordedAttempts() > 0) return true;
        }
        return false;
    }

    public List<Integer> parseSelected(String ids) {
        if (ids == null || ids.isBlank()) return null;
        if (ids.length() > 55) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "每批最多加载5道题");
        try {
            List<Integer> result = Arrays.stream(ids.split(",", -1)).map(Integer::valueOf).distinct().toList();
            if (result.isEmpty() || result.size() > TRAINING_LIMIT || result.stream().anyMatch(id -> id <= 0)) throw new IllegalArgumentException();
            return result;
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "题目参数无效，每批最多5道题");
        }
    }

    public List<QuestionQueryResult> hydrate(List<WrongQuestionItem> items) {
        if (items.isEmpty()) return List.of();
        if (items.size() > TRAINING_LIMIT) throw new IllegalArgumentException("Unbounded training batch");
        // Resolve exactly the validated question/point pairs, so a multi-class question
        // cannot leak metadata from another knowledge class.
        return mapper.getValidatedTrainingQuestions(items);
    }
}
