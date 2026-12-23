import {memo,useCallback,useEffect,useRef,useState} from 'react';
import {Link,useParams,useSearchParams} from 'react-router-dom';
import {questionImageUrl} from '../api';
import {ExamAudienceDialog} from '../components/ExamAudienceDialog';
type Row={id:number;version:number|null;returned_id:number|null;name:string;username:string;history_id:number|null;state:string;grade_status:string;point_get:number|null;raw_point_get?:number|null;objective_score:number;answered:number;create_time:string;submit_time:string;deadline:number;submit_kind:string};
type Data={paper?:{canReturn:boolean;name:string;total_point:number;pass_point:number;duration:number;scaledScore?:boolean;initialPassPercent?:number};items:Row[];total:number;stats:Array<{state:string;amount:number}>;pending:number;config:{opens_at:number|null;closes_at:number|null;version:number}};
type ReviewMark = { question_id: number; score: number };
type ReviewDraftMark = { question_id: number; score: number | null; saved_at: number };
import { assessmentMutation } from '../api';
import { GradeReason, GradingStatus, gradingActive, useGradeRefresh, type Feedback } from '../components/AiGrading';

export type ReviewQuestion = { questionId: number; questionTypeId: number; questionPoint: number; content: string; answer: string; analysis?: string };
type ReviewAnswer = {
  feedback?: Feedback;
  canRequeue: boolean;
  historyId: number;
  version: number;
  questions: ReviewQuestion[];
  answers: Record<number, {answer?: string; images?: string[]}>;
  marks: ReviewMark[];
  draftMarks: ReviewDraftMark[];
  initialFills: Record<number, number>;
  canGrade: boolean;
  returned?: boolean;
  scaledScore?: boolean;
  finalScore?: number | null;
  score?: number;
  rawTotal?: number;
};

const labels:Record<string,string>={not_started:'未开始',returned:'待重考',in_progress:'进行中',collecting:'待自动收卷',submitted:'已交卷',absent:'缺考',pending:'待批阅',failed:'不及格'};
const base=(import.meta.env.VITE_API_BASE_URL||'').replace(/\/$/,'');
async function call(path:string,init?:RequestInit){const r=await fetch(base+'/api/app/admin/exam-management/'+path,{credentials:'include',...init});const v=await r.json();if(!r.ok)throw Error(v.messageInfo||'操作失败');return v;}
function date(v:string|number|null){return v?new Date(v).toLocaleString('zh-CN',{hour12:false}):'—';}
function inputDate(v:number|null){if(!v)return '';const d=new Date(v);return new Date(d.getTime()-d.getTimezoneOffset()*60000).toISOString().slice(0,16);}
function isValidScore(value: string, maximum: number, prior?: number) {
  return (prior !== undefined && value === String(prior))
    || (value.length <= 32 && /^\d+(?:\.\d0*)?$/.test(value) && Number(value) <= maximum);
}

function stepScore(input: HTMLInputElement, direction: number) {
  const current = Number(input.value || 0);
  const maximum = Number(input.max);
  const value = Math.min(maximum, Math.max(0, Math.round(((Number.isFinite(current) ? current : 0) + direction * 0.5) * 10) / 10));
  return String(value);
}

// Use the submitted paper snapshot even if the question bank has since changed.
function reviewOptions(xml: Document, field: 'choiceList' | 'choiceImgList') {
  const values = new Map<string, string>();
  for (const entry of xml.querySelectorAll(field + ' > entry')) {
    const key = entry.children[0]?.textContent?.trim();
    if (key) values.set(key, entry.children[1]?.textContent ?? '');
  }
  return values;
}

export function reviewImage(path: string | undefined, label: string) {
  const file = path?.trim().replace(/\\/g, '/');
  if (!file || !/^\/?files\//.test(file) || file.split('/').includes('..')) return null;
  const url = questionImageUrl(file);
  return <a className="review-image" href={url} target="_blank" rel="noreferrer">
    <img src={url} alt={label} loading="lazy" />
  </a>;
}

export const ReviewPrompt = memo(function ReviewPrompt({question, number, response}: {
  question: ReviewQuestion; number: number; response?: string;
}) {
  const xml = new DOMParser().parseFromString(question.content || '', 'text/xml');
  const title = xml.querySelector('title')?.textContent || '题目';
  const choice = question.questionTypeId === 1 || question.questionTypeId === 2;
  const texts = reviewOptions(xml, 'choiceList');
  const images = reviewOptions(xml, 'choiceImgList');
  const keys = Array.from(new Set([...texts.keys(), ...images.keys()]));
  const selected = new Set((response || '').toUpperCase().match(/[A-Z]/g));
  const expected = new Set((question.answer || '').toUpperCase().match(/[A-Z]/g));
  return <>
    <h4>{number}. {title}（{question.questionPoint}分）</h4>
    {reviewImage(xml.querySelector('titleImg')?.textContent ?? '', '题干附图')}
    {choice && (keys.length ? <ul className="review-options" aria-label="试题选项">
      {keys.map(key => {
        const picked = selected.has(key.toUpperCase());
        const correct = expected.has(key.toUpperCase());
        return <li key={key} className={picked ? 'is-picked' : undefined}>
          <b>{key}.</b>
          <span>{texts.get(key)}{reviewImage(images.get(key), '选项 ' + key + ' 附图')}</span>
          {(picked || correct) && <span className="review-option-tags">
            {picked && <small>考生已选</small>}
            {correct && <small className="is-key">参考答案</small>}
          </span>}
        </li>;
      })}
    </ul> : <p className="exam-reference-text">本次试卷未保存选项内容。</p>)}
  </>;
});

export function ExamManagementPage(){
 const {examPaperId:id}=useParams();
 const [params,setParams]=useSearchParams();
 const routeFilter=params.get('state') ?? '';
 const filter=Object.prototype.hasOwnProperty.call(labels,routeFilter) ? routeFilter : '';
 const requestedHistory=Number(params.get('historyId'));
 const [data,setData]=useState<Data>();const [error,setError]=useState(''),[message,setMessage]=useState('');const [page,setPage]=useState(1),[search,setSearch]=useState(''),[query,setQuery]=useState(''),[tick,setTick]=useState(0);const [audience,setAudience]=useState(false),[busy,setBusy]=useState(false),[open,setOpen]=useState(''),[close,setClose]=useState(''),[confirm,setConfirm]=useState(false),[editing,setEditing]=useState(false);
 const answerPanel=useRef<HTMLElement>(null);
 const [refreshing,setRefreshing]=useState(false);
 const [action,setAction]=useState('');
 const [returnRow, setReturnRow] = useState<Row>();
 const [returnError, setReturnError] = useState('');
 const returnDialog = useRef<HTMLDialogElement>(null);
 useEffect(() => {
   if (returnRow && returnDialog.current && !returnDialog.current.open) returnDialog.current.showModal();
 }, [returnRow]);
 useEffect(() => { setReturnRow(undefined); }, [id]);
 const [answer,setAnswer]=useState<ReviewAnswer>(),[scores,setScores]=useState<Record<number,string>>({});
 const [savedAt, setSavedAt] = useState<number | null>(null);
 const [changed, setChanged] = useState(false);
 const [reviewError, setReviewError] = useState('');
 const [invalidInput, setInvalidInput] = useState<Record<number, boolean>>({});
 const [scoreError, setScoreError] = useState<{ questionId: number; message: string } | null>(null);
 function setFilter(value: string) {
   const next=new URLSearchParams(params);
   if (value) next.set('state',value); else next.delete('state');
   setParams(next,{replace:true});
   setPage(1);
 }
 useEffect(()=>{const c=new AbortController();setRefreshing(true);setError('');call(`${id}?${new URLSearchParams({page:String(page),search:query,state:filter})}`,{signal:c.signal}).then(v=>{setData(v);if(!editing){setOpen(inputDate(v.config.opens_at));setClose(inputDate(v.config.closes_at));}}).catch(e=>{if(!c.signal.aborted)setError(e.message);}).finally(()=>{if(!c.signal.aborted)setRefreshing(false);});return()=>c.abort();},[id,page,query,filter,tick,editing]);
 useEffect(()=>{const timer=window.setInterval(()=>{if(document.visibilityState==='visible'&&!editing&&!answer&&!audience&&!returnRow)setTick(v=>v+1);},30000);return()=>clearInterval(timer);},[editing,answer,audience,returnRow]);
 useEffect(()=>{if(answer){const frame=requestAnimationFrame(()=>answerPanel.current?.scrollIntoView({behavior:window.matchMedia('(prefers-reduced-motion: reduce)').matches?'auto':'smooth',block:'start'}));return()=>cancelAnimationFrame(frame);}},[answer?.historyId]);
 async function settings(){setAction('settings');setMessage('');setBusy(true);setError('');try{await call(`${id}/settings`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({version:data?.config.version,opensAt:open?new Date(open).getTime():null,closesAt:close?new Date(close).getTime():null,confirmShorten:confirm})});setEditing(false);setTick(v=>v+1);setMessage('考试时间已保存');}catch(e){setError((e as Error).message);}finally{setBusy(false);}}
 const show = useCallback(async (history: number, signal?: AbortSignal) => {
   setAction('answer');
   setMessage('');
   setError('');
   setReviewError('');
   setScoreError(null);
   setInvalidInput({});
   setSavedAt(null);
   setBusy(true);
   try {
     const value: ReviewAnswer = await call(`${id}/answers/${history}`,{signal});
     if (signal?.aborted) return;
     const restored: Record<number, string> = Object.fromEntries(value.marks.map(mark => [mark.question_id, String(mark.score)]));
     for (const draft of value.draftMarks) restored[draft.question_id] = draft.score === null ? '' : String(draft.score);
     setScores(restored);
     setChanged(false);
     setSavedAt(value.draftMarks[0]?.saved_at ?? null);
     setAnswer(value);
   } catch (e) {
     if (!signal?.aborted) setError((e as Error).message);
   } finally {
     if (!signal?.aborted) setBusy(false);
   }
 },[id]);
 useEffect(() => {
   if (!Number.isInteger(requestedHistory) || requestedHistory <= 0 || requestedHistory > 2147483647) return;
   const controller=new AbortController();
   void show(requestedHistory,controller.signal);
   return () => controller.abort();
 },[requestedHistory,show]);

 useGradeRefresh(gradingActive(answer?.feedback) && !busy && !changed, async signal => {
   if (!answer || answer.historyId !== requestedHistory) return;
   const value: ReviewAnswer = await call(id + '/answers/' + answer.historyId, {signal});
   if (signal.aborted) return;
   setAnswer(value);
   if (!gradingActive(value.feedback)) {
     const updated: Record<number,string> = Object.fromEntries(value.marks.map(mark => [mark.question_id, String(mark.score)]));
     for (const draft of value.draftMarks) updated[draft.question_id] = draft.score === null ? '' : String(draft.score);
     setScores(updated);
     setSavedAt(value.draftMarks[0]?.saved_at ?? null);
     setTick(v => v + 1);
   }
 });

 async function requeue() {
   if (!answer?.canRequeue || busy || changed) return;
   const retry = answer.feedback?.state === 'review';
   if (!window.confirm(retry ? '将未完成的题目重新排队？已评分的题目会保留。'
     : '重新评阅本答卷？全部题目通过校验后才会替换原 AI 成绩。')) return;
   setBusy(true);
   setReviewError('');
   try {
     await assessmentMutation('/api/app/admin/paper-lifecycle/' + id + '/ai-grading/' + answer.historyId +
       '?version=' + answer.version, 'POST');
     await show(answer.historyId);
     setTick(v => v + 1);
   } catch(e) { setReviewError((e as Error).message); }
   finally { setBusy(false); }
 }

 function selectAnswer(history: number) {
   if (history === requestedHistory) { void show(history); return; }
   const next=new URLSearchParams(params);
   next.set('historyId',String(history));
   setParams(next,{replace:true});
 }
 function dismissAnswer() {
   setAnswer(undefined);
   if (params.has('historyId')) {
     const next=new URLSearchParams(params);
     next.delete('historyId');
     setParams(next,{replace:true});
   }
 }

 async function returnExam() {
   if (busy || !returnRow?.history_id) return;
   const row = returnRow;
   setBusy(true);
   setAction('return');
   setReturnError('');
   setMessage('');
   try {
     await call(`${id}/answers/${row.history_id}/return`, {
       method: 'POST', headers: { 'Content-Type': 'application/json' },
       body: JSON.stringify({ userId: row.id, version: row.version ?? 0 }),
     });
     if (answer?.historyId === row.history_id) dismissAnswer();
     setReturnRow(undefined);
     setMessage(`已退回 ${row.name} 的答卷，考生可从“参加考试”重新进入。`);
     setTick(value => value + 1);
   } catch (e) {
     setReturnError((e as Error).message);
   } finally {
     setBusy(false);
   }
 }

 const gradeQuestions = answer?.questions.filter(question => question.questionTypeId >= 4) ?? [];
 const officialMarks = new Map(answer?.marks.map(mark => [mark.question_id, mark.score]));
 function updateScore(questionId: number, value: string, badInput = false) {
   setChanged(true);
   setSavedAt(null);
   setScoreError(null);
   setInvalidInput(current => ({...current, [questionId]: badInput}));
   setScores(current => ({...current, [questionId]: value}));
 }

 function locateScore(question: ReviewQuestion, message: string) {
   const number = (answer?.questions.findIndex(item => item.questionId === question.questionId) ?? 0) + 1;
   const fullMessage = `第 ${number} 题：${message}`;
   setScoreError({questionId: question.questionId, message: fullMessage});
   setReviewError(fullMessage);
   requestAnimationFrame(() => {
     const input = answerPanel.current?.querySelector<HTMLInputElement>(`input[data-question-score="${question.questionId}"]`);
     input?.closest('article')?.scrollIntoView({block: 'center', behavior: 'auto'});
     input?.focus({preventScroll: true});
   });
 }

 useEffect(() => {
   const panel = answerPanel.current;
   if (!panel) return;
   const wheel = (event: WheelEvent) => {
     const input = event.target;
     if (!(input instanceof HTMLInputElement) || !input.dataset.questionScore
       || document.activeElement !== input || input.disabled || event.deltaY === 0) return;
     event.preventDefault();
     updateScore(Number(input.dataset.questionScore), stepScore(input, event.deltaY < 0 ? 1 : -1));
   };
   panel.addEventListener('wheel', wheel, {passive: false});
   return () => panel.removeEventListener('wheel', wheel);
 }, [answer?.historyId]);

 async function saveReview(draft: boolean) {
   if (!answer || busy || !answer.canGrade) return;
   const values: Record<number, string> = {};
   const resetFills: number[] = [];
   for (const question of gradeQuestions) {
     const value = (scores[question.questionId] ?? '').trim();
     const priorScore = officialMarks.get(question.questionId);
     if (invalidInput[question.questionId]) {
       locateScore(question, `请输入 0～${question.questionPoint} 的分数，最多保留一位小数。`);
       return;
     }
     if (!value) {
       if (!draft && question.questionTypeId >= 5) {
         locateScore(question, `请填写得分（0～${question.questionPoint}，最多一位小数）；暂存可保留空白。`);
         return;
       }
       if (question.questionTypeId === 4 && priorScore !== undefined) resetFills.push(question.questionId);
       continue;
     }
     const sameScore = priorScore !== undefined && value === String(priorScore);
     if (!isValidScore(value, question.questionPoint, priorScore)) {
       locateScore(question, `请输入 0～${question.questionPoint} 的分数，最多保留一位小数。`);
       return;
     }
     if (!sameScore) values[question.questionId] = value;
   }
   setAction(draft ? 'grade-draft' : 'grade');
   setScoreError(null);
   setReviewError('');
   setMessage('');
   setBusy(true);
   try {
     const response: { version: number; savedAt?: number } = await call(`${id}/answers/${answer.historyId}${draft ? '/draft' : ''}`, {
       method: 'POST',
       headers: { 'Content-Type': 'application/json' },
       body: JSON.stringify({version: answer.version, scores: values, resetFills}),
     });
     if (draft) {
       setChanged(false);
       setAnswer({...answer, version: response.version, canRequeue: false,
         feedback: answer.feedback && gradingActive(answer.feedback) ? {...answer.feedback, state:null} : answer.feedback});
       setSavedAt(response.savedAt ?? null);
     } else {
       dismissAnswer();
       setTick(v => v + 1);
       setMessage('评分已提交，正式成绩已更新');
     }
   } catch (e) {
     setReviewError((e as Error).message);
   } finally {
     setBusy(false);
   }
 }
 return <div className="page-stack exam-management"><section className="panel"><div className="panel-heading"><div><h2>考试管理{data?.paper?` · ${data.paper.name}`:''}</h2><p>{data?.paper?`${data.paper.scaledScore ? `卷面满分 ${data.paper.total_point} · 百分制及格 ${data.paper.initialPassPercent}%` : `总分 ${data.paper.total_point} · 及格 ${data.paper.pass_point}`} · 答题时长 ${data.paper.duration} 分钟`:'人员进度、时间安排与成绩批阅'}</p></div><Link className="ghost-button" to="/admin/exam-papers">返回试卷列表</Link></div><div className="exam-toolbar"><button className="primary-button" onClick={()=>setAudience(true)}>管理考试成员</button><span className="exam-toolbar-divider" aria-hidden="true"/><button className="ghost-button" disabled={refreshing||busy} onClick={()=>{setMessage('');setTick(v=>v+1);}}>{refreshing?<><span className="exam-spinner" aria-hidden="true"/>刷新中</>:'刷新'}</button><a className="ghost-button" onClick={()=>setMessage('已请求导出，文件生成后由浏览器下载。')} href={`${base}/api/app/admin/exam-management/${id}/export`}>导出成绩 CSV</a><Link className="ghost-button" to={`/admin/exam-papers/${id}/analysis`}>统计分析</Link><Link className="ghost-button" to={`/admin/exam-papers/${id}`}>试卷信息与预览</Link></div></section>
 {error&&<div className="error-banner" role="alert">{error}</div>}{message&&<p className="exam-notice" role="status">✓ {message}</p>}
 {refreshing&&<div className="exam-loading" role="status"><span className="exam-spinner" aria-hidden="true"/>正在更新考试数据…</div>}
 <section className="panel"><h3>考试时间（北京时间）</h3><p>个人截止取“开始时间＋答题时长”与整场截止时间中较早者。截止后自动按已保存答案收卷。延长整场截止不延长已开始成员原有倒计时。</p><div className="exam-time-form"><label>开放时间<input type="datetime-local" value={open} disabled={busy} onChange={e=>{setEditing(true);setOpen(e.target.value);}}/></label><label>截止时间<input type="datetime-local" value={close} disabled={busy} onChange={e=>{setEditing(true);setClose(e.target.value);}}/></label><label className="exam-confirm"><input type="checkbox" checked={confirm} onChange={e=>setConfirm(e.target.checked)}/>确认缩短截止时间可能立即收卷</label><button className="primary-button" disabled={!data||busy||!editing} onClick={()=>void settings()}>{busy&&action==='settings'?<><span className="exam-spinner" aria-hidden="true"/>保存中…</>:'保存时间设置'}</button></div></section>
 <section className="panel"><div className="profile-grid">{['not_started','in_progress','submitted','absent','collecting',...(data?.stats.some(s=>s.state==='returned') || filter==='returned' ? ['returned'] : [])].map(state=><button className={`profile-card ${filter===state?'is-active':''}`} aria-pressed={filter===state} key={state} onClick={()=>{setFilter(state);}}><span>{labels[state]}</span><strong>{data?.stats.find(v=>v.state===state)?.amount||0}</strong></button>)}<button className={`profile-card ${filter==='pending'?'is-active':''}`} aria-pressed={filter==='pending'} onClick={()=>{setFilter('pending');}}><span>待批阅</span><strong>{data?.pending||0}</strong></button></div></section>
 <section className="panel"><div className="panel-heading"><h3>成员进度与成绩</h3><span>{data?.total||0} 人</span></div><form className="exam-search-form" onSubmit={e=>{e.preventDefault();setQuery(search);setPage(1);}}><input aria-label="搜索成员" placeholder="姓名或账号" value={search} maxLength={100} onChange={e=>setSearch(e.target.value)}/><select aria-label="筛选状态" value={filter} onChange={e=>{setFilter(e.target.value);}}><option value="">全部状态</option>{Object.entries(labels).map(([v,label])=><option key={v} value={v}>{label}</option>)}</select><button className="ghost-button">搜索</button></form><div className="table-shell"><table className="data-table"><thead><tr>{['成员','作答状态','开始时间','提交时间','成绩','操作'].map(v=><th key={v}>{v}</th>)}</tr></thead><tbody>{data?.items.map(row=><tr key={row.id}><td><strong>{row.name}</strong><br/><small>{row.username}</small></td><td>{labels[row.state]}{row.submit_kind==='timeout'?' · 超时收卷':''}</td><td>{date(row.create_time)}</td><td>{date(row.submit_time)}</td><td>{row.state!=='submitted'?'—':row.grade_status==='pending'?`客观题 ${row.objective_score} · 待批阅`:data.paper?.scaledScore && row.point_get != null ? <>{row.point_get} / 100<small className="member-account">卷面 {row.raw_point_get} / {data.paper.total_point}</small></> : row.grade_status==='legacy'?`${row.point_get}（历史成绩）`:row.point_get}</td><td>
   <div className="exam-attempt-actions">
     {row.state==='submitted' && row.history_id && <>
       <button className="ghost-button" disabled={busy} onClick={()=>selectAnswer(row.history_id!)}>查看答卷 / 批阅</button>
       {data.paper?.canReturn && <button className="ghost-button return-attempt" type="button" disabled={busy || refreshing}
         onClick={()=>{setReturnError('');setReturnRow(row);}}>退回重考</button>}
     </>}
     {row.returned_id && <button className="ghost-button" type="button" disabled={busy} onClick={()=>selectAnswer(row.returned_id!)}>查看退回卷</button>}
     {row.state!=='submitted' && !row.returned_id && '—'}
   </div>
 </td></tr>)}</tbody></table></div><div className="pagination-bar"><button className="ghost-button" disabled={page<=1} onClick={()=>setPage(v=>v-1)}>上一页</button><span>第 {page} 页</span><button className="ghost-button" disabled={!data||page*20>=data.total} onClick={()=>setPage(v=>v+1)}>下一页</button></div></section>
 {audience&&<ExamAudienceDialog paperId={Number(id)} publish={false} onClose={()=>setAudience(false)} onSaved={()=>{setAudience(false);setMessage('考试成员已更新');setTick(v=>v+1);}}/>}
 {returnRow && <dialog className="category-access-dialog department-member-dialog exam-return-dialog" ref={returnDialog}
   aria-labelledby="return-exam-title" onCancel={e=>{e.preventDefault();if(!busy)setReturnRow(undefined);}}>
 <h2 id="return-exam-title">退回答卷给考生修改？</h2>
   <div className="department-member-card">
     <strong>{returnRow.name} · {returnRow.username}</strong>
     <span>{data?.paper?.name} · 答卷 #{returnRow.history_id}</span>
   </div>
   <p>考生可以修改原来的答案和附件，再次提交。重新打开时从上次交卷的剩余时间继续倒计时。</p>
   {data?.config.closes_at && <p>整场截止时间仍为 <strong>{date(data.config.closes_at)}</strong>，届时自动收卷。</p>}
   {returnError && <div className="error-banner" role="alert">{returnError}</div>}
   <div className="secondary-actions">
     <button className="ghost-button" type="button" disabled={busy} onClick={()=>setReturnRow(undefined)}>取消</button>
     <button className="primary-button" type="button" disabled={busy} onClick={()=>void returnExam()}>{busy?'正在退回…':'确认退回'}</button>
   </div>
 </dialog>}
 {answer && <section ref={answerPanel} className="panel exam-review-panel">
   <div className="panel-heading">
     <h3>答卷 #{answer.historyId}</h3>
     <div className="action-row">
       {answer.canRequeue && <button className="ghost-button" type="button" disabled={busy || changed} onClick={() => void requeue()}>
         {answer.feedback?.state === 'review' ? '重试 AI 评卷' : '重新 AI 评卷'}
       </button>}
       <button className="ghost-button" type="button" disabled={busy} onClick={dismissAnswer}>关闭答卷</button>
     </div>
   </div>
   {answer.returned ? <p className="exam-notice">此卷已退回，仅供查阅，不计入成绩。</p>
     : answer.scaledScore && <p>{answer.finalScore == null ? '待批阅' : `百分制成绩 ${answer.finalScore} / 100 · 卷面 ${answer.score} / ${answer.rawTotal}`}</p>}
   <GradingStatus feedback={answer.feedback} />
   {answer.questions.map((question, index) => {
     const response = answer.answers[question.questionId];
     const isFill = question.questionTypeId === 4;
     const manualScore = officialMarks.get(question.questionId);
     const entered = scores[question.questionId]?.trim();
     const invalidScore = !!invalidInput[question.questionId] || !!entered && !isValidScore(entered, question.questionPoint, manualScore);
     const fieldError = scoreError?.questionId === question.questionId ? scoreError.message : invalidScore
       ? `第 ${index + 1} 题：请输入 0～${question.questionPoint} 的分数，最多保留一位小数。` : '';
     return <article className="exam-review-card" key={question.questionId}>
       <ReviewPrompt question={question} number={index + 1} response={response?.answer} />
       <p className="exam-answer-text"><b>成员答案：</b>{response?.answer || '未作答'}</p>
       {response?.images?.map(src => <a key={src} href={'/' + src.replace(/^\//, '')} target="_blank" rel="noreferrer">查看作答图片 </a>)}
       <p className="exam-reference-text"><b>参考答案：</b>{question.answer}</p>
       <p className="exam-reference-text"><b>解析：</b>{question.analysis || '暂无'}</p>
       <GradeReason grade={answer.feedback?.grades?.[question.questionId]} />
       {isFill && <p className="exam-answer-text">
         系统初判 {answer.initialFills[question.questionId] ?? '—'} 分
         {manualScore !== undefined && <> · 正式人工得分 {manualScore} 分</>}
       </p>}
       {question.questionTypeId >= 4 && answer.canGrade && <label className="exam-score-field">
         <span>{isFill ? '人工得分（选填）' : '得分'} <small>满分 {question.questionPoint}</small></span>
         <input
           aria-label={`第${index + 1}题得分`}
           type="number"
           min={0}
           max={question.questionPoint}
           step={0.5}
           inputMode="decimal"
           data-question-score={question.questionId}
           aria-invalid={!!fieldError}
           aria-describedby={fieldError ? `score-range-${question.questionId}` : undefined}
           onKeyDown={event => {
             if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
             event.preventDefault();
             updateScore(question.questionId, stepScore(event.currentTarget, event.key === 'ArrowUp' ? 1 : -1));
           }}
           disabled={busy}
           value={scores[question.questionId] ?? ''}
           placeholder={isFill ? '留空使用初判' : '未评分'}
           onChange={event => updateScore(question.questionId, event.target.value, event.target.validity.badInput)}
         />
         {fieldError && <small className="exam-pending" id={`score-range-${question.questionId}`} role="alert">
           {fieldError}
         </small>}
       </label>}
     </article>;
   })}
   {!answer.returned && gradeQuestions.length > 0 && <div className="exam-review-footer">
     {reviewError && <p className="error-banner" role="alert">{reviewError}</p>}
     {answer.canGrade ? <>
       <p>填空题未填人工分时沿用系统初判，输入 0 即给零分。简答题须逐题评分后提交，暂存可保留未评分题。</p>
       {savedAt !== null && <p role="status">已暂存 {date(savedAt)}</p>}
       <div className="action-row">
         <button className="ghost-button" type="button" disabled={busy} onClick={() => void saveReview(true)}>
           {busy && action === 'grade-draft' ? '正在暂存…' : '暂存评分'}
         </button>
         <button className="primary-button" type="button" disabled={busy} onClick={() => void saveReview(false)}>
           {busy && action === 'grade' ? '正在提交…' : '提交评分'}
         </button>
       </div>
     </> : <p>历史成绩缺少可核对的逐题分，原成绩可查看。</p>}
   </div>}
 </section>}
 </div>;
}
