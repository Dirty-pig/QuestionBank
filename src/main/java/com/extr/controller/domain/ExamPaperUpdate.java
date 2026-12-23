package com.extr.controller.domain;

/** Nullable patch fields keep an omitted passing score distinct from an explicit zero. */
public record ExamPaperUpdate(String name, Integer duration, Integer pass_point, Float total_point,
        String paper_type, String summary, Boolean scaledScore, Boolean aiGrading) {
    public ExamPaperUpdate(String name, Integer duration, Integer pass_point, Float total_point,
            String paper_type, String summary, Boolean scaledScore) {
        this(name, duration, pass_point, total_point, paper_type, summary, scaledScore, null);
    }
    public ExamPaperUpdate(String name, Integer duration, Integer pass_point, Float total_point,
            String paper_type, String summary) {
        this(name, duration, pass_point, total_point, paper_type, summary, null);
    }
}
