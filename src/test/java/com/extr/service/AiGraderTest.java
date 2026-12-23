package com.extr.service;

import com.extr.controller.domain.QuestionQueryResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AiGraderTest {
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
                valid.replace("4.5","null"),valid+"{}",valid.replace("部分正确",""),"{\"grades\":[]}")) {
            assertThrows(IOException.class,()->grader.parse(paper,bad));
        }
    }
}
