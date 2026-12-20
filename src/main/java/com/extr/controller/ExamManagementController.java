package com.extr.controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.extr.security.UserInfo;
import com.extr.service.*;
@RestController @RequestMapping("/api/app/admin/exam-management/{paper}")
public class ExamManagementController {
 private final ExamOperationsService ops;private final MemberExamService exams;private final ExamAnalysisService analysis;
 public ExamManagementController(ExamOperationsService ops,MemberExamService exams,ExamAnalysisService analysis){this.ops=ops;this.exams=exams;this.analysis=analysis;}
 @GetMapping public Object list(@PathVariable int paper,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="") String state){return ops.list(paper,page,size,search,state);}
 @PutMapping("/settings") public Object settings(@PathVariable int paper,@RequestBody ExamOperationsService.Settings settings,@AuthenticationPrincipal UserInfo user){return ops.settings(paper,settings,user.getUserid());}
 @GetMapping("/answers/{id}") public Object answer(@PathVariable int paper,@PathVariable int id){return exams.adminAnswer(paper,id);}
 @PostMapping("/answers/{id}/return")
 public Object returnAnswer(@PathVariable int paper, @PathVariable int id,
         @RequestBody MemberExamService.ReturnRequest request, @AuthenticationPrincipal UserInfo user) {
  return exams.returnForRetake(paper, id, request, user.getUserid());
 }
 @GetMapping("/analysis") public ExamAnalysisService.Result analysis(@PathVariable int paper){return analysis.analyze(paper);}
 private final java.util.concurrent.Semaphore exportSlots=new java.util.concurrent.Semaphore(1);
 @GetMapping("/export") public void export(@PathVariable int paper,jakarta.servlet.http.HttpServletResponse response)throws java.io.IOException {
  if(!exportSlots.tryAcquire())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,"已有成绩导出任务，请稍后重试");
  try {response.setContentType("text/csv;charset=UTF-8");response.setHeader("Content-Disposition","attachment; filename=exam-"+paper+".csv");var out=response.getWriter();out.write("\uFEFF姓名,账号,作答状态,评分状态,成绩\n");
   for(int page=1;page<=10000;page++){var rows=(java.util.List<java.util.Map<String,Object>>)ops.list(paper,page,100,"","").get("items");if(rows.isEmpty())break;
    for(var row:rows){String score="submitted".equals(row.get("state"))&&!"pending".equals(row.get("grade_status"))?java.util.Objects.toString(row.get("point_get"),""):"";
     out.write(csv(row.get("name"))+","+csv(row.get("username"))+","+csv(row.get("state"))+","+csv(row.get("grade_status"))+","+csv(score)+"\n");}out.flush();if(rows.size()<100)break;}
  } finally {exportSlots.release();}
 }
 private String csv(Object raw){String text=java.util.Objects.toString(raw,"");if(text.matches("^[=+@-].*"))text="'"+text;return "\""+text.replace("\"","\"\"")+"\"";}
 @PostMapping("/answers/{id}/draft") public Object draft(@PathVariable int paper,@PathVariable int id,
         @RequestBody MemberExamService.GradeRequest marks,@AuthenticationPrincipal UserInfo user) {
  return exams.saveGradeDraft(paper,id,marks,user.getUserid());
 }
 @PostMapping("/answers/{id}") public Object mark(@PathVariable int paper,@PathVariable int id,
         @RequestBody MemberExamService.GradeRequest marks,@AuthenticationPrincipal UserInfo user) {
  return exams.review(paper,id,marks,user.getUserid());
 }
}
