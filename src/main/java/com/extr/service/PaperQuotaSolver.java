package com.extr.service;

import java.util.*;
import com.extr.controller.domain.PaperAssembly.Item;
import com.extr.controller.domain.PaperAssembly.Quota;

/** Searches bounded, disjoint question pools. Each question contributes to exactly one quota. */
final class PaperQuotaSolver {
    record Result(List<Item> items, boolean exhausted) {}
    private record Choice(Item item, int units, List<Integer> groups) {}
    private record Path(Choice choice, Path previous, int count) {}
    private record Plan(Path group, Plan previous, int count, double deviation) {}
    private static final int LIMIT = PaperScoreSolver.MAX_QUESTIONS;

    private static final class Budget {
        final long deadline = System.nanoTime() + 3_000_000_000L;
        long steps;
        void tick() {
            if (++steps > 30_000_000L || (steps % 4096 == 0 && System.nanoTime() > deadline)) throw new BudgetReached();
        }
    }
    private static final class BudgetReached extends RuntimeException {}

    static Result solve(List<Item> pool, Map<Integer, Set<String>> membership, List<Quota> quotas, int total, long seed) {
        List<Quota> active = quotas.stream().filter(q -> q.ratio().signum() > 0).toList();
        List<Choice> single = new ArrayList<>(), shared = new ArrayList<>();
        Map<String, Integer> indexes = new HashMap<>();
        for (int i = 0; i < active.size(); i++) indexes.put(active.get(i).key(), i);
        int[] available = new int[active.size()];
        for (Item item : pool) {
            int units = PaperAssemblyService.units(PaperAssemblyService.decimal(item.question().getQuestionPoint()));
            if (units > total) continue;
            var groups = membership.getOrDefault(item.question().getQuestionId(), Set.of()).stream()
                    .map(indexes::get).filter(Objects::nonNull).sorted().toList();
            if (groups.isEmpty()) continue;
            groups.forEach(group -> available[group]++);
            (groups.size() == 1 ? single : shared).add(new Choice(item, units, groups));
        }
        if (Arrays.stream(available).anyMatch(n -> n == 0)) return new Result(List.of(), false);
        double[] targets = active.stream().mapToDouble(q -> total * q.ratio().doubleValue() / 100).toArray();
        Random random = new Random(seed);
        Budget budget = new Budget();
        Plan best = null;
        boolean exhausted = false;
        try {
            for (int attempt = 0; attempt < (shared.isEmpty() ? 1 : 8); attempt++) {
                List<List<Choice>> buckets = new ArrayList<>();
                for (int i = 0; i < active.size(); i++) buckets.add(new ArrayList<>());
                int[] capacity = new int[active.size()];
                for (Choice choice : single) {
                    int i = choice.groups().get(0);
                    buckets.get(i).add(choice);
                    capacity[i] += choice.units();
                }
                Collections.shuffle(shared, random);
                shared.sort(Comparator.comparingInt(choice -> choice.groups().size()));
                for (Choice choice : shared) {
                    int selected = -1;
                    double bestLoad = Double.POSITIVE_INFINITY;
                    for (int i : choice.groups()) {
                        double load = (capacity[i] + choice.units()) / targets[i] + (attempt == 0 ? 0 : random.nextDouble() * attempt / 3);
                        if (load < bestLoad) { bestLoad = load; selected = i; }
                    }
                    buckets.get(selected).add(choice);
                    capacity[selected] += choice.units();
                }
                buckets.forEach(list -> Collections.shuffle(list, random));
                // Look for exact quotas first, even if reaching them takes more questions.
                Plan plan = combine(buckets, targets, total, 0, budget);
                if (plan != null) { best = plan; break; }
                plan = combine(buckets, targets, total, 5 * total / 100.0, budget);
                if (plan != null && (best == null || plan.deviation() < best.deviation())) best = plan;
            }
        } catch (BudgetReached limit) {
            exhausted = true;
        }
        if (best == null) return new Result(List.of(), exhausted || !shared.isEmpty());
        List<Item> items = new ArrayList<>();
        for (int i = active.size() - 1; i >= 0; i--) {
            for (Path path = best.group(); path != null; path = path.previous())
                items.add(path.choice().item().inGroup(active.get(i).key()));
            best = best.previous();
        }
        Collections.reverse(items);
        items.sort(Comparator.comparingInt(i -> PaperScoreSolver.group(i.question().getQuestionTypeId())));
        return new Result(items, exhausted);
    }

    private static Plan combine(List<List<Choice>> buckets, double[] targets, int total, double tolerance, Budget budget) {
        Plan[] previous = new Plan[total + 1];
        previous[0] = new Plan(null, null, 0, 0);
        List<Integer> combined = List.of(0);
        for (int i = 0; i < buckets.size(); i++) {
            int lower = Math.max(1, (int) Math.ceil(targets[i] - tolerance - 0.000001));
            int upper = Math.min(total, (int) Math.floor(targets[i] + tolerance + 0.000001));
            if (lower > upper) return null;
            Path[] perBucket = new Path[upper + 1];
            for (Choice choice : buckets.get(i)) {
                int units = choice.units();
                for (int score = upper; score >= units; score--) {
                    budget.tick();
                    Path head = perBucket[score - units];
                    if (score != units && head == null) continue;
                    int count = head == null ? 1 : head.count() + 1;
                    if (count <= LIMIT && (perBucket[score] == null || perBucket[score].count() > count))
                        perBucket[score] = new Path(choice, head, count);
                }
            }
            Plan[] next = new Plan[total + 1];
            List<Integer> reachable = new ArrayList<>();
            for (int score = lower; score <= upper; score++) {
                Path path = perBucket[score];
                if (path == null) continue;
                for (int subtotal : combined) {
                    budget.tick();
                    int sum = subtotal + score;
                    if (sum > total) break;
                    Plan head = previous[subtotal];
                    int count = head.count() + path.count();
                    if (count > LIMIT) continue;
                    double deviation = head.deviation() + Math.abs(score - targets[i]);
                    if (next[sum] == null) reachable.add(sum);
                    if (next[sum] == null || next[sum].count() > count
                            || next[sum].count() == count && next[sum].deviation() > deviation)
                        next[sum] = new Plan(path, head, count, deviation);
                }
            }
            if (reachable.isEmpty()) return null;
            reachable.sort(Integer::compare);
            combined = reachable;
            previous = next;
        }
        return previous[total];
    }
}
