package com.extr.controller;
import com.extr.service.ExamLifecycleService;
import com.extr.security.UserInfo;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
@RestController @RequestMapping("/api/app/admin/paper-lifecycle")
public class ExamLifecycleController {
 private final ExamLifecycleService service;
 public ExamLifecycleController(ExamLifecycleService service){this.service=service;}
 @GetMapping public Object list(@RequestParam(defaultValue="active") String bucket,@RequestParam(defaultValue="0") int type,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="10") int size){return service.list(bucket,type,search,page,size);}
 @PostMapping("/{id}/ai-grading")
 public Object startAiGrading(@PathVariable int id, @AuthenticationPrincipal UserInfo user) {
  return service.startAiGrading(id,user.getUserid());
 }
 @PostMapping("/{id}/ai-grading/{history}")
 public Object regrade(@PathVariable int id,@PathVariable int history,@RequestParam int version,
                       @AuthenticationPrincipal UserInfo user) {
  return service.regrade(id,history,version,user.getUserid());
 }
 public record EndRequest(String reason){}
 @PostMapping("/{id}/end") public Object end(@PathVariable int id,@RequestBody EndRequest input,@AuthenticationPrincipal UserInfo user){return service.end(id,input.reason(),user.getUserid());}
 @PostMapping("/{id}/copy") public Object copy(@PathVariable int id,@AuthenticationPrincipal UserInfo user){return service.copy(id,user.getUserid());}
}
