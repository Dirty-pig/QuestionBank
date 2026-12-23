package com.extr.service;

import com.extr.controller.domain.QuestionQueryResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AiGraderTest {
    @Test void handlesReorderedResultsAndDiscardsOnlyBadOrDuplicateIds() throws Exception {
        var grader=new AiGrader(new ObjectMapper(),"","",".");
        var paper=java.util.stream.IntStream.rangeClosed(1,4).mapToObj(id->{
            var q=new QuestionQueryResult();q.setQuestionId(id);q.setQuestionPoint(5);return q;
        }).toList();
        var result=grader.parse(paper,"""
             {"grades":[{"question_id":4,"score":3,"reason":"部分正确","needs_review":false},
                        {"question_id":2,"score":2,"reason":"可疑","needs_review":false},
                        {"question_id":3,"score":6,"reason":"越界","needs_review":false},
                        {"question_id":1,"score":0,"reason":"错误","needs_review":false},
                        {"question_id":"2","score":5,"reason":"重复","needs_review":false}]}
             """);
        assertEquals(java.util.Set.of(1,4),result.keySet());
        assertEquals(3,result.get(4).score().intValue());
    }

    @Test void verifiesIdentifiersAndScoresBeforePublishing() throws Exception {
        var grader=new AiGrader(new ObjectMapper(),"","",".");
        var q=new QuestionQueryResult();
        q.setQuestionId(123);
        q.setQuestionPoint(5);
        var paper=List.of(q);
        String valid="""
                {"grades":[{"question_id":"123","score":4.5,"reason":"部分正确","needs_review":false}]}
                """;
        assertEquals(4.5,grader.parse(paper,valid).get(123).score().doubleValue());
        assertNull(grader.parse(paper,valid.replace("4.5","null").replace("false","true")).get(123).score());
        for(var bad:List.of(valid.replace("123","321"),valid.replace("123","0123"),valid.replace("4.5","6"),
                valid.replace("4.5","-1"),valid.replace("4.5","4.55"),valid.replace("false","true"),
                valid.replace("4.5","null"),valid+"{}",valid.replace("部分正确",""),
                valid.replace("部分正确","字".repeat(81)),valid.replace("4.5","\"4.5\""),
                valid.replace("4.5","4.5,\"score\":3"),"{\"grades\":[]}")) {
            assertThrows(IOException.class,()->grader.parse(paper,bad));
        }
    }
}
