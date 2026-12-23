package com.extr.service;

import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import jakarta.annotation.PreDestroy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("!test")
public class AiGradingJob {
    private final GradingWorkflow workflow;
    private final AiGrader grader;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy=new AtomicBoolean();

    public AiGradingJob(GradingWorkflow workflow,AiGrader grader) {
        this.workflow=workflow;
        this.grader=grader;
    }

    @Scheduled(fixedDelay=2000,initialDelay=5000)
    public void dispatch() {
        if (!busy.compareAndSet(false,true)) return;
        worker.execute(()->{
            try { runOne(); }
            catch (RuntimeException ex) { warn(ex); }
            finally { busy.set(false); }
        });
    }

    private void runOne() {
        var job=workflow.claim();
        if (job==null) return;
        try {
            var sheet=workflow.load(job.kind(),job.id(),null);
            var grades=grader.configured()
                    ? grader.grade(job,workflow.outstanding(job,sheet),sheet.answers())
                    : Map.<Integer,GradingRecords.Grade>of();
            workflow.accept(job,sheet,grades,grader.configured());
        } catch (InterruptedException interrupted) {
            workflow.retry(job);
            Thread.currentThread().interrupt();
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("AI worker failed job={} error={}",job,ex.getClass().getSimpleName());
            workflow.failed(job);
        }
    }

    private void warn(Exception ex) {
        org.slf4j.LoggerFactory.getLogger(getClass()).warn("Grading job failed: {}",ex.getClass().getSimpleName());
    }

    @PreDestroy
    void stop() { worker.shutdownNow(); }
}
