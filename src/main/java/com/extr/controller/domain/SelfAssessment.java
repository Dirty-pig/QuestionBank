package com.extr.controller.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public final class SelfAssessment {
    private SelfAssessment() {}

    public record BankMembership(int stageId, int fieldId, int questionId) {}
    public record Bank(int fieldId, String name, int questionCount) {}
    public record SelectedBank(int fieldId, String name) {}
    public record Start(int stageId, Integer fieldId, List<Integer> fieldIds) {}
    public record Pool(int questionCount) {}
    public record Answers(Integer revision, Map<Integer, String> answers) {}
    public record Attempt(int id, int stageId, int fieldId, String bankName, List<SelectedBank> banks, long createdAt,
                          Long submittedAt, BigDecimal totalPoints, BigDecimal earnedPoints, boolean passed) {}
    public record Application(int id, int userId, String memberName, String email, int stageId,
                              String stageName, String status, Integer paperId, String paperName,
                              long requestedAt, Long reviewedAt, String reviewNote) {}
    public record Stage(int id, String name, List<Bank> banks, int passCount, int markedQuestionCount,
                        Attempt active, Application application) {}
    public record Overview(List<Stage> stages, List<Attempt> recent, int passesRequired) {}
    public record Item(Map<String, Object> question, String html, String outcome, BigDecimal earnedPoints,
                       boolean reviewMarked, String referenceAnswer, String analysis) {}
    public record Sheet(Attempt attempt, int revision, List<Item> items, Map<Integer, String> answers,
                        Map<String, Integer> sourceCounts, com.extr.service.GradingRecords.Feedback feedback) {}
    public record Review(String decision, Integer paperId, String note) {}
    public record FormalPaper(int id, String name, int status, Integer stageId) {}
    public record ApplicationPage(List<Application> items, int page, int totalPages) {}
}
