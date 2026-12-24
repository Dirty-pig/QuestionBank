import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { fetchSelfAssessmentApplications, fetchSelfAssessmentPapers, reviewSelfAssessmentApplication } from '../api';
import { applicationStatus, assessmentDate } from '../selfAssessment';
import type { SelfAssessmentApplication, SelfAssessmentApplicationPage, SelfAssessmentFormalPaper } from '../selfAssessment';

type ReviewMode = 'approved' | 'rejected';

export function SelfAssessmentApplicationsPage() {
  const [status, setStatus] = useState('pending');
  const [page, setPage] = useState(1);
  const [tick, setTick] = useState(0);
  const [data, setData] = useState<SelfAssessmentApplicationPage>();
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [target, setTarget] = useState<{ item: SelfAssessmentApplication; mode: ReviewMode }>();

  useEffect(() => {
    const abort = new AbortController();
    setData(undefined);
    setError('');
    fetchSelfAssessmentApplications(status, page, abort.signal).then(value => {
      if (!abort.signal.aborted) setData(value);
    }).catch(reason => {
      if (!abort.signal.aborted) setError(reason.message);
    });
    return () => abort.abort();
  }, [status, page, tick]);

  return <div className="page-stack self-assessment">
    <section className="panel">
      <div className="panel-heading">
        <div><h2>正式考核申请</h2><p>成员完成阶段自考后，可申请加入对应阶段的正式考试名单。</p></div>
        <Link className="ghost-button" to="/admin/exam-papers">查看正式试卷</Link>
      </div>
      <div className="secondary-actions">
        <label className="self-status-filter">审核状态<select value={status} onChange={event => {
          setStatus(event.target.value); setPage(1); setNotice('');
        }}>
          <option value="pending">待审核</option><option value="approved">已通过</option>
          <option value="rejected">未通过</option><option value="all">全部申请</option>
        </select></label>
        <button className="ghost-button" onClick={() => setTick(value => value + 1)}>刷新</button>
      </div>
      {notice && <p className="status-note" role="status">{notice}</p>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      {!data && !error && <p className="page-state" role="status">正在加载申请…</p>}
      {data?.items.length === 0 && <p className="page-state">当前没有符合条件的申请。</p>}
      {!!data?.items.length && <div className="table-shell"><table className="data-table">
        <thead><tr><th scope="col">成员</th><th scope="col">阶段</th><th scope="col">申请时间</th>
          <th scope="col">状态</th><th scope="col">正式考试</th><th scope="col">操作</th></tr></thead>
        <tbody>{data.items.map(item => <tr key={item.id}>
          <td className="account-identity"><strong>{item.memberName}</strong><small className="member-account">{item.email}</small></td>
          <td>{item.stageName}</td><td>{assessmentDate.format(item.requestedAt)}</td>
          <td><span className={'member-state' + (item.status === 'approved' ? '' : ' is-locked')}>{applicationStatus[item.status]}</span></td>
          <td>{item.paperId && item.paperName ? <Link to={'/admin/exam-papers/' + item.paperId + '/manage'}>{item.paperName}</Link> : '—'}
            {item.reviewNote && <small className="member-account">{item.reviewNote}</small>}</td>
          <td>{item.status === 'pending' ? <div className="member-list-actions">
            <button className="primary-button" onClick={() => setTarget({ item, mode: 'approved' })}>确认加入</button>
            <button className="ghost-button" onClick={() => setTarget({ item, mode: 'rejected' })}>不通过</button>
          </div> : '—'}</td>
        </tr>)}</tbody>
      </table></div>}
      {data && data.totalPages > 1 && <div className="pagination-bar">
        <button className="ghost-button" disabled={data.page <= 1} onClick={() => setPage(data.page - 1)}>上一页</button>
        <span>{data.page} / {data.totalPages}</span>
        <button className="ghost-button" disabled={data.page >= data.totalPages} onClick={() => setPage(data.page + 1)}>下一页</button>
      </div>}
    </section>
    {target && <ApplicationReviewDialog {...target} onClose={() => setTarget(undefined)} onDone={item => {
      setTarget(undefined);
      setNotice(item.status === 'approved' ? item.memberName + ' 已加入「' + item.paperName + '」' : '已保存审核结果');
      setTick(value => value + 1);
    }} />}
  </div>;
}

function ApplicationReviewDialog({ item, mode, onClose, onDone }: {
  item: SelfAssessmentApplication;
  mode: ReviewMode;
  onClose: () => void;
  onDone: (result: SelfAssessmentApplication) => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [papers, setPapers] = useState<SelfAssessmentFormalPaper[]>();
  const [selected, setSelected] = useState(0);
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const approve = mode === 'approved';

  useEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => { if (element?.open) element.close(); };
  }, []);

  useEffect(() => {
    if (!approve) return;
    const abort = new AbortController();
    fetchSelfAssessmentPapers(item.stageId, abort.signal).then(result => {
      if (!abort.signal.aborted) setPapers(result);
    }).catch(reason => {
      if (!abort.signal.aborted) setError(reason.message);
    });
    return () => abort.abort();
  }, [approve, item.stageId]);

  async function submit() {
    setBusy(true);
    setError('');
    try {
      onDone(await reviewSelfAssessmentApplication(item.id, mode, approve ? selected : undefined, note.trim()));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '提交审核失败');
    } finally {
      setBusy(false);
    }
  }

  return <dialog ref={dialog} className="panel self-assessment-dialog" aria-labelledby="self-review-title"
    onCancel={event => { event.preventDefault(); if (!busy) onClose(); }}>
    <div className="panel-heading"><h3 id="self-review-title">{approve ? '确认加入正式考试' : '不通过申请'}</h3></div>
    <p>{item.memberName} · {item.stageName}</p>
    {approve && <>
      <label>正式考试<select value={selected} disabled={busy || !papers?.length} onChange={event => setSelected(Number(event.target.value))}>
        <option value={0}>{papers ? '请选择试卷' : '正在加载试卷…'}</option>
        {papers?.map(paper => <option value={paper.id} key={paper.id}>
          {paper.name} · {paper.status === 0 ? '草稿' : '已发布'}{paper.stageId ? '' : ' · 待关联阶段'}
        </option>)}
      </select></label>
      {papers?.length === 0 && <p>暂无可加入的试卷。请选择草稿或已配置考试名单的正式试卷。</p>}
      {!!papers?.length && <p>首次加入时会把这份试卷关联到「{item.stageName}」阶段。</p>}
    </>}
    <label>审核说明（选填）<textarea rows={3} maxLength={200} value={note} disabled={busy} onChange={event => setNote(event.target.value)} /></label>
    {error && <p className="error-banner" role="alert">{error}</p>}
    <div className="secondary-actions">
      <button className="ghost-button" disabled={busy} onClick={onClose}>取消</button>
      <button className="primary-button" disabled={busy || (approve && selected === 0)} onClick={() => void submit()}>
        {approve ? '确认加入名单' : '确认不通过'}
      </button>
    </div>
  </dialog>;
}
