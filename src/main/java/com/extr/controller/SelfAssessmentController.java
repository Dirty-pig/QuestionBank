package com.extr.controller;

import com.extr.controller.domain.SelfAssessment.*;
import com.extr.security.UserInfo;
import com.extr.service.SelfAssessmentApplications;
import com.extr.service.SelfAssessmentService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/app")
public class SelfAssessmentController {
    private final SelfAssessmentService assessments;
    private final SelfAssessmentApplications applications;

    public SelfAssessmentController(SelfAssessmentService assessments, SelfAssessmentApplications applications) {
        this.assessments = assessments;
        this.applications = applications;
    }

    @GetMapping("/student/self-assessments")
    public Overview overview(@AuthenticationPrincipal UserInfo user) {
        return assessments.overview(user);
    }

    @GetMapping("/student/self-assessments/stages/{stageId}/pool")
    public Pool pool(@AuthenticationPrincipal UserInfo user, @PathVariable int stageId,
                     @RequestParam List<Integer> fieldIds) {
        return assessments.pool(user, stageId, fieldIds);
    }

    @PostMapping("/student/self-assessments/attempts")
    public Attempt start(@AuthenticationPrincipal UserInfo user, @RequestBody Start input) {
        return assessments.start(user, input);
    }

    @GetMapping("/student/self-assessments/attempts/{id}")
    public Sheet read(@AuthenticationPrincipal UserInfo user, @PathVariable int id, HttpServletRequest request) {
        return assessments.get(user, id, baseUrl(request));
    }

    @PutMapping("/student/self-assessments/attempts/{id}/draft")
    public Sheet draft(@AuthenticationPrincipal UserInfo user, @PathVariable int id,
                       @RequestBody Answers input, HttpServletRequest request) {
        return assessments.save(user, id, input, false, baseUrl(request));
    }

    @PostMapping("/student/self-assessments/attempts/{id}/submit")
    public Sheet submit(@AuthenticationPrincipal UserInfo user, @PathVariable int id,
                        @RequestBody Answers input, HttpServletRequest request) {
        return assessments.save(user, id, input, true, baseUrl(request));
    }

    @PostMapping("/student/self-assessments/stages/{stageId}/application")
    public Application apply(@AuthenticationPrincipal UserInfo user, @PathVariable int stageId) {
        return applications.apply(user, stageId);
    }

    @GetMapping("/admin/self-assessments/applications")
    public ApplicationPage list(@RequestParam(defaultValue = "pending") String status,
                                @RequestParam(defaultValue = "1") int page) {
        return applications.list(status, page);
    }

    @GetMapping("/admin/self-assessments/formal-papers")
    public List<FormalPaper> papers(@RequestParam int stageId) {
        return applications.papers(stageId);
    }

    @PutMapping("/admin/self-assessments/applications/{id}")
    public Application review(@AuthenticationPrincipal UserInfo user, @PathVariable int id, @RequestBody Review input) {
        return applications.review(id, input, user);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> failure(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("result", "error",
                "messageInfo", error.getReason() == null ? "自考请求失败" : error.getReason()));
    }

    private String baseUrl(HttpServletRequest request) {
        return ServletUriComponentsBuilder.fromContextPath(request).build().toUriString() + "/";
    }
}
