package com.extr.service;

import com.extr.domain.question.QuestionHistory;
import com.extr.domain.question.UserQuestionHistory;
import java.util.Locale;
import java.util.Objects;
import java.util.TreeMap;

public final class PracticeGrading {
    private PracticeGrading() {}

    public static boolean matches(QuestionHistory item) {
        if (item.getQuestionTypeId() != 2) {
            return Objects.equals(item.getAnswer(), item.getMyAnswer());
        }
        String expected = choices(item.getAnswer());
        return !expected.isEmpty() && expected.equals(choices(item.getMyAnswer()));
    }

    private static String choices(String text) {
        if (text == null || text.isBlank()) return "";
        // The exam scorer compares option sets. Practice also accepts the import separator.
        String key = MemberExamService.canonical(text.replace('、', ',').toUpperCase(Locale.ROOT), 2);
        return key.matches("[A-Z]+") ? key : "";
    }

    /** Reconcile only unambiguous false negatives using the stored key, without a database write. */
    static void reconcile(UserQuestionHistory history) {
        var buckets = history.getHistory();
        if (buckets == null || buckets.get(0) == null) return;
        var entries = buckets.get(0).entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            var item = entry.getValue();
            if (item == null || item.getQuestionTypeId() != 2 || item.getExamPaperId() != 0
                    || item.isRight() || !"auto".equals(item.getGradingStatus())
                    || !Objects.equals(entry.getKey(), item.getQuestionId()) || !matches(item)) continue;
            int id = item.getQuestionId();
            if ((buckets.get(1) != null && buckets.get(1).containsKey(id))
                    || (buckets.get(-1) != null && buckets.get(-1).containsKey(id))) continue;
            entries.remove();
            item.setRight(true);
            buckets.computeIfAbsent(1, ignored -> new TreeMap<>()).put(id, item);
        }
    }
}
