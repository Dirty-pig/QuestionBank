package com.extr.controller;

import com.extr.security.UserInfo;
import com.extr.service.GradingWorkflow;
import com.extr.service.GradingWorkflow.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/app")
public class GradingController {
    private final GradingWorkflow workflow;
    public GradingController(GradingWorkflow workflow) { this.workflow=workflow; }

    public record AppealInput(String note) {}

    @PostMapping("/student/grade-appeals/{kind}/{id}/{questionId}")
    public Map<String,String> appeal(@AuthenticationPrincipal UserInfo user, @PathVariable String kind,
            @PathVariable int id,@PathVariable int questionId,@RequestBody AppealInput input) {
        workflow.appeal(user,kind,id,questionId,input.note());
        return Map.of("result","success");
    }

    @GetMapping("/admin/grade-appeals")
    public List<Ticket> list(@RequestParam(defaultValue="false") boolean done,@RequestParam(defaultValue="1") int page) {
        return workflow.list(done,page);
    }

    @GetMapping("/admin/grade-appeals/{id}")
    public Map<String,Object> detail(@PathVariable int id) { return workflow.detail(id); }

    @PostMapping("/admin/grade-appeals/{id}/retry")
    public Map<String,String> retry(@PathVariable int id) {
        workflow.retryManual(id);
        return Map.of("result","success");
    }

    @PutMapping("/admin/grade-appeals/{id}")
    public Map<String,String> resolve(@PathVariable int id,@RequestBody Decision decision,@AuthenticationPrincipal UserInfo user) {
        workflow.resolve(id,decision,user.getUserid());
        return Map.of("result","success");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> failure(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("result","error","messageInfo",
                Objects.toString(error.getReason(),"评分操作失败")));
    }
}
