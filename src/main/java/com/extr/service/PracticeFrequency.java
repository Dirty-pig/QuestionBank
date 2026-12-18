package com.extr.service;

import com.extr.domain.question.AnswerStage;
import com.extr.domain.question.KnowledgePoint;
import com.extr.domain.question.UserQuestionHistory;
import java.util.*;

/** Only count IDs in the authorized catalogue. History by itself never grants access. */
public record PracticeFrequency(Group overview, List<Group> points, List<Group> stages) {
    public record Membership(int id, String point, int stage, String type) {}
    public record Group(String name, int total, long attempts, int once, int twice, int more, List<Group> types) {}

    private static final class Counter {
        final String name;
        final Set<Integer> seen = new HashSet<>();
        final Map<String, Counter> types = new TreeMap<>();
        long attempts;
        int once, twice, more;
        Counter(String name) { this.name = name; }

        void count(int id, int times) {
            if (!seen.add(id)) return;
            attempts += times;
            if (times == 1) once++;
            else if (times == 2) twice++;
            else if (times >= 3) more++;
        }
        Group result() {
            return new Group(name, seen.size(), attempts, once, twice, more,
                    types.values().stream().map(Counter::result).toList());
        }
    }

    public static PracticeFrequency summarize(UserQuestionHistory history, List<KnowledgePoint> points,
            List<AnswerStage> stages, List<Membership> memberships) {
        Map<Integer, Integer> counts = new HashMap<>();
        if (history != null && history.getHistory() != null) {
            for (var bucket : history.getHistory().values()) {
                if (bucket == null) continue;
                bucket.forEach((id, item) -> {
                    if (item != null) counts.merge(id, item.recordedAttempts(), Math::max);
                });
            }
        }
        var all = new Counter("全部题目");
        Map<String, Counter> byPoint = new LinkedHashMap<>();
        Map<Integer, Counter> byStage = new LinkedHashMap<>();
        for (var p : points) byPoint.computeIfAbsent(p.getPointName(), Counter::new);
        for (var s : stages) byStage.put(s.getStageId(), new Counter(s.getStageName()));
        for (var row : memberships) {
            int times = counts.getOrDefault(row.id(), 0);
            all.count(row.id(), times);
            byPoint.computeIfAbsent(row.point(), Counter::new).count(row.id(), times);
            var stage = byStage.get(row.stage());
            if (stage != null) {
                stage.count(row.id(), times);
                stage.types.computeIfAbsent(row.type(), Counter::new).count(row.id(), times);
            }
        }
        return new PracticeFrequency(all.result(), byPoint.values().stream().map(Counter::result).toList(),
                byStage.values().stream().map(Counter::result).toList());
    }
}
