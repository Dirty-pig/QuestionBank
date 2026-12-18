package com.extr.controller.domain;

/** Lightweight list row: no question XML, answer or analysis. */
public record WrongQuestionItem(int questionId, String title, int pointId,
        String pointName, int typeId, String typeName) {}
