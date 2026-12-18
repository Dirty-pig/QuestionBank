package com.extr.controller;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes={AppApiController.class,MemberExamController.class,ExamAudienceController.class,ExamManagementController.class,ExamLifecycleController.class,CategoryAccessController.class,DepartmentController.class})
public class MemberExamErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> failure(ResponseStatusException error){
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("result","error","messageInfo",error.getReason()==null?"考试请求失败":error.getReason()));
    }
}
