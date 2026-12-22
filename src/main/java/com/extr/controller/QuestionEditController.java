package com.extr.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.extr.security.UserInfo;
import com.extr.service.QuestionEditService;

@RestController
@RequestMapping("/api/app/admin/questions/{questionId}/edit")
public class QuestionEditController {
    private final QuestionEditService editor;

    public QuestionEditController(QuestionEditService editor) {
        this.editor = editor;
    }

    @GetMapping
    public QuestionEditService.View load(@PathVariable int questionId) {
        return editor.load(questionId);
    }

    @PutMapping
    public Map<String, String> save(@PathVariable int questionId, @RequestBody QuestionEditService.Form input,
            @AuthenticationPrincipal UserInfo actor) throws Exception {
        editor.update(questionId, actor.getUserid(), input);
        return Map.of("result", "success");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> failure(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("result", "error", "messageInfo", error.getReason()));
    }
}
