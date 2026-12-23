import { useEffect, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { fetchExamReport, fetchExamResult } from '../api';
import type { ExamReportPayload, ExamResultPayload } from '../types';
import { protectedQuestionContent } from '../protectedQuestionContent';

import { QuestionFeedback, GradingStatus, gradingActive, useGradeRefresh } from '../components/AiGrading';

function addQuestionNo(html: string, index: number) {
  return html.replace(
    '<span class="question-no"></span>',
    `<span class="question-no">第${index + 1}题</span>`,
  );
}

export function ExamReportPage() {
  const { examPaperId } = useParams();
  const [query] = useSearchParams();
  const historyId = query.get('historyId') || undefined;
  const navigate = useNavigate();
  const [payload, setPayload] = useState<ExamReportPayload | null>(null);
  const [result, setResult] = useState<ExamResultPayload | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    if (!examPaperId) {
      return;
    }
    const controller = new AbortController();
    setError('');
    setPayload(null);
    setResult(null);
    Promise.all([fetchExamReport(examPaperId, historyId, controller.signal), fetchExamResult(examPaperId, historyId, controller.signal)])
      .then(([reportPayload, resultPayload]) => {
        if (controller.signal.aborted) return;
        setPayload(reportPayload);
        setResult(resultPayload);
      })
      .catch((requestError) => {
        if (!controller.signal.aborted) setError(requestError instanceof Error ? requestError.message : '加载失败');
      });
    return () => controller.abort();
  }, [examPaperId, historyId]);

  useGradeRefresh(gradingActive(payload?.feedback), async signal => {
    if (!examPaperId) return;
    const report = await fetchExamReport(examPaperId, historyId, signal);
    if (signal.aborted) return;
    if (!gradingActive(report.feedback)) {
      const next = await fetchExamResult(examPaperId, historyId, signal);
      if (!signal.aborted) setResult(next);
    }
    if (!signal.aborted) setPayload(report);
  });

  if (error) {
    return <div className="error-banner">{error}</div>;
  }
  if (!payload || !result) {
    return <div className="page-state">正在加载答卷分析...</div>;
  }
  if (!payload.items.length) {
    return <div className="page-state">该试卷暂无答卷记录。</div>;
  }

  const pending = (payload.gradingStatus ?? result.gradingStatus) === 'pending';
  const pointGet = payload.pointGet ?? result.pointGet;
  const passed = payload.passed ?? result.passed;
  const scaled = payload.scaledScore ?? result.scaledScore;
  const counts = payload.statistics ?? result.statistics ?? {
    total: payload.items.length, right: result.right, partial: result.partial ?? 0, wrong: result.wrong,
    pending: result.pending ?? 0, unrecorded: result.unrecorded ?? 0,
  };
  const groups = payload.knowledgeStats ?? Object.fromEntries(Object.entries(result.knowledgeStats || {}).map(([name, stats]) => [name, {
    total: stats.sum, right: stats.rightTimes, partial: stats.partialTimes ?? 0, wrong: stats.wrongTimes,
    pending: stats.pendingTimes ?? 0, unrecorded: stats.unrecordedTimes ?? 0,
  }]));

  return (
    <div className="page-stack exam-report-page">
      <section className="panel">
        <div className="panel-heading">
          <h2>答卷分析</h2>
          <span>{result.submitTime || '已提交'}</span>
        </div>
        <div className="action-row">
          <button className="ghost-button" type="button" onClick={() => navigate(-1)}>
            返回上一页
          </button>
        </div>
      </section>
      {result.submitted ? (
        <section className="panel">
          <div className="panel-heading">
            <h2>考试结果</h2>
            <span>共 {counts.total} 题 · {pending ? '待批阅' : passed ? '已通过' : '未通过'}</span>
          </div>
          <GradingStatus feedback={payload.feedback} />
          <div className="hero-metrics">
            <div className="metric-card">
              <span>{scaled ? '百分制成绩' : '得分'}</span>
              <strong>{pending ? '待批阅' : pointGet ?? '—'}{scaled && !pending && pointGet != null ? ' / 100' : ''}</strong>
              {scaled && <small>{!pending && `卷面 ${payload.rawPointGet ?? result.rawPointGet ?? '—'} / ${payload.rawTotal ?? result.rawTotal} 分 · `}及格 {payload.passPercent ?? result.passPercent}%</small>}
            </div>
            <div className="metric-card">
              <span>答对</span>
              <strong>{counts.right}</strong>
            </div>
            {counts.partial > 0 && <div className="metric-card">
              <span>部分得分</span>
              <strong>{counts.partial}</strong>
            </div>}
            <div className="metric-card">
              <span>答错（零分）</span>
              <strong>{counts.wrong}</strong>
            </div>
            {counts.pending > 0 && <div className="metric-card">
              <span>待批阅</span>
              <strong>{counts.pending}</strong>
            </div>}
            {counts.unrecorded > 0 && <div className="metric-card">
              <span>历史逐题分未记录</span>
              <strong>{counts.unrecorded}</strong>
            </div>}
          </div>
          <div className="result-list">
            {Object.entries(groups).map(([name, stat]) => (
              <article key={name} className="practice-card">
                <h3>{name}</h3>
                <p>
                  共 {stat.total} 题，答对 {stat.right} 题，零分 {stat.wrong} 题
                  {stat.partial > 0 && <>，部分得分 {stat.partial} 题</>}
                  {stat.pending > 0 && <>，待批阅 {stat.pending} 题</>}
                  {stat.unrecorded > 0 && <>，未记录 {stat.unrecorded} 题</>}
                </p>
              </article>
            ))}
          </div>
        </section>
      ) : null}
      <section className="panel question-panel protected-question-content" {...protectedQuestionContent}>
        <div className="panel-heading">
          <h2>答题记录</h2>
          <span>查看考试成绩与答题详情</span>
        </div>
        <ol className="question-render-list">
          {payload.items.map((item, index) => (
            <li key={item.question.questionId}>
              <p className="exam-answer-text">
                <strong>第 {index + 1} 题得分：</strong>
                {item.score?.status === 'graded' && item.score.earned !== null
                  ? `${item.score.earned} / ${item.score.maximum} 分`
                  : item.score?.status === 'pending' ? '待批阅' : '未记录'}
              </p>
              <div dangerouslySetInnerHTML={{ __html: addQuestionNo(item.html, index) }} />
              {payload.historyId && <QuestionFeedback kind="exam" attempt={payload.historyId}
                qid={item.question.questionId} feedback={payload.feedback}
                choice={item.question.questionTypeId < 4 ? {score: item.score?.earned, max: item.question.questionPoint} : undefined}
                canAppeal={!pending && item.score?.status === 'graded' && item.score.earned != null} />}
            </li>
          ))}
        </ol>
      </section>
    </div>
  );
}
