package com.extr.service;

import java.util.*;
import com.extr.controller.domain.QuestionQueryResult;

/** Bounded 0/1 subset sums in tenths of a point. Each linked path is immutable. */
public final class PaperScoreSolver {
    public static final int MAX_QUESTIONS = 200;
    private record Path(QuestionQueryResult question, Path previous, int count) { }
    public record Result(List<QuestionQueryResult> questions, boolean exhausted) { }
    private PaperScoreSolver() { }

    public static int group(int type) { return type == 1 || type == 2 ? 0 : type == 4 ? 1 : 2; }

    public static Result solve(List<QuestionQueryResult> candidates, int total, double[] ratios, long seed) {
        return solve(candidates, total, ratios, seed, 60_000_000L, 3_000_000_000L);
    }

    static Result solve(List<QuestionQueryResult> candidates, int total, double[] ratios, long seed,
            long maxOperations, long maxNanos) {
        long deadline = System.nanoTime() + maxNanos;
        long operations = 0;
        boolean exhausted = false;
        Path[][] paths = new Path[3][total + 1];
        boolean[][] reachable = new boolean[3][total + 1];
        Random random = new Random(seed);
        List<QuestionQueryResult> shuffled = new ArrayList<>(candidates);
        Collections.shuffle(shuffled, random);
        for (int g = 0; g < 3; g++) reachable[g][0] = true;
        outer: for (QuestionQueryResult q : shuffled) {
            int g = group(q.getQuestionTypeId());
            if (ratios[g] == 0) continue;
            int score = Math.round(q.getQuestionPoint() * 10);
            if (score <= 0 || score > total) continue;
            for (int s = total; s >= score; s--) {
                if (++operations > maxOperations || (operations % 4096 == 0 && System.nanoTime() > deadline)) {
                    exhausted = true;
                    break outer;
                }
                if (!reachable[g][s - score]) continue;
                Path previous = paths[g][s - score];
                int count = previous == null ? 1 : previous.count + 1;
                if (count > MAX_QUESTIONS) continue;
                if (!reachable[g][s] || paths[g][s].count > count) {
                    paths[g][s] = new Path(q, previous, count);
                    reachable[g][s] = true;
                }
            }
        }
        List<List<Integer>> sums = new ArrayList<>();
        for (int g = 0; g < 3; g++) {
            List<Integer> values = new ArrayList<>();
            for (int s = 0; s <= total; s++)
                if (reachable[g][s] && (ratios[g] == 0 ? s == 0 : s > 0)) values.add(s);
            final double target = total * ratios[g] / 100;
            values.sort(Comparator.comparingDouble(s -> Math.abs(s - target)));
            sums.add(values);
        }
        int[] third = sums.get(2).stream().mapToInt(Integer::intValue).sorted().toArray();
        int[] best = null;
        int bestDistance = Integer.MAX_VALUE;
        double bestError = Double.MAX_VALUE;
        long pairs = 0;
        search: for (int a : sums.get(0)) for (int b : sums.get(1)) {
            if (++pairs > 2_000_000L || (pairs % 2048 == 0 && System.nanoTime() > deadline)) {
                exhausted = true;
                break search;
            }
            if (third.length == 0) continue;
            int remaining = total - a - b;
            int pos = Arrays.binarySearch(third, remaining);
            if (pos < 0) pos = -pos - 1;
            for (int k : new int[]{pos - 1, pos}) {
                if (k < 0 || k >= third.length) continue;
                int c = third[k];
                int count = count(paths[0][a]) + count(paths[1][b]) + count(paths[2][c]);
                if (count == 0 || count > MAX_QUESTIONS) continue;
                int actual = a + b + c;
                int distance = Math.abs(total - actual);
                double error = 0;
                int[] selected = {a, b, c};
                for (int g = 0; g < 3; g++) error = Math.max(error, Math.abs(selected[g] * 100.0 / actual - ratios[g]));
                if (distance < bestDistance || (distance == bestDistance && error < bestError)) {
                    best = selected; bestDistance = distance; bestError = error;
                    if (distance == 0 && error < 0.000001) break search;
                }
            }
        }
        List<QuestionQueryResult> result = new ArrayList<>();
        if (best != null) for (int g = 0; g < 3; g++) {
            for (Path path = paths[g][best[g]]; path != null; path = path.previous) result.add(path.question);
        }
        result.sort(Comparator.comparingInt(q -> group(q.getQuestionTypeId())));
        return new Result(result, exhausted);
    }

    private static int count(Path path) { return path == null ? 0 : path.count; }
}
