import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { fetchWrongQuestions, fetchWrongQuestionDetail } from '../api';
import type { WrongQuestionPagePayload, QuestionTrainingPayload } from '../types';
import { protectedQuestionContent } from '../protectedQuestionContent';

export function WrongQuestionsPage() {
  const [search, setSearch] = useSearchParams();
  const pointId = Number(search.get('pointId') || 0);
  const pointName = search.get('pointName') || '';
  const typeId = Number(search.get('typeId') || 0);
  const [after, setAfter] = useState(0);
  const [previous, setPrevious] = useState<number[]>([]);
  const [data, setData] = useState<WrongQuestionPagePayload | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const [selected, setSelected] = useState<number[]>([]);
  const [detailId, setDetailId] = useState<number | null>(null);
  const [detail, setDetail] = useState<QuestionTrainingPayload | null>(null);
  const [detailError, setDetailError] = useState('');
  const pending = useRef(false);

  useEffect(() => {
    const controller = new AbortController();
    let active = true;
    const timeout = window.setTimeout(() => controller.abort(), 15000);
    setLoading(true); pending.current = true; setError(''); setSelected([]); setDetailId(null);
    const params = new URLSearchParams({pointId: String(pointId), typeId: String(typeId), after: String(after), limit:'20'});
    if (pointName) params.set('pointName', pointName);
    fetchWrongQuestions(params, controller.signal).then(result => {if (active) setData(result);})
      .catch(reason => {if (active) setError(controller.signal.aborted ? '加载超时，请稍后重试。' : reason instanceof Error ? reason.message : '错题加载失败');})
      .finally(() => {window.clearTimeout(timeout); if (active) {setLoading(false); pending.current = false;}});
    return () => {active = false; controller.abort(); window.clearTimeout(timeout);};
  }, [pointId, pointName, typeId, after, retry]);

  useEffect(() => {
    setDetail(null); setDetailError('');
    if (detailId === null) return;
    const controller = new AbortController(); let active = true;
    const timeout = window.setTimeout(() => controller.abort(), 15000);
    fetchWrongQuestionDetail(detailId, controller.signal).then(result => {if (active) setDetail(result);})
      .catch(reason => {if (active) setDetailError(controller.signal.aborted ? '详情加载超时，请重试。' : reason instanceof Error ? reason.message : '详情加载失败');})
      .finally(() => window.clearTimeout(timeout));
    return () => {active = false; controller.abort(); window.clearTimeout(timeout);};
  }, [detailId]);

  function filter(point: number, type: number, name = pointName) {
    setAfter(0); setPrevious([]); setSelected([]); setDetailId(null);
    setSearch({pointId: String(point), typeId: String(type), ...(name ? {pointName: name} : {})}, {replace:true});
  }
  const trainingUrl = (ids?: number[]) => '/student/question-training?' + new URLSearchParams({source:'wrong', pointId:String(pointId), typeId:String(typeId), ...(pointName ? {pointName} : {}), ...(ids ? {ids: ids.join(',')} : {})});
  const allSelected = !!data?.items.length && data.items.every(q => selected.includes(q.questionId));

  return <div className="wrong-list-page page-stack">
    <section className="panel wrong-list-heading">
      <div><h2>错题清单</h2><p>找到薄弱内容，按需开展错题训练。</p></div>
      <Link className="primary-button" to={trainingUrl()}>训练当前筛选</Link>
    </section>
    <section className="panel wrong-list-filters">
      <label>二级分类<select value={pointId > 0 ? `id:${pointId}` : pointName}
        onChange={event => filter(0, typeId, event.target.value)}>
        <option value="">全部二级分类</option>
        {pointId > 0 && <option value={`id:${pointId}`}>{data?.points.find(point => point.id === pointId)?.name || '指定分类'}</option>}
        {[...new Set(data?.points.map(point => point.name) ?? [])].map(name => <option value={name} key={name}>{name}</option>)}
      </select></label>
      <div className="wrong-type-tags" role="group" aria-label="题型筛选">
        {[[0,'全部题型'],[1,'选择题'],[4,'填空题'],[5,'简答题']].map(([id, name]) =>
          <button type="button" key={id} aria-pressed={typeId === id} onClick={() => filter(pointId, Number(id))}>{name}</button>)}
      </div>
    </section>
    <section className="panel wrong-list-body" aria-busy={loading}>
      <div className="wrong-list-toolbar">
        <label><input type="checkbox" checked={allSelected} disabled={loading || !!error || !data?.items.length} aria-label="全选当前页"
          onChange={event => setSelected(event.target.checked ? data!.items.map(q => q.questionId) : [])} />全选当前页 <span>已选 {selected.length} 题</span></label>
        {selected.length > 0 && !loading && !error ? <Link className="ghost-button" to={trainingUrl(selected)}>训练所选错题</Link> : <button className="ghost-button" type="button" disabled>训练所选错题</button>}
      </div>
      {loading ? <p className="page-state" role="status">正在加载错题...</p> : error ? <div role="alert" className="error-banner">{error} <button type="button" className="ghost-button" onClick={() => setRetry(value => value + 1)}>重试</button></div> :
        !data?.items.length ? <div className="wrong-list-empty" role="status"><h3>当前条件下没有可用错题</h3><p>{data?.hasMore ? '部分历史题目已不可用，可继续翻页查看。' : '可以更换筛选条件，或先开始分类练习。'}</p><Link className="ghost-button" to="/student/practice">选择练习内容</Link></div> :
          data.items.map(question => <article className="wrong-list-row" key={question.questionId}>
            <input type="checkbox" checked={selected.includes(question.questionId)} aria-label={`选择题目：${question.title}`}
              onChange={event => setSelected(values => event.target.checked ? [...values, question.questionId].slice(0,20) : values.filter(id => id !== question.questionId))} />
            <div className="wrong-list-question protected-question-content" {...protectedQuestionContent}><h3>{question.title || '未命名题目'}</h3><div className="wrong-list-tags"><span>{question.pointName}</span><span>{question.typeId === 1 || question.typeId === 2 ? '选择题' : question.typeName}</span></div>
              {detailId === question.questionId && <div className="wrong-question-detail">
                {detailError ? <p role="alert">{detailError}</p> : !detail ? <p role="status">正在加载详情...</p> : <fieldset className="training-answer-fieldset" disabled>
                  {detail.items.map(item => <div className="question-panel" key={item.question.questionId} dangerouslySetInnerHTML={{__html:item.html}} />)}
                </fieldset>}
              </div>}
            </div>
            <div className="wrong-list-actions"><button type="button" onClick={() => setDetailId(detailId === question.questionId ? null : question.questionId)} aria-expanded={detailId === question.questionId}>{detailId === question.questionId ? '收起详情' : '查看详情'}</button><Link to={trainingUrl([question.questionId])}>练这一题</Link></div>
          </article>)}
      <div className="wrong-list-pagination">
        <span>第 {previous.length + 1} 页 · 每次最多 20 题{!loading && !error && data ? ` · 本页 ${data.items.length} 题` : ''}</span>
        <div><button type="button" className="ghost-button" disabled={loading || previous.length === 0} onClick={() => {if(pending.current)return; pending.current = true; setAfter(previous[previous.length-1]); setPrevious(values => values.slice(0,-1));}}>上一页</button>
          <button type="button" className="ghost-button" disabled={loading || !!error || !data?.hasMore} onClick={() => {if(pending.current || !data)return; pending.current = true; setPrevious(values => [...values,after]); setAfter(data.nextCursor);}}>下一页</button></div>
      </div>
    </section>
  </div>;
}
