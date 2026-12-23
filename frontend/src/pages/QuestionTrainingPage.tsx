import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { fetchQuestionTraining, submitQuestionTrainingBatch, reviewQuestionTraining } from '../api';
import { selectQuestionOption } from '../questionOptions';
import { protectedQuestionContent } from '../protectedQuestionContent';
import type { QuestionTrainingPayload, TrainingFeedback } from '../types';

export function QuestionTrainingPage() {
  const [search, setSearch] = useSearchParams();
  const source = search.get('source') || 'wrong';
  const key = search.toString();
  const [payload, setPayload] = useState<QuestionTrainingPayload | null>(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [retry, setRetry] = useState(0);
  const [messages, setMessages] = useState<Record<number,string>>({});
  const [completed, setCompleted] = useState(false);
  const [batchError, setBatchError] = useState('');
  const [showPrevious, setShowPrevious] = useState(false);
  const [feedback, setFeedback] = useState<Record<number, TrainingFeedback>>({});
  const [submitting, setSubmitting] = useState<number | null>(null);
  const [nextSelected, setNextSelected] = useState(false);
  const roots = useRef<Record<number,HTMLDivElement | null>>({});
  const locked = useRef(false);
  const submitController = useRef<AbortController | null>(null);
  const repeated = useRef<{ key: string; ids: string; nextCursor: number; hasMore: boolean } | null>(null);
  const selected = (search.get('ids') || '').split(',').filter(Boolean);
  const offset = Number(search.get('offset') || 0);
  const canSkipPracticed = source === 'practice' && selected.length === 0;
  const skipPracticed = canSkipPracticed && search.get('skipPracticed') !== 'false';

  useEffect(() => {
    const controller = new AbortController(); let active = true;
    const timeout = window.setTimeout(() => controller.abort(), 15000);
    setLoading(true); setSubmitting(null); setPayload(null); setError(''); setMessages({}); setCompleted(false); setBatchError(''); setShowPrevious(false); setFeedback({}); setNextSelected(false);
    const params = new URLSearchParams(key); params.delete('offset'); params.set('limit','5');
    const repeat = repeated.current?.key === key ? repeated.current : null;
    if (canSkipPracticed) params.set('skipPracticed', String(skipPracticed && !repeat));
    if (repeat) params.set('ids', repeat.ids);
    if (selected.length) {
      if (selected.length > 20 || selected.some(id => !/^\d{1,10}$/.test(id)) || !Number.isInteger(offset) || offset < 0 || offset >= selected.length || offset % 5 !== 0) {
        setError('所选题目参数无效，请返回清单重新选择。'); setLoading(false); window.clearTimeout(timeout); return () => controller.abort();
      }
      params.set('ids', selected.slice(offset,offset+5).join(','));
      setNextSelected(offset+5 < selected.length);
    }
    fetchQuestionTraining(params, controller.signal).then(result => {
      if (active) setPayload(repeat ? { ...result, nextCursor: repeat.nextCursor, hasMore: repeat.hasMore } : result);
    })
      .catch(reason => {if(active)setError(controller.signal.aborted ? '题目加载超时，请稍后重试。' : reason instanceof Error ? reason.message : '加载失败');})
      .finally(() => {window.clearTimeout(timeout); if(active)setLoading(false);});
    return () => {active=false; controller.abort(); window.clearTimeout(timeout); const previousController=submitController.current; submitController.current=null; previousController?.abort(); locked.current=false;};
    // The query string defines a complete batch; no prefetching or background loading.
  }, [key, retry]);

  useEffect(() => {
    if (!showPrevious) return;
    for (const item of payload?.items || []) {
      const saved = payload?.results?.[item.question.questionId];
      const root = roots.current[item.question.questionId];
      if (!saved || !root) continue;
      if (item.question.questionTypeId >= 4) {
        const textarea = root.querySelector('textarea');
        if (textarea) textarea.value = saved.myAnswer || '';
      } else {
        const selected = (saved.myAnswer || '').replace(/[、，\s]/g, ',').split(',');
        root.querySelectorAll<HTMLInputElement>('input').forEach(input => {input.checked = selected.includes(input.value);});
      }
    }
  }, [payload, showPrevious]);

  function readAnswer(id: number, type: number) {
    const root = roots.current[id]; if(!root)return '';
    if(type===2)return Array.from(root.querySelectorAll<HTMLInputElement>('input[type="checkbox"]:checked')).map(e=>e.value).sort().join(',');
    if(type>=4)return root.querySelector<HTMLTextAreaElement>('textarea')?.value.trim() || '';
    return root.querySelector<HTMLInputElement>('input[type="radio"]:checked')?.value || '';
  }
  async function submit() {
    if (locked.current || completed || !payload?.items.length || !payload.batchId) return;
    const answers=payload.items.map(item=>({questionId:item.question.questionId,myAnswer:readAnswer(item.question.questionId,item.question.questionTypeId)}));
    const invalid: Record<number,string>={};
    answers.forEach(answer=>{if(!answer.myAnswer || answer.myAnswer.length>4096)invalid[answer.questionId]=!answer.myAnswer?'请先完成本题。':'答案不能超过4096个字符。';});
    setMessages(invalid);setBatchError('');
    if(Object.keys(invalid).length){
      setBatchError('请完成本批全部题目后统一提交。');
      roots.current[answers.find(answer=>invalid[answer.questionId])!.questionId]?.scrollIntoView({behavior:'smooth',block:'center'});
      return;
    }
    locked.current=true;setSubmitting(0);
    const controller=new AbortController();submitController.current=controller;
    const timeout=window.setTimeout(()=>controller.abort(),20000);
    try {
      const response=await submitQuestionTrainingBatch(payload.batchId,answers,controller.signal);
      if(controller.signal.aborted)return;
      if(response.result!=='success')throw new Error(response.messageInfo || '本批提交失败');
      setFeedback(response.results);setCompleted(true);
    } catch(reason) {
      if(submitController.current!==controller)return;
      setBatchError(controller.signal.aborted?'提交超时，答案仍保留在当前页面，可再次点击提交确认结果。':reason instanceof Error?reason.message:'本批提交失败，请重试');
    } finally {window.clearTimeout(timeout);if(submitController.current===controller){locked.current=false;setSubmitting(null);}}
  }
  async function review(id: number, isRight: boolean) {
    if (locked.current) return;
    locked.current=true;setSubmitting(id);setMessages(current=>({...current,[id]:''}));
    const controller=new AbortController();submitController.current=controller;
    const timeout=window.setTimeout(()=>controller.abort(),20000);
    try {
      const response=await reviewQuestionTraining(id,isRight,controller.signal);
      if(controller.signal.aborted)return;
      if(response.result!=='success')throw new Error(response.messageInfo || '自评保存失败');
      setFeedback(current=>({...current,[id]:response}));
    } catch(reason) {
      if(submitController.current!==controller)return;
      setMessages(current=>({...current,[id]:controller.signal.aborted?'自评保存超时，请重新打开本批确认结果。':reason instanceof Error?reason.message:'自评保存失败'}));
    } finally {window.clearTimeout(timeout);if(submitController.current===controller){locked.current=false;setSubmitting(null);}}
  }
  const practiceFilters = new URLSearchParams();
  for (const name of ['fieldId', 'stageId']) {
    const value = search.get(name);
    if (value) practiceFilters.set(name, value);
  }
  const backUrl=source==='wrong'?'/student/analysis?'+new URLSearchParams({pointId:search.get('pointId')||'0',typeId:search.get('typeId')||'0',...(search.get('pointName') ? {pointName:search.get('pointName')!} : {})})
    : '/student/practice' + (practiceFilters.size ? '?' + practiceFilters : '');
  function next() {
    if(loading || submitting!==null || !payload || (payload.items.length>0 && !completed))return;
    repeated.current = null;
    const params=new URLSearchParams(search);
    if(selected.length)params.set('offset',String(offset+5));else params.set('after',String(payload.nextCursor));
    setSearch(params);
  }
  function changeSkipPracticed(checked: boolean) {
    repeated.current = null;
    const params = new URLSearchParams(search);
    params.set('skipPracticed', String(checked));
    params.delete('after');
    setSearch(params);
  }
  function practiceThisBatchAgain() {
    if (skipPracticed && payload?.items.length) {
      repeated.current = {
        key,
        ids: payload.items.map(item => item.question.questionId).join(','),
        nextCursor: payload.nextCursor,
        hasMore: payload.hasMore,
      };
    }
    setRetry(value => value + 1);
  }
  return <div className="question-training-page page-stack">
    <section className="panel"><div className="panel-heading"><h2>{source==='wrong'?'错题训练':'分类练习'}</h2><Link className="ghost-button" to={backUrl}>返回{source==='wrong'?'错题清单':'练习分类'}</Link></div><p className="training-batch-note">每批最多 5 题，完成后统一提交。提交后仅反馈判定结果，简答题可自评是否需要复习。</p>
      {canSkipPracticed && <div className="secondary-actions"><label>
        <input type="checkbox" checked={skipPracticed} disabled={submitting!==null}
          onChange={event=>changeSkipPracticed(event.target.checked)} /> 跳过已练习题
      </label></div>}
    </section>
    {loading?<div className="page-state" role="status">正在加载本批题目...</div>:error?<div className="error-banner" role="alert">{error} <button type="button" className="ghost-button" onClick={()=>setRetry(value=>value+1)}>重试</button></div>:<>
      {!payload?.items.length?<section className="panel"><h3>{skipPracticed?'没有新的待练习题':'当前没有可训练的题目'}</h3>
        <p>{payload?.hasMore?'可以加载下一批继续查找。':skipPracticed?'关闭「跳过已练习题」可以复习本分类。':source==='wrong'?'可以返回错题清单查看。':'可以返回练习分类选择其他题目。'}</p>
      </section>:
        payload.items.map((item,index)=><section className="panel question-panel protected-question-content" key={item.question.questionId} {...protectedQuestionContent}>
          <div className="panel-heading"><h3>本批第 {index+1} 题</h3><span>{item.question.pointName}</span></div>
          <fieldset className="training-answer-fieldset" disabled={completed || submitting!==null} onClick={selectQuestionOption}><div ref={node=>{roots.current[item.question.questionId]=node;}} dangerouslySetInnerHTML={{__html:item.html}} /></fieldset>
          {feedback[item.question.questionId]&&<TrainingResult feedback={feedback[item.question.questionId]} busy={submitting!==null} onReview={right=>void review(item.question.questionId,right)} />}
          {messages[item.question.questionId]&&<p role="alert" className="training-feedback">{messages[item.question.questionId]}</p>}
        </section>)}
      <section className="panel training-footer">
        <div><strong>本批 {payload?.items.length || 0} 题 · {completed?(showPrevious?'上次作答':'已整批提交'):'待统一提交'}</strong>
        {completed&&<p>正确 {Object.values(feedback).filter(value=>value.isRight===true).length} 题 · 错误 {Object.values(feedback).filter(value=>value.isRight===false).length} 题 · 待自评 {Object.values(feedback).filter(value=>value.gradingStatus==='self_review').length} 题</p>}
        {batchError&&<p role="alert" className="training-feedback">{batchError}</p>}</div>
        <div className="action-row">
          {!completed&&!!payload?.items.length&&<button className="primary-button" type="button" disabled={submitting!==null || !payload.batchId} onClick={()=>void submit()}>{submitting===0?'整批提交中...':`提交本批（${payload.items.length}题）`}</button>}
          {!completed&&!!payload?.items.length&&payload.items.every(item=>payload.results?.[item.question.questionId])&&<button type="button" className="ghost-button" disabled={submitting!==null} onClick={()=>{setFeedback(payload.results || {});setCompleted(true);setShowPrevious(true);setBatchError('');setMessages({});}}>查看上次作答</button>}
          {completed&&<button type="button" className="ghost-button" disabled={submitting!==null} onClick={practiceThisBatchAgain}>重新练习本批</button>}
          {(payload?.hasMore || nextSelected)?<button className="primary-button" type="button" disabled={submitting!==null || (!!payload?.items.length&&!completed)} onClick={next}>加载下一批</button>:<Link className="ghost-button" to={backUrl}>返回{source==='wrong'?'错题清单':'练习分类'}</Link>}
        </div>
      </section>
    </>}
  </div>;
}

function TrainingResult({feedback,busy,onReview}:{feedback:TrainingFeedback;busy:boolean;onReview:(right:boolean)=>void}) {
  const pending=feedback.gradingStatus==='self_review';
  const subjective=pending || feedback.gradingStatus==='self_marked';
  return <div className={`training-result ${pending?'is-pending':feedback.isRight?'is-correct':'is-wrong'}`} role="status">
    <strong>{pending?'已提交，待自评':feedback.isRight?(subjective?'自评：回答正确':'回答正确'):(subjective?'自评：需要巩固，已加入错题':'回答错误，已加入错题')}</strong>
    {pending&&<p>请按自己的掌握情况选择自评结果。{feedback.inWrongQuestions?'本题仍保留在错题清单，确认答对后移出。':''}</p>}
    <p><b>你的答案：</b>{feedback.myAnswer}</p>
    {subjective&&<div className="secondary-actions"><button type="button" className="ghost-button" disabled={busy} onClick={()=>onReview(true)}>我答对了</button><button type="button" className="ghost-button" disabled={busy} onClick={()=>onReview(false)}>加入错题</button></div>}
    {feedback.inWrongQuestions&&<Link className="training-wrong-link" to="/student/analysis">查看错题清单</Link>}
  </div>;
}
