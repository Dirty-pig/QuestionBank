import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import {
  applyForFormalAssessment, fetchSelfAssessment, fetchSelfAssessmentPool, fetchSelfAssessments, saveSelfAssessment, startSelfAssessment,
} from '../api';
import { protectedQuestionContent } from '../protectedQuestionContent';
import { selectQuestionOption } from '../questionOptions';
import { applicationStatus, assessmentDate } from '../selfAssessment';
import type { SelfAssessmentBank, SelfAssessmentOverview, SelfAssessmentSheet } from '../selfAssessment';

import { QuestionFeedback, ScoreSummary, gradingActive, useGradeRefresh } from '../components/AiGrading';

const base = '/student/self-assessment';
const outcomeLabels = { correct: '答对', wrong: '答错', partial: '部分得分', blank: '未作答' } as const;

export function SelfAssessmentPage() {
  const { attemptId } = useParams();
  if (attemptId) {
    const id = Number(attemptId);
    if (!Number.isSafeInteger(id) || id < 1 || id > 2147483647) {
      return <p className="error-banner" role="alert">自考答卷编号无效</p>;
    }
    return <SelfAssessmentAnswerSheet key={id} id={id} />;
  }
  return <SelfAssessmentIndex />;
}

function SelfAssessmentIndex() {
  const [data, setData] = useState<SelfAssessmentOverview>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const [selections, setSelections] = useState<Record<number, number[]>>({});

  useEffect(() => {
    const abort = new AbortController();
    setError('');
    fetchSelfAssessments(abort.signal).then(result => {
      if (!abort.signal.aborted) setData(result);
    }).catch(reason => {
      if (!abort.signal.aborted) setError(reason.message);
    });
    return () => abort.abort();
  }, [retry]);

  useGradeRefresh(!!data?.recent.some(row => row.earnedPoints == null) && !busy, async signal => {
    const next = await fetchSelfAssessments(signal);
    if (!signal.aborted) setData(next);
  });

  async function generate(stageId: number, fieldIds: number[]) {
    setBusy(true);
    setError('');
    try {
      const attempt = await startSelfAssessment(stageId, fieldIds);
      navigate(base + '/' + attempt.id);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '自考组卷失败');
    } finally {
      setBusy(false);
    }
  }

  async function apply(stageId: number) {
    setBusy(true);
    setError('');
    try {
      const application = await applyForFormalAssessment(stageId);
      setData(current => current && ({
        ...current,
        stages: current.stages.map(stage => stage.id === stageId ? { ...stage, application } : stage),
      }));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '申请失败');
    } finally {
      setBusy(false);
    }
  }

  const stage = data?.stages.find(item => item.id === Number(params.get('stage')))
    ?? data?.stages.find(item => item.active)
    ?? data?.stages.find(item => item.id === data.recent[0]?.stageId)
    ?? data?.stages[0];
  const qualified = data && stage && stage.passCount >= data.passesRequired;
  const application = stage?.application;
  return <div className="page-stack self-assessment">
    <section className="panel self-assessment-stage">
      <div className="panel-heading">
        <div><h2>阶段自考</h2>
          <p>每卷 15–20 题，得分率达到 70% 即通过。不限时，可保存进度。</p></div>
        <Link className="ghost-button" to="/student/practice">去强化练习</Link>
      </div>
      {error && <div className="error-banner" role="alert">{error} {!data &&
        <button className="ghost-button" onClick={() => setRetry(value => value + 1)}>重试</button>}</div>}
      {!data && !error && <p className="page-state" role="status">正在读取自考进度…</p>}
      {data?.stages.length === 0 && <section className="self-empty"><h3>暂未找到可用的阶段题库</h3>
        <p>题库需绑定阶段题目并授权给当前账号。可以联系管理员检查题库权限。</p></section>}
      {data && stage && <>
        <div className="self-stage-controls">
          <label>自考阶段
            <select value={stage.id} disabled={busy} onChange={event => setParams({stage: event.target.value}, {replace:true})}>
              {data.stages.map(item => <option key={item.id} value={item.id}>
                {item.name}{item.active ? ' · 未交卷' : item.application ? ' · ' + applicationStatus[item.application.status]
                  : item.passCount >= data.passesRequired ? ' · 已达标' : ''}
              </option>)}
            </select>
          </label>
          <div className="self-stage-progress">
            <div className="self-progress-label">
              <span>累计通过 <strong>{stage.passCount} / {data.passesRequired} 次</strong></span>
              <span>{qualified ? '已达到考核申请条件' : '还需通过 ' + (data.passesRequired - stage.passCount) + ' 次可申请考核'}</span>
            </div>
            <progress aria-label={stage.name + '自考完成进度'} value={Math.min(stage.passCount, data.passesRequired)} max={data.passesRequired} />
          </div>
        </div>
        {stage.markedQuestionCount > 0 && <p className="self-assessment-mark">
          已标记 {stage.markedQuestionCount} 道错题，所选题库中的标记题会优先抽取
        </p>}
        {stage.active ? <div className="self-assessment-choice">
          <span>{stage.active.banks.map(bank => bank.name).join('、')} · 有一份未交卷</span>
          <Link className="primary-button" to={base + '/' + stage.active.id}>继续自考</Link>
        </div> : stage.banks.length > 0 ? <SelfAssessmentBankPicker key={stage.id} stageId={stage.id} banks={stage.banks}
          selection={selections[stage.id]} onSelect={ids => setSelections(current => ({...current, [stage.id]: ids}))}
          previousBankIds={data.recent.find(item => item.stageId === stage.id)?.banks.map(bank => bank.fieldId)}
          busy={busy} onGenerate={ids => void generate(stage.id, ids)} /> : <p>当前没有已授权题库。</p>}
        {qualified && <div className="self-assessment-application">
          {application && <div><strong>正式考核申请 · {applicationStatus[application.status]}</strong>
            {application.paperName && <p>{application.paperName}</p>}
            {application.reviewNote && <p>{application.reviewNote}</p>}</div>}
          {(!application || application.status === 'rejected') &&
            <button className="ghost-button" disabled={busy} onClick={() => void apply(stage.id)}>
              {application ? '重新申请' : '申请正式考核'}
            </button>}
          {application?.status === 'approved' && <Link className="ghost-button" to="/student/exam-papers">查看考试安排</Link>}
        </div>}
      </>}
    </section>
    {!!data?.recent.length && <section className="panel">
      <div className="panel-heading"><h3>近期自考</h3></div>
      <div className="table-shell"><table className="data-table">
        <thead><tr><th scope="col">阶段</th><th scope="col">题库</th><th scope="col">得分</th><th scope="col">结果</th>
          <th scope="col">交卷时间</th><th scope="col">答卷</th></tr></thead>
        <tbody>{data.recent.map(item => <tr key={item.id}>
          <td>{data.stages.find(stage => stage.id === item.stageId)?.name || '阶段 ' + item.stageId}</td>
          <td>{item.banks.map(bank => bank.name).join('、')}</td><td>{item.earnedPoints ?? '—'} / {item.totalPoints}</td>
          <td><span className={'member-state' + (item.passed ? '' : ' is-locked')}>{item.earnedPoints == null ? '待评分' : item.passed ? '通过' : '未通过'}</span></td>
          <td>{item.submittedAt ? assessmentDate.format(item.submittedAt) : '—'}</td>
          <td><Link to={base + '/' + item.id}>查看答卷</Link></td>
        </tr>)}</tbody>
      </table></div>
    </section>}
  </div>;
}

function SelfAssessmentBankPicker({ stageId, banks, previousBankIds, selection, onSelect, busy, onGenerate }: {
  stageId: number; banks: SelfAssessmentBank[]; previousBankIds?: number[]; busy: boolean;
  selection?: number[]; onSelect: (ids: number[]) => void;
  onGenerate: (fieldIds: number[]) => void;
}) {
  const [pool, setPool] = useState<{ key: string; count?: number; error?: string }>();
  const first = banks.find(bank => bank.questionCount >= 15) ?? banks.find(bank => bank.questionCount > 0);
  const previous = banks.filter(bank => bank.questionCount > 0 && previousBankIds?.includes(bank.fieldId));
  const selected = selection?.filter(id => banks.some(bank => bank.fieldId === id && bank.questionCount > 0)) ?? (previous.length ? previous.map(bank => bank.fieldId) : first ? [first.fieldId] : []);
  const multi = selected.length > 1;
  const key = selected.join(',');

  useEffect(() => {
    if (!multi) return;
    const abort = new AbortController();
    fetchSelfAssessmentPool(stageId, key, abort.signal).then(result => {
      if (!abort.signal.aborted) setPool({ key, count: result.questionCount });
    }).catch(reason => {
      if (!abort.signal.aborted) setPool({ key, error: reason.message });
    });
    return () => abort.abort();
  }, [stageId, multi, key]);

  const combined = pool?.key === key ? pool : undefined;
  const count = multi ? combined?.count : banks.find(bank => bank.fieldId === selected[0])?.questionCount ?? 0;

  return <div className="self-assessment-picker">
    <fieldset disabled={busy}>
      <legend>选择题库 <small>可多选，高阶段包含低阶段题目</small></legend>
      <div className="self-bank-options">
        {banks.map(bank => <label key={bank.fieldId} className={selected.includes(bank.fieldId) ? "is-selected" : undefined}>
          <input type="checkbox" checked={selected.includes(bank.fieldId)} disabled={bank.questionCount === 0}
            onChange={event => onSelect(event.target.checked
              ? [...selected, bank.fieldId] : selected.filter(id => id !== bank.fieldId))} />
          <span>{bank.name}</span><small>{bank.questionCount} 题</small>
        </label>)}
      </div>
    </fieldset>
    <div className="self-assessment-choice">
      <span role="status">已选 {selected.length} 个题库 · {combined?.error || (count === undefined ? '正在合并题库…' :
        selected.length === 0 ? '请选择题库' : '可组卷 ' + count + ' 题')}</span>
      <button className="primary-button" disabled={busy || (count ?? 0) < 15}
        onClick={() => onGenerate(selected)}>生成自考试卷</button>
      {count !== undefined && count < 15 && <small>至少需要 15 道可自动判分的题，可勾选多个题库。</small>}
    </div>
  </div>;
}

function SelfAssessmentAnswerSheet({ id }: { id: number }) {
  const [sheet, setSheet] = useState<SelfAssessmentSheet>();
  const [busy, setBusy] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [retry, setRetry] = useState(0);
  const questionRoots = useRef<Record<number, HTMLDivElement | null>>({});

  useEffect(() => {
    const abort = new AbortController();
    setError('');
    fetchSelfAssessment(id, abort.signal).then(result => {
      if (!abort.signal.aborted) { setSheet(result); setDirty(false); }
    }).catch(reason => {
      if (!abort.signal.aborted) setError(reason.message);
    });
    return () => abort.abort();
  }, [id, retry]);

  useEffect(() => {
    if (!sheet) return;
    for (const item of sheet.items) {
      const questionId = item.question.questionId;
      const root = questionRoots.current[questionId];
      if (!root) continue;
      const answer = sheet.answers[questionId] || '';
      const textbox = root.querySelector<HTMLTextAreaElement>('textarea');
      if (textbox) textbox.value = answer;
      const choices = item.question.questionTypeId === 2 ? answer.replace(/[,，\s]/g, '').split('') : [answer];
      root.querySelectorAll<HTMLInputElement>('input[type=radio],input[type=checkbox]')
        .forEach(input => { input.checked = choices.includes(input.value); });
    }
  }, [sheet]);

  function readAnswers() {
    const result: Record<number, string> = {};
    for (const item of sheet?.items || []) {
      const { questionId, questionTypeId } = item.question;
      const root = questionRoots.current[questionId];
      const answer = questionTypeId >= 4
        ? root?.querySelector<HTMLTextAreaElement>('textarea')?.value.trim()
        : Array.from(root?.querySelectorAll<HTMLInputElement>('input:checked') || [])
          .map(input => input.value).sort().join(',');
      if (answer) result[questionId] = answer;
    }
    return result;
  }

  async function save(submit: boolean) {
    if (!sheet || busy || sheet.attempt.submittedAt) return;
    const answers = readAnswers();
    const unanswered = sheet.items.length - Object.keys(answers).length;
    if (submit && !window.confirm(unanswered > 0 ? '还有 ' + unanswered + ' 道题未作答，确认交卷？' : '确认交卷并查看本次自考结果？')) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const result = await saveSelfAssessment(id, sheet.revision, answers, submit);
      setSheet(result);
      setDirty(false);
      setNotice(submit ? '答卷已提交' : '进度已保存');
      if (submit) window.scrollTo({ top: 0, behavior: 'auto' });
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '答卷保存失败');
    } finally {
      setBusy(false);
    }
  }

  const attempt = sheet?.attempt;
  const complete = !!attempt?.submittedAt;
  useGradeRefresh(gradingActive(sheet?.feedback), async signal => {
    const next = await fetchSelfAssessment(id, signal);
    if (!signal.aborted) setSheet(next);
  });
  return <div className="page-stack self-assessment">
    <section className="panel">
      <div className="panel-heading"><div><h2>{attempt?.banks.map(bank => bank.name).join('、') || '自考答卷'}</h2>
        {sheet && <p>{sheet.items.length} 题 · 满分 {sheet.attempt.totalPoints} 分 · 通过线 70%</p>}</div>
        <Link className="ghost-button" to={base}>返回阶段自考</Link></div>
      {sheet && attempt && complete ? <>
        {attempt.earnedPoints != null && <div className="self-assessment-score">
        <div><span>本卷得分</span><strong>{attempt.earnedPoints} / {attempt.totalPoints}</strong></div>
        <div><span>得分率</span><strong>{(100 * (attempt.earnedPoints || 0) / attempt.totalPoints).toFixed(1)}%</strong></div>
        <span className={'member-state' + (attempt.passed ? '' : ' is-locked')}>{attempt.passed ? '通过' : '未通过'}</span>
        </div>}
        <ScoreSummary feedback={sheet.feedback} rows={sheet.items.map(item => ({
          id: item.question.questionId, max: item.question.questionPoint, score: item.earnedPoints,
        }))} />
      </> : sheet && <p>新题 {sheet.sourceCounts.new || 0} 道 · 错题 {sheet.sourceCounts.wrong || 0} 道 · 复习题 {sheet.sourceCounts.revisit || 0} 道</p>}
    </section>
    {!sheet && error && <div className="error-banner" role="alert">{error} <button className="ghost-button" onClick={() => setRetry(value => value + 1)}>重试</button></div>}
    {!sheet && !error && <p className="page-state" role="status">正在打开答卷…</p>}
    {sheet?.items.map((item, index) => <section className="panel question-panel protected-question-content" id={'score-' + item.question.questionId} key={item.question.questionId} {...protectedQuestionContent}>
      <div className="panel-heading"><h3>第 {index + 1} 题</h3><span>{item.question.questionPoint} 分</span></div>
      <fieldset className="training-answer-fieldset" disabled={busy || complete}
        onClick={selectQuestionOption} onChange={() => { if (!complete) { setDirty(true); setNotice(''); } }}>
        <div ref={node => { questionRoots.current[item.question.questionId] = node; }} dangerouslySetInnerHTML={{ __html: item.html }} />
      </fieldset>
      {item.outcome && <p className={'member-state' + (item.outcome === 'correct' ? '' : ' is-locked')}>
        {outcomeLabels[item.outcome]} · {item.earnedPoints} / {item.question.questionPoint} 分{item.reviewMarked && ' · 已标记复习'}
      </p>}
      {complete && <>
        <p className="grade-reference"><b>参考答案：</b>{item.referenceAnswer || '暂无'}</p>
        <p className="grade-reference"><b>解析：</b>{item.analysis || '暂无'}</p>
        <QuestionFeedback kind="self" attempt={id} qid={item.question.questionId} feedback={sheet.feedback}
          choice={item.question.questionTypeId < 4 ? {score: item.earnedPoints, max: item.question.questionPoint} : undefined}
          canAppeal={attempt?.earnedPoints != null && item.earnedPoints != null} />
      </>}
    </section>)}
    {sheet && !complete && <section className="panel self-assessment-actions">
      {error && <p className="error-banner" role="alert">{error}</p>}
      <div className="secondary-actions">
        <span role="status">{notice || (dirty ? '有新作答待保存' : '可随时暂存，交卷后可查看答案与解析')}</span>
        <button className="ghost-button" disabled={busy} onClick={() => void save(false)}>保存进度</button>
        <button className="primary-button" disabled={busy} onClick={() => void save(true)}>提交自考试卷</button>
      </div>
    </section>}
  </div>;
}
