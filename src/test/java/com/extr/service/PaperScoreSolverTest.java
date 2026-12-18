package com.extr.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.extr.controller.domain.QuestionQueryResult;

class PaperScoreSolverTest {
    private QuestionQueryResult q(int id, int type, float score) {
        QuestionQueryResult q = new QuestionQueryResult();
        q.setQuestionId(id); q.setQuestionTypeId(type); q.setQuestionPoint(score); return q;
    }
    @Test void matchesScoresWithoutReuseAndHandlesZeroType() {
        List<QuestionQueryResult> pool = new ArrayList<>();
        for (int i = 1; i <= 20; i++) pool.add(q(i, i % 2 + 1, 2.5f));
        for (int i = 21; i <= 35; i++) pool.add(q(i, 4, 2));
        for (int i = 36; i <= 40; i++) pool.add(q(i, 5, 4));
        var result = PaperScoreSolver.solve(pool, 1000, new double[]{50,30,20}, 42);
        assertEquals(100, result.questions().stream().mapToDouble(QuestionQueryResult::getQuestionPoint).sum());
        assertEquals(result.questions().size(), result.questions().stream().map(QuestionQueryResult::getQuestionId).distinct().count());
        var zero = PaperScoreSolver.solve(pool, 100, new double[]{100,0,0}, 43);
        assertEquals(10, zero.questions().stream().mapToDouble(QuestionQueryResult::getQuestionPoint).sum());
        assertTrue(zero.questions().stream().allMatch(x -> x.getQuestionTypeId() <= 2));
    }
    @Test void seedIsReproducibleAndDifferentSeedsCanChooseDifferentQuestions() {
        List<QuestionQueryResult> pool = new ArrayList<>();
        for (int i = 1; i <= 60; i++) pool.add(q(i, 1, 5));
        var first = PaperScoreSolver.solve(pool, 1000, new double[]{100,0,0}, 1).questions();
        assertEquals(first, PaperScoreSolver.solve(pool, 1000, new double[]{100,0,0}, 1).questions());
        assertNotEquals(first, PaperScoreSolver.solve(pool, 1000, new double[]{100,0,0}, 2).questions());
    }
    @Test void impossibleScoreTerminatesAndResourceExhaustionIsReported() {
        List<QuestionQueryResult> pool = new ArrayList<>();
        for (int i = 1; i <= 100; i++) pool.add(q(i, 1, 3));
        var result = PaperScoreSolver.solve(pool, 1000, new double[]{100,0,0}, 42);
        assertEquals(99, result.questions().stream().mapToDouble(QuestionQueryResult::getQuestionPoint).sum());
        assertFalse(result.exhausted());
        assertTrue(PaperScoreSolver.solve(pool, 1000, new double[]{100,0,0}, 42, 1, 1000000000).exhausted());
        assertTrue(PaperScoreSolver.solve(List.of(), 1000, new double[]{50,30,20}, 42).questions().isEmpty());
    }
}
