import { useEffect, useRef, useState } from 'react';
import { assessmentMutation } from '../api';
import './AiGrading.css';

export type Grade = { score: number | null; reason: string };
export interface Feedback {
  state: null | 'queued' | 'running' | 'review' | 'complete' | 'cancelled' | 'retry_failed';
  ahead: number;
  attempts: number;
  grades: Record<number, Grade>;
  appeals: Record<number, {
    id: number; original: number | null; note: string; score: number | null; reply: string | null; manual: boolean;
  }>;
}

export function AiGradingToggle({checked, onChange}: {checked: boolean; onChange: (value: boolean) => void}) {
  return <label className="exam-score-toggle">
    <input type="checkbox" role="switch" checked={checked} onChange={event => onChange(event.target.checked)} />
    <span className="exam-score-toggle-track" aria-hidden="true" />
    <span>AI 评卷<small>填空和简答由 AI 评分，异常时转人工</small></span>
  </label>;
}

export function gradingActive(feedback?: Feedback | null) {
  return feedback?.state === 'queued' || feedback?.state === 'running';
}

// Wait for the previous request before scheduling another, including after a transient failure.
export function useGradeRefresh(active: boolean, refresh: (signal: AbortSignal) => Promise<void>) {
  const latest = useRef(refresh);
  useEffect(() => { latest.current = refresh; });
  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    let timer: number;
    const poll = async () => {
      let delay = 5000;
      try {
        if (!document.hidden) await latest.current(controller.signal);
      } catch {
        delay = 15000;
      }
      if (!controller.signal.aborted) timer = window.setTimeout(poll, delay);
    };
    timer = window.setTimeout(poll, 3500);
    return () => { controller.abort(); window.clearTimeout(timer); };
  }, [active]);
}

export function GradingStatus({ feedback }: { feedback?: Feedback | null }) {
  if (gradingActive(feedback)) return <div className="grading-status" role="status">
    <span className="grading-spinner" aria-hidden="true" />
    <strong>{feedback?.state === 'queued'
      ? (feedback.attempts ? '等待自动重试' : '等待 AI 评分') + (feedback.ahead ? ' · 前方 ' + feedback.ahead + ' 份' : '')
      : '正在 AI 评分' + (feedback && feedback.attempts > 1 ? ' · 第 ' + feedback.attempts + ' 次尝试' : '')}</strong>
    <span>出分后自动更新，离开页面不影响评分。</span>
  </div>;
  if (feedback?.state === 'retry_failed') return <div className="grading-status" role="status">
    本次 AI 重评未完成，已保留原成绩和评分依据。
  </div>;
  return feedback?.state === 'review' ? <div className="grading-status" role="status">
    部分题目需人工复核，复核后可查看最终成绩。
  </div> : null;
}

type ScoreRow = {id: number; score?: number | null; max: number};
export function ScoreSummary({rows, feedback}: {rows: ScoreRow[]; feedback?: Feedback | null}) {
  const dialog = useRef<HTMLDialogElement>(null);
  return <div className="grading-summary">
    <GradingStatus feedback={feedback} />
    <button type="button" className="ghost-button" onClick={() => dialog.current?.showModal()}>查看评分</button>
    <dialog className="grading-dialog" ref={dialog} aria-label="逐题评分">
      <div className="panel-heading"><h3>逐题评分</h3>
        <button type="button" className="ghost-button" onClick={() => dialog.current?.close()}>关闭</button></div>
      <GradingStatus feedback={feedback} />
      <p>选择题号查看答案、解析和评分依据。</p>
      <div className="grading-grid">{rows.map(({id,score,max},i) =>
        <button type="button" key={id} onClick={() => {
          dialog.current?.close();
          document.getElementById('score-' + id)?.scrollIntoView({ block: 'start' });
        }}>
          <span>第 {i + 1} 题</span><strong>{score == null ? '待评分' : score + ' / ' + max + ' 分'}</strong>
        </button>)}</div>
    </dialog>
  </div>;
}

export function GradeReason({ grade, original }: { grade?: Grade; original?: boolean }) {
  return grade ? <div className="grade-reason">
    <b>{original ? '原评分依据' : '评分依据'}{grade.score != null && ' · ' + grade.score + ' 分'}</b>
    <p>{grade.reason}</p>
  </div> : null;
}

export function QuestionFeedback({kind, attempt, qid, feedback, canAppeal, choice}: {
  kind: 'self' | 'exam'; attempt: number; qid: number; feedback?: Feedback | null; canAppeal: boolean; choice?: {score?: number | null; max: number};
}) {
  const appeal = feedback?.appeals?.[qid];
  const original = appeal?.original ?? choice?.score;
  const rule = choice && original != null ? {
    score: original,
    reason: original === choice.max ? '所选选项与参考答案一致，得满分。'
      : '选择题须与参考答案完全一致，漏选、错选或未作答均不得分。',
  } : undefined;
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [sent, setSent] = useState('');
  const [note, setNote] = useState('');
  const [error, setError] = useState('');
  async function submit() {
    setBusy(true);
    setError('');
    try {
      await assessmentMutation('/api/app/student/grade-appeals/' + kind + '/' + attempt + '/' + qid, 'POST', { note: note.trim() });
      setSent(note.trim());
      setOpen(false);
    } catch (e) {
      setError(e instanceof Error ? e.message : '申诉提交失败');
    } finally { setBusy(false); }
  }
  return <div className="question-feedback">
    <GradeReason grade={feedback?.grades?.[qid] ?? rule} original={!!appeal && !appeal.manual && appeal.score != null} />
    {appeal && !appeal.manual && <div className="grade-reason">
      <b>{appeal.reply ? '申诉已处理' : '申诉待复核'}</b><p>{appeal.note}</p>
      {appeal.reply && <p>管理员回复{appeal.score != null && '（' + appeal.original + ' → ' + appeal.score + ' 分）'}：{appeal.reply}</p>}
    </div>}
    {sent && <p role="status">已提交申诉，等待管理员复核。{sent}</p>}
    {canAppeal && !sent && (!appeal || appeal.manual) && (open ?
      <form className="grading-form" onSubmit={event => { event.preventDefault(); void submit(); }}>
        <label>申诉理由<textarea rows={3} maxLength={500} required value={note} disabled={busy}
          placeholder="请指出有异议的评分点和相关作答内容" onChange={event => setNote(event.target.value)} /></label>
        {error && <p role="alert" className="error-banner">{error}</p>}
        <div className="secondary-actions"><small>{note.length} / 500</small>
          <button type="button" className="ghost-button" disabled={busy} onClick={() => setOpen(false)}>取消</button>
          <button type="submit" className="primary-button" disabled={busy || !note.trim()}>提交申诉</button></div>
      </form> : <button type="button" className="ghost-button" onClick={() => setOpen(true)}>对本题评分申诉</button>)}
  </div>;
}
