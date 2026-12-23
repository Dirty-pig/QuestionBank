package com.extr.controller.domain;

import java.math.BigDecimal;
import java.util.List;
import com.extr.domain.question.QuestionContent;

/** Contracts for administrator-only, unsaved paper previews. */
public final class PaperAssembly {
    private PaperAssembly() { }
    public record Scope(String field, List<String> points) { }
    public record Quota(String key, BigDecimal ratio) { }
    public record Stage(int id, String name) { }
    public record Membership(int questionId, String bucket) { }
    public record Config(String name, BigDecimal total, int passPoint, int duration,
            String paperType, List<BigDecimal> ratios, List<Scope> scopes,
            String ratioMode, List<Quota> quotas, boolean scaledScore, boolean aiGrading) {
        public Config(String name, BigDecimal total, int passPoint, int duration, String paperType,
                List<BigDecimal> ratios, List<Scope> scopes, String ratioMode, List<Quota> quotas, boolean scaledScore) {
            this(name, total, passPoint, duration, paperType, ratios, scopes, ratioMode, quotas, scaledScore, false);
        }
        public Config(String name, BigDecimal total, int passPoint, int duration,
                String paperType, List<BigDecimal> ratios, List<Scope> scopes) {
            this(name, total, passPoint, duration, paperType, ratios, scopes, null, null, false);
        }
    }
    public record Edit(String generationId, int revision, int questionId,
            Integer replacementId, String fingerprint, BigDecimal score) { }
    public record Save(String generationId, int revision, boolean ignoreRatioWarning) { }
    public record Item(QuestionQueryResult question, QuestionContent body, String fingerprint, String ratioGroup) {
        public Item(QuestionQueryResult question, QuestionContent body, String fingerprint) {
            this(question, body, fingerprint, null);
        }
        public Item inGroup(String group) { return new Item(question, body, fingerprint, group); }
    }
    public record Stat(String name, BigDecimal targetScore, BigDecimal actualScore,
            BigDecimal targetRatio, double actualRatio, int count) { }
    public record Preview(String generationId, int revision, Config config, List<Item> items,
            List<Stat> stats, BigDecimal actualTotal, boolean canSave, boolean canForceSave, String code, String messageInfo,
            int excludedCount, List<Integer> candidateCounts) { }
    public static class CategoryRow {
        private String field;
        private String point;
        private int amount;
        public String getField() { return field; }
        public void setField(String value) { field = value; }
        public String getPoint() { return point; }
        public void setPoint(String value) { point = value; }
        public int getAmount() { return amount; }
        public void setAmount(int value) { amount = value; }
    }
}
