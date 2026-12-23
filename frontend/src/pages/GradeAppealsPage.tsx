import { useEffect, useState } from 'react';
import { assessmentMutation, request } from '../api';
import { GradeReason, type Grade } from '../components/AiGrading';
import { assessmentDate } from '../selfAssessment';
import { ReviewPrompt, reviewImage, type ReviewQuestion } from './ExamManagementPage';

const api = '/api/app/admin/grade-appeals';
type Ticket = {
  id: number; kind: 'self' | 'exam'; name: string; title: string; note: string; manual: boolean;
  original: number | null; createdAt: number; reviewedAt: number | null; score: number | null; reply?: string;
};
type Detail = {
  ticket: Ticket; question?: ReviewQuestion; number: number; version: number; current: number | null;
  answer?: { answer: string; images?: string[] }; grade?: Grade;
};

export function GradeAppealsPage() {
  const [done, setDone] = useState(false);
  const [page, setPage] = useState(1);
  const [rows, setRows] = useState<Ticket[]>();
  const [selected, setSelected] = useState<number>();
  const [revision, setRevision] = useState(0);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  useEffect(() => {
    const abort = new AbortController();
    setError('');
    setRows(undefined);
    request<Ticket[]>(api + '?done=' + done + '&page=' + page, {signal:abort.signal})
      .then(items => {
        if (abort.signal.aborted) return;
        if (!items.length && page > 1) setPage(page - 1);
        else setRows(items);
      }).catch(e => { if (!abort.signal.aborted) setError(e.message); });
    return () => abort.abort();
  }, [done, page, revision]);

  if (selected != null) return <Review key={selected} id={selected} onClose={saved => {
    setSelected(undefined);
    setMessage(saved === 'retry' ? '该卷未完成的题目已重新排队。' : saved ? '复核结果已保存，成员可在原答卷查看。' : '');
    setRevision(value => value + 1);
  }} />;

  return <div className="page-stack">
    <section className="panel">
      <div className="panel-heading">
        <div><h2>评分申诉</h2><p>处理成员提出的评分异议和需人工复核的自考题目。</p></div>
        <div className="secondary-actions">{[false,true].map(value =>
          <button key={String(value)} className={value === done ? 'primary-button' : 'ghost-button'}
            aria-pressed={value === done} onClick={() => { setDone(value); setPage(1); setMessage(''); }}>
            {value ? '已处理' : '待复核'}
          </button>)}</div>
      </div>
      {message && <p role="status">{message}</p>}
      {error && <p className="error-banner">{error} <button onClick={() => setRevision(v => v + 1)}>重试</button></p>}
      {!rows && !error && <p role="status">正在读取复核记录…</p>}
      {rows?.length === 0 && <p className="page-state">{done ? '暂无已处理记录' : '暂无待复核题目'}</p>}
      {!!rows?.length && <>
        <div className="table-shell"><table className="data-table">
          <thead><tr><th>成员</th><th>答卷</th><th>原因</th><th>原分</th>{done && <th>复核分</th>}<th>提交时间</th><th>操作</th></tr></thead>
          <tbody>{rows.slice(0,20).map(t => <tr key={t.id}>
            <td>{t.name}</td><td>{t.kind === 'self' ? '自考' : '考试'} · {t.title}</td>
            <td>{t.manual ? '人工复核' : '成员申诉'} · {t.note.slice(0,30)}{t.note.length > 30 && '…'}</td>
            <td>{t.original ?? '—'}</td>{done && <td>{t.score ?? '已关闭'}</td>}
            <td>{assessmentDate.format(t.createdAt)}</td>
            <td><button className="ghost-button" onClick={() => setSelected(t.id)}>{done ? '查看' : '复核'}</button></td>
          </tr>)}</tbody>
        </table></div>
        <div className="secondary-actions">
          <button className="ghost-button" disabled={page === 1} onClick={() => setPage(page-1)}>上一页</button>
          <span>第 {page} 页</span>
          <button className="ghost-button" disabled={rows.length <= 20} onClick={() => setPage(page+1)}>下一页</button>
        </div>
      </>}
    </section>
  </div>;
}

function Review({id,onClose}: {id: number; onClose: (saved: boolean | 'retry') => void}) {
  const [data, setData] = useState<Detail>();
  const [score, setScore] = useState('');
  const [reply, setReply] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => {
    const abort = new AbortController();
    request<Detail>(api + '/' + id, {signal:abort.signal}).then(detail => {
      if (!abort.signal.aborted) {
        setData(detail);
        setScore(detail.current == null ? '' : String(detail.current));
      }
    }).catch(e => { if (!abort.signal.aborted) setError(e.message); });
    return () => abort.abort();
  }, [id]);

  async function retry() {
    if (busy || !window.confirm('重新评阅这份自考中尚未复核的题目？已复核分数将保留，未保存的输入将丢弃。')) return;
    setBusy(true);
    try {
      await assessmentMutation(api + '/' + id + '/retry', 'POST');
      onClose('retry');
    } catch (e) {
      setError(e instanceof Error ? e.message : '重新排队失败');
      setBusy(false);
    }
  }

  async function save() {
    if (!data || !score || busy) return;
    setBusy(true);
    setError('');
    try {
      await assessmentMutation(api + '/' + id, 'PUT', { version: data.version, score:Number(score), reply:reply.trim() });
      onClose(true);
    } catch (e) {
      setError(e instanceof Error ? e.message : '保存失败');
      setBusy(false);
    }
  }

  const t = data?.ticket;
  const q = data?.question;
  return <div className="page-stack">
    <section className="panel">
      <div className="panel-heading"><h2>评分复核</h2>
        <button className="ghost-button" disabled={busy} onClick={() => onClose(false)}>返回列表</button>
      </div>
      {!data && !error && <p role="status">正在读取答卷…</p>}
      {t && <><h3>{t.name} · {t.title}</h3>
        <p className="grading-note"><b>{t.manual ? '人工复核' : '申诉理由'}：</b>{t.note}</p>
        {t.manual && t.reviewedAt == null && <button type="button" disabled={busy}
          className="ghost-button" onClick={() => void retry()}>重新加入 AI 评卷队列</button>}
        {t.reviewedAt != null && <p className="grading-note">处理结果：{t.score != null && t.score + ' 分 · '}{t.reply}</p>}
      </>}
      {q && data && <article className="exam-review-card">
        <ReviewPrompt question={q} number={data.number} response={data.answer?.answer} />
        <p className="exam-answer-text"><b>成员答案：</b>{data.answer?.answer || (data.answer?.images?.length ? '见图片' : '未作答')}</p>
        {data.answer?.images?.map(src => <p className="grading-note" key={src}>
          {reviewImage(src,'作答图片，点击放大')}</p>)}
        <p className="exam-reference-text"><b>参考答案：</b>{q.answer}</p>
        <p className="exam-reference-text"><b>解析：</b>{q.analysis || '暂无'}</p>
        <GradeReason grade={data.grade} />
        <p>申诉时得分 {data.ticket.original ?? '—'} · 当前得分 {data.current ?? '—'} · 满分 {q.questionPoint}</p>
        {data.ticket.reviewedAt == null && <form className="grading-form" onSubmit={event => {event.preventDefault(); void save();}}>
          <label>复核分数<input type="number" min={0} max={q.questionPoint} step="0.1" value={score} required
            disabled={busy} onChange={event => setScore(event.target.value)} /></label>
          <label>复核说明<textarea rows={3} required maxLength={500} disabled={busy} value={reply}
            placeholder="说明维持或调整得分的依据，成员可见" onChange={event => setReply(event.target.value)} /></label>
          <div><button type="submit" className="primary-button" disabled={busy || !score || !reply.trim()}>
            {busy ? '保存中…' : '确认复核并更新成绩'}</button></div>
        </form>}
      </article>}
      {error && <p role="alert" className="error-banner">{error}</p>}
    </section>
  </div>;
}
