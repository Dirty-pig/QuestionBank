package com.extr.controller;

import com.extr.security.UserInfo;
import com.extr.security.UserAccessPolicy;
import com.extr.service.ExamAudienceService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/app/admin")
public class ExamAudienceController {
    private final ExamAudienceService service;
    private final UserAccessPolicy policy;
    public ExamAudienceController(ExamAudienceService service,UserAccessPolicy policy){this.service=service;this.policy=policy;}
    @GetMapping("/exam-papers/{id}/audience") public Object roster(@PathVariable int id){return service.roster(id);}
    @PutMapping("/exam-papers/{id}/audience") public Object save(@PathVariable int id,@RequestBody ExamAudienceService.Selection selection,@AuthenticationPrincipal UserInfo user){return service.save(id,selection,false,user.getUserid());}
    @GetMapping("/exam-candidates")
    public Object candidates(@RequestParam(defaultValue="0") int stageId,
            @RequestParam(defaultValue="") String search, @RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="false") boolean all, @RequestParam(defaultValue="") String department,
            @RequestParam(defaultValue="false") boolean unassigned) {
        return service.candidates(stageId, search, page, all, department.trim(), unassigned);
    }
    @GetMapping("/member-stages") public Object assignments(){return service.stageAssignments();}
    public record Stage(int stageId){}
    @PutMapping("/users/{id}/stage") public Object stage(@PathVariable int id,@RequestBody Stage stage){
        policy.requireManageableUser(id);
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"成员阶段已改为按注册时间自动计算，不支持手动设置");
    }
}
