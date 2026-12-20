package com.extr.service;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.*;
import org.springframework.context.annotation.Profile;
@Component @EnableScheduling @Profile("!test")
public class ExamCollectionJob {
 private final ExamOperationsService ops;private final MemberExamService exams;
 public ExamCollectionJob(ExamOperationsService ops,MemberExamService exams){this.ops=ops;this.exams=exams;}
 @Scheduled(fixedDelay=15000,initialDelay=30000) public void collect(){
  // bounded work, no in-memory queue or full-table answer materialization
  var ids=ops.jdbc().queryForList("select history_id from et_exam_summary where submitted_at is null and deadline<=? order by deadline limit 50",Integer.class,System.currentTimeMillis());
  var legacy=ops.jdbc().queryForList("select h.id from et_user_exam_history h left join et_exam_summary s on s.history_id=h.id where s.history_id is null order by h.id limit 10",Integer.class);
  ids.addAll(legacy);
  for(int id:ids)try{exams.reconcile(id);}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Exam reconciliation failed for {}: {}",id,e.getClass().getSimpleName());}
 }
}
