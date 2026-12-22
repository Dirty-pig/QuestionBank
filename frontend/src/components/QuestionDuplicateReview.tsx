import { useEffect, useMemo, useRef, useState } from 'react';
import type { DuplicateItem, DuplicateMatch, DuplicateReview, ReviewChoices } from '../api';
import './questionDuplicateReview.css';

const types = ['', '单选题', '多选题', '判断题', '填空题', '简答题', '论述题', '分析题'];
const choice = (q: DuplicateItem) => q.type === 1 || q.type === 2;
const selected = (q: DuplicateItem, key: string) => q.answer.toUpperCase().includes(key);
const meta = (q: DuplicateItem) => [
  types[q.type], [q.category, q.topic, q.subtopic].filter(Boolean).join(' / '),
  q.stage, q.points + ' 分', ['', '简单', '中等', '困难'][q.difficulty] || '',
].filter(Boolean).join(' · ');

function tag(m: DuplicateMatch) {
  if (m.crossType) return '跨题型相似';
  if (m.sameText && !m.sameAnswer) return m.incoming.type >= 5 ? '参考答案不同' : '答案冲突';
  if (m.autoSkip) return '完全重复';
  if (m.sameText) return '文字相同，需核对';
  return '文字相似';
}

// Preserve matching runs between edits. Limit the comparison matrix for long answers.
function markChanges(value: string, other: string) {
  if (!value) return '—';
  if (value === other) return value;
  const a = Array.from(value), b = Array.from(other);
  const keep = new Set<number>();
  if (a.length * b.length < 500000) {
    const width = b.length + 1;
    const cells = new Uint16Array((a.length + 1) * width);
    for (let i = a.length - 1; i >= 0; --i) {
      for (let j = b.length - 1; j >= 0; --j) {
        const p = i * width + j;
        cells[p] = a[i] === b[j] ? 1 + cells[p + width + 1] : Math.max(cells[p+1], cells[p+width]);
      }
    }
    for (let i = 0, j = 0; i < a.length && j < b.length;) {
      if (a[i] === b[j]) { keep.add(i++); j++; }
      else if (cells[(i+1)*width+j] >= cells[i*width+j+1]) i++;
      else j++;
    }
  } else {
    let i = 0;
    while (i < a.length && a[i] === b[i]) keep.add(i++);
    for (let k=1; k<=Math.min(a.length,b.length)-i && a[a.length-k]===b[b.length-k]; k++) keep.add(a.length-k);
  }
  const segments = [];
  for (let start=0; start<a.length;) {
    let end=start+1;
    while (end<a.length && keep.has(start)===keep.has(end)) end++;
    const part = a.slice(start,end).join('');
    segments.push(keep.has(start) ? part : <mark key={start}>{part}</mark>);
    start=end;
  }
  return segments;
}

function Answer({ value, other }: {value: string; other: string}) {
  const marked = useMemo(() => markChanges(value,other), [value,other]);
  if (value.length < 240) return <div className="dup-answer">{marked}</div>;
  return <details><summary>查看全文 · {value.length} 字</summary><div className="dup-answer">{marked}</div></details>;
}

function Side({ item: q, other, left, only, match }: {
  item: DuplicateItem; other: DuplicateItem; left: boolean; only: boolean; match: DuplicateMatch;
}) {
  const keys = Array.from(new Set([...Object.keys(q.options), ...Object.keys(other.options)])).sort();
  const answers = q.answer.split('|'), compared = other.answer.split('|');
  const source = left ? (q.row ? '待导入试题' : '本次录入') : (q.row ? '同一文件' : '题库原题');
  const info = [q.author, q.group].filter(Boolean).join(' · ');
  return <section className="dup-side">
    <div className="dup-source"><strong>{source}</strong>
      {q.row ? '第 ' + q.row + ' 行' : q.id ? '#' + q.id : ''}
      {q.images && <span className="dup-chip">含图片</span>}
    </div>
    <div className="dup-meta">{meta(q)}{info && ' · ' + info}</div>
    <div className="dup-stem">{only && q.title === other.title ? <small>题干相同</small> : markChanges(q.title, other.title)}</div>
    {choice(q) ? keys.map(k => {
      const correct = selected(q,k);
      if (only && choice(other) && q.options[k] === other.options[k] && correct === selected(other,k)) return null;
      return <div className={'dup-option' + (correct ? ' correct' : '')} key={k}>
        <b>{k}</b><span>{markChanges(q.options[k] ?? '', other.options[k] ?? '')}</span>{correct && <em>✓ 答案</em>}
      </div>;
    }) : q.type === 4 ? Array.from({length: Math.max(answers.length, other.type === 4 ? compared.length : 0)}, (_,i) => {
      const v = answers[i]?.trim() || '', ref = other.type === 4 ? compared[i]?.trim() || '' : '';
      return only && v===ref ? null : <div key={i} className="dup-option"><small>第 {i+1} 空</small><span>{markChanges(v,ref)}</span></div>;
    }) : (!only || !match.sameAnswer) && <><small>参考答案</small><Answer value={q.answer} other={other.answer}/></>}
    {only && match.sameAnswer && !match.crossType && <small>答案相同</small>}
    {(q.analysis || other.analysis) && (!only || q.analysis !== other.analysis) &&
      <details className="dup-analysis"><summary>解析{q.analysis !== other.analysis ? '有差异' : ''}</summary>
        <div className="dup-answer">{markChanges(q.analysis,other.analysis)}</div></details>}
  </section>;
}

function Compare({ match: m, only, toggle }: {match: DuplicateMatch; only: boolean; toggle: () => void}) {
  return <>
    <div className="dup-line dup-score">
      <div className="dup-flex"><strong>文本相似度</strong><b>{m.similarity}%</b>
        <span className={'dup-chip' + (tag(m)==='答案冲突' ? ' warn' : '')}>{tag(m)}</span>
        {!m.sameText && !m.sameAnswer && !m.crossType && <span className="dup-chip warn">答案不同</span>}
      </div>
      <label><input type="checkbox" checked={only} onChange={toggle}/>只看差异</label>
    </div>
    {(m.incoming.images || m.original.images) && <div className="dup-note">图片不参与文字查重，请核对原图后再决定。</div>}
    <div className="dup-columns">
      <Side item={m.incoming} other={m.original} left only={only} match={m}/>
      <Side item={m.original} other={m.incoming} left={false} only={only} match={m}/>
    </div>
  </>;
}

function Title({ title, note, review }: {title: string; note: string; review: DuplicateReview}) {
  return <div className="dup-heading"><div className="dup-line"><h2>{title}</h2><small>查重阈值 85%</small></div>
    <div>{note}</div>
    {review.unreadable > 0 && <div className="dup-note">{review.unreadable} 道旧题缺少可解析的题干，未参与对比。</div>}
  </div>;
}

export function ManualReview({review,busy,back,skip,save,error}: {
  review: DuplicateReview; busy: boolean; back: () => void; skip: () => void; save: () => void; error: string;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const [only,setOnly] = useState(false);
  useEffect(() => {
    const node = ref.current!;
    node.showModal();
    return () => node.close();
  }, []);
  const m = review.matches[0];
  return <dialog className="dup-root dup-modal" aria-label="试题查重" ref={ref}
    onCancel={event => { event.preventDefault(); if (!busy) back(); }}>
    <Title title={m ? '发现相似试题' : '查重结果已更新'} note={m ? '已匹配到题库中最相似的一道题' : '当前没有超过阈值的试题，请重新确认保存。'} review={review}/>
    <div className="dup-box">
      {m && <Compare match={m} only={only} toggle={() => setOnly(!only)}/>}
      {error && <div role="alert" className="dup-note">{error}</div>}
      <div className="dup-line dup-footer">
        <button type="button" className="ghost-button" disabled={busy} onClick={back}>返回修改</button>
        <div className="dup-flex">
          <button type="button" className="ghost-button" disabled={busy} onClick={skip}>跳过此题</button>
          <button type="button" className="primary-button" disabled={busy} onClick={save}>{busy ? '正在保存…' : m ? '仍然新增' : '确认保存'}</button>
        </div>
      </div>
    </div>
  </dialog>;
}

export function BatchReview({review,file,busy,back,save}: {
  review: DuplicateReview; file: string; busy: boolean; back: () => void; save: (choices: ReviewChoices) => void;
}) {
  const {matches,total} = review;
  const [index,setIndex] = useState(0);
  const [only,setOnly] = useState(false);
  const [picks,setPicks] = useState<ReviewChoices>(() => Object.fromEntries(
    matches.filter(m => m.autoSkip).map(m => [m.incoming.row,'skip' as const])));
  const waiting = matches.filter(m => !picks[m.incoming.row]).length;
  const skipped = Object.values(picks).filter(v => v==='skip').length;
  const count = total - waiting - skipped;
  const current = matches[index];
  const decision = current && picks[current.incoming.row];
  const list = useRef<HTMLElement>(null);
  useEffect(() => {
    const active = list.current?.querySelector<HTMLElement>('[aria-current="true"]');
    if (active && list.current) {
      const parent = list.current;
      if (active.offsetTop < parent.scrollTop || active.offsetTop+active.clientHeight > parent.scrollTop+parent.clientHeight)
        parent.scrollTop = active.offsetTop;
      if (active.offsetLeft < parent.scrollLeft || active.offsetLeft+active.clientWidth > parent.scrollLeft+parent.clientWidth)
        parent.scrollLeft = active.offsetLeft;
    }
  },[index]);
  function decide(value: 'skip'|'add') {
    const next = { ...picks, [current.incoming.row]: value };
    setPicks(next);
    const pending = matches.findIndex((m,i) => i>index && !next[m.incoming.row]);
    const target = pending<0 ? matches.findIndex(m => !next[m.incoming.row]) : pending;
    if (target>=0) setIndex(target);
  }
  return <section className="dup-root">
    <Title title="导入前查重" note={file+' · '+total+' 道可导入，'+(total-matches.length)+' 道未发现重复'} review={review}/>
    {current ? <div className="dup-batch">
      <aside className="dup-box dup-queue" ref={list} aria-label="相似题目">
        <div className="dup-line dup-list-title"><strong>相似题目</strong><small>{waiting} 项待确认</small></div>
        {matches.map((m,i) => {
          const pick = picks[m.incoming.row];
          return <button key={m.incoming.row} disabled={busy} type="button" aria-current={index===i} onClick={() => setIndex(i)}>
            <span className="dup-line"><b>第 {m.incoming.row} 行</b><b>{m.similarity}%</b></span>
            <span className="dup-summary">{m.incoming.title}</span>
            <span className="dup-line"><small>{m.original.row?'文件内':tag(m)}</small>
              <small className={pick?'decided':'waiting'}>{pick==='add'?'将导入':pick==='skip'?'已跳过':'待确认'}</small></span>
          </button>;
        })}
      </aside>
      <div className="dup-box dup-current">
        <Compare key={current.incoming.row} match={current} only={only} toggle={() => setOnly(!only)}/>
        <div className="dup-line dup-footer">
          <small>{decision==='skip'?'已选择跳过':decision==='add'?'已选择导入':'尚未处理'}</small>
          <div className="dup-flex">
            <button type="button" className="ghost-button" onClick={() => decide('skip')} disabled={busy||decision==='skip'}>跳过此题</button>
            <button type="button" className="primary-button" onClick={() => decide('add')} disabled={busy||decision==='add'}>保留导入</button>
          </div>
        </div>
      </div>
    </div> : <div className="dup-box dup-clear">未发现超过阈值的相似题目</div>}
    <div className="dup-box dup-line dup-total">
      <div className="dup-flex" aria-live="polite"><span>预计导入 <b>{count}</b> 题</span><small>已跳过 {skipped} 题 · 待确认 {waiting} 题</small></div>
      <div className="dup-flex">
        <button type="button" className="ghost-button" disabled={busy} onClick={back}>返回上传</button>
        <button type="button" className="primary-button" disabled={busy || waiting>0} onClick={() => save(picks)}>
          {busy?'正在确认…':count===0?'确认全部跳过':'确认导入 '+count+' 题'}
        </button>
      </div>
    </div>
  </section>;
}
