package com.extr.controller;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.extr.security.UserInfo;
import com.extr.service.MemberExamService;

@RestController
@RequestMapping("/api/app/student/exams")
public class MemberExamController {
    private final MemberExamService service;
    public MemberExamController(MemberExamService service){this.service=service;}
    @PostMapping("/draft")
    public Object draft(@RequestBody MemberExamService.DraftRequest request,@AuthenticationPrincipal UserInfo user){return service.saveDraft(request,user.getUserid());}
}
