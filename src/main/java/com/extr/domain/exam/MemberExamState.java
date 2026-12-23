package com.extr.domain.exam;

import java.util.HashMap;
import com.extr.controller.domain.AnswerSheetItem;

/** Versioned answer sheet envelope; submitTime on the history row remains authoritative. */
public class MemberExamState {
    public String name;
    public float total;
    public int passPoint;
    public int durationSeconds;
    public long deadline;
    public int revision;
    public HashMap<Integer, AnswerSheetItem> answers = new HashMap<>();
}
