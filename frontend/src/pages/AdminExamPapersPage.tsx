import {Fragment,useEffect,useState} from 'react';
import {Link,useNavigate,useSearchParams} from 'react-router-dom';
import {ExamAudienceDialog} from '../components/ExamAudienceDialog';
import {ListActionIcon} from '../components/AdminListControls';
import {deleteAdminExamPaper} from '../api';
type Bucket='active'|'ended'|'draft'|'review';
type Paper={id:number;name:string;duration:number;total_point:number;pass_point:number;paper_type:string;creator_name:string;badge:string;opens_at:number|null;closes_at:number|null;ended_at:number|null;pending_count:number;has_records:number;ai_enabled:number;ai_active:number;ai_retryable:number};
type Payload={items:Paper[];counts:Record<Bucket,number>;page:{pageNo:number;totalPage:number;totalRecord:number;pageSize:number}};
const buckets:Array<{id:Bucket;label:string;hint:string}>= [{id:'active',label:'正在进行',hint:'已发布及待开始的考试'},{id:'ended',label:'已经结束',hint:'历史成绩与待批阅答卷'},{id:'review',label:'待阅卷',hint:'集中查看有待批阅答卷的试卷'},{id:'draft',label:'草稿试卷',hint:'编辑后确认名单并发布'}];
const badges:Record<string,string>={draft:'草稿',manual_end:'手动结束',expired:'已截止',scheduled:'待开始',unbounded:'未设置截止时间',running:'进行中'};
const typeName:Record<string,string>={'1':'随机组卷','2':'模拟考试','3':'专家试卷'};
const base=(import.meta.env.VITE_API_BASE_URL||'').replace(/\/$/,'')+'/api/app/admin/paper-lifecycle';
async function call(path:string,init?:RequestInit){const response=await fetch(base+path,{credentials:'include',...init});const body=await response.json();if(!response.ok)throw Error(body.messageInfo||'操作失败');return body;}
const date=(value:number|null)=>value?new Date(value).toLocaleString('zh-CN',{hour12:false}):'未设置';
export function AdminExamPapersPage(){
 const navigate=useNavigate();const [params,setParams]=useSearchParams();const requested=params.get('bucket');const bucket:Bucket=requested==='ended'||requested==='draft'||requested==='review'?requested:'active';const type=params.get('type')||'0',query=params.get('search')||'',page=Math.max(1,Number(params.get('page'))||1);
 const [text,setText]=useState(query),[payload,setPayload]=useState<Payload>(),[loading,setLoading]=useState(true),[error,setError]=useState(''),[message,setMessage]=useState(''),[tick,setTick]=useState(0),[busy,setBusy]=useState(false),[audience,setAudience]=useState<{id:number;publish:boolean;ended?:boolean}|null>(null);
 const [expandedPaperId,setExpandedPaperId]=useState<number|null>(null);
 useEffect(()=>setExpandedPaperId(null),[bucket,type,query,page]);
 function change(values:Record<string,string>){const next=new URLSearchParams(params);Object.entries(values).forEach(([key,value])=>next.set(key,value));setParams(next);}
 useEffect(()=>setText(query),[query]);
 useEffect(()=>{const controller=new AbortController();setLoading(true);setError('');call(`?${new URLSearchParams({bucket,type,search:query,page:String(page)})}`,{signal:controller.signal}).then(value=>{if(!controller.signal.aborted)setPayload(value);}).catch(reason=>{if(!controller.signal.aborted)setError(reason.message);}).finally(()=>{if(!controller.signal.aborted)setLoading(false);});return()=>controller.abort();},[bucket,type,query,page,tick]);
 useEffect(()=>{const timer=window.setInterval(()=>{if(document.visibilityState==='visible'&&!audience&&!busy)setTick(v=>v+1);},30000);return()=>clearInterval(timer);},[audience,busy]);
 async function startAi(paper: Paper, ended: boolean) {
   const retry = paper.ai_retryable > 0;
   const scope = retry ? '仅把转人工的未完成答卷重新排队，保留已评题目，清除旧的转人工标注。' : ended ? '仅处理已交卷的待批阅答卷，不会重新开放考试。' : '已有待批阅答卷及后续交卷将由 AI 评阅。';
   if (!window.confirm('为“' + paper.name + '”' + (retry ? '重新加入 AI 评卷队列？' : '启动 AI 评卷？') + '\n' + scope + '\n保留已出分、人工暂存、申诉和退回重考记录。')) return;
   setBusy(true);
   setError('');
   setMessage('');
   try {
     const {queued} = await call('/' + paper.id + '/ai-grading', {method:'POST'});
     const count = queued > 0 ? '已加入评分队列 ' + queued + ' 份答卷。' : '当前没有可补评的答卷。';
     setMessage('“' + paper.name + '”已启用 AI 评卷。' + count + (ended ? '' : '后续交卷自动评分。'));
     setTick(v => v + 1);
   } catch (e) { setError((e as Error).message); }
   finally { setBusy(false); }
 }
 async function end(paper:Paper){if(!window.confirm(`确认结束“${paper.name}”？将禁止新开考，并按已保存答案收取进行中的答卷。成绩和历史记录继续保留。`))return;setBusy(true);setError('');try{await call(`/${paper.id}/end`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({reason:'管理员手动结束考试'})});setMessage('考试已结束，进行中的答卷将由后台收卷');change({bucket:'ended',page:'1'});setTick(v=>v+1);}catch(e){setError((e as Error).message);}finally{setBusy(false);}}
 async function copy(paper:Paper){setBusy(true);setError('');try{const result=await call(`/${paper.id}/copy`,{method:'POST'});navigate(`/admin/exam-papers/${result.generatedId}`);}catch(e){setError((e as Error).message);}finally{setBusy(false);}}
 async function remove(paper:Paper) {
   const kind = paper.badge === 'draft' ? '草稿' : '试卷';
   if (!window.confirm(`确认删除${kind}“${paper.name}”？删除后无法恢复。`)) return;
   setBusy(true);
   setError('');
   setMessage('');
   try {
     const response = await deleteAdminExamPaper(paper.id);
     if (response.result !== 'success') throw Error(response.messageInfo || '删除失败');
     setExpandedPaperId(null);
     setMessage(kind + '已删除');
     setTick(value => value + 1);
   } catch (error) {
     setError((error as Error).message);
   } finally {
     setBusy(false);
   }
 }
 return <div className="page-stack exam-papers-page">
 <section className="panel paper-library-header"><div className="panel-heading"><div><h2>试卷管理</h2><p>按考试进度管理试卷，历史成绩随卷保留。</p></div><Link className="primary-button" to="/admin/exam-papers/new">＋ 创建试卷</Link></div>
 <div className="paper-sections" role="tablist" aria-label="试卷状态分区">{buckets.map(tab=><button key={tab.id} role="tab" aria-selected={bucket===tab.id} className={bucket===tab.id?'is-active':''} onClick={()=>change({bucket:tab.id,page:'1'})}><span>{tab.label}<b>{payload?.counts[tab.id]??'—'}</b></span><small>{tab.hint}</small></button>)}</div>
 <form className="paper-library-filters" onSubmit={event=>{event.preventDefault();change({search:text,page:'1'});}}><label><span>搜索试卷</span><input value={text} maxLength={100} placeholder="输入试卷名称" onChange={event=>setText(event.target.value)}/></label><label><span>试卷类别</span><select value={type} onChange={event=>change({type:event.target.value,page:'1'})}><option value="0">全部类别</option>{Object.entries(typeName).map(([id,label])=><option key={id} value={id}>{label}</option>)}</select></label><button type="submit" className="ghost-button">搜索</button><button type="button" className="ghost-button" disabled={loading} onClick={()=>setTick(v=>v+1)}>{loading?'更新中…':'刷新'}</button></form>
 </section>
 {error&&<div className="error-banner" role="alert">{error}</div>}{message&&<p className="exam-notice" role="status">{message}</p>}
 <section className="panel"><div className="panel-heading"><h3>{buckets.find(v=>v.id===bucket)?.label}</h3><span>{payload?.page.totalRecord??0} 份试卷</span></div>{loading?<div className="page-state" role="status">正在加载当前分区…</div>:<>
 <div className="table-shell"><table className="data-table"><thead><tr><th>试卷名称</th><th>类别 / 答题时长</th><th>考试时间</th><th>状态</th><th>创建人</th><th>操作</th></tr></thead><tbody>{payload?.items.map(paper => {
   const draft = paper.badge === 'draft';
   const ended = paper.badge === 'manual_end' || paper.badge === 'expired';
   const manage = '/admin/exam-papers/' + paper.id + '/manage';
   const expanded = expandedPaperId === paper.id;
   const actionsId = 'paper-actions-' + paper.id;
   const toggleId = actionsId + '-toggle';
   return <Fragment key={paper.id}>
   <tr className={expanded ? 'paper-row-expanded' : undefined}>
     <td><strong>{paper.name}</strong><small className="member-account">总分 {paper.total_point} · 及格 {paper.pass_point}</small></td>
     <td>{typeName[paper.paper_type] || '其他'}<small className="member-account">{paper.duration} 分钟</small></td>
     <td>{draft ? '发布前设置时间' : <><small>开放：{date(paper.opens_at)}</small><br/><small>{paper.ended_at ? '结束：' + date(paper.ended_at) : '截止：' + date(paper.closes_at)}</small></>}</td>
     <td><span className={'paper-state state-' + paper.badge}>{badges[paper.badge]}</span>
       {paper.ai_enabled > 0 && <small className="paper-ai-state">
         {paper.ai_active > 0 ? 'AI 评分中 · ' + paper.ai_active + ' 份' : 'AI 评卷已启用'}
       </small>}
       {paper.pending_count > 0 && <small className="paper-pending">待批阅 {paper.pending_count} 人</small>}</td>
     <td>{paper.creator_name}</td>
     <td>
       <button id={toggleId} type="button" className="ghost-button admin-list-button paper-actions-toggle"
         aria-expanded={expanded} aria-controls={actionsId} aria-label={paper.name + (expanded ? '，收起操作' : '，展开操作')}
         onClick={() => setExpandedPaperId(expanded ? null : paper.id)}>
         <ListActionIcon name="chevron" />{expanded ? '收起操作' : '展开操作'}
       </button>
     </td>
   </tr>
   <tr id={actionsId} className="paper-actions-row" hidden={!expanded}>
     <td colSpan={6}>
       {expanded && <div className="paper-row-actions" role="group" aria-label={paper.name + '的操作'} onKeyDown={event => {
         if (event.key === 'Escape') {
           setExpandedPaperId(null);
           document.getElementById(toggleId)?.focus();
         }
       }}>
         {draft ? <>
           <Link className="primary-button admin-list-button" to={'/admin/exam-papers/' + paper.id}><ListActionIcon name="edit" />编辑草稿</Link>
           <button className="ghost-button admin-list-button" disabled={busy} onClick={() => setAudience({id:paper.id,publish:true})}><ListActionIcon name="publish" />发布</button>
         </> : <>
           {paper.pending_count > 0 && <Link className="primary-button admin-list-button" to={manage + '?state=pending'}><ListActionIcon name="review" />阅卷（{paper.pending_count}）</Link>}
           <Link className={paper.pending_count > 0 ? 'ghost-button admin-list-button' : 'primary-button admin-list-button'} to={manage}><ListActionIcon name="manage" />{ended ? '成绩 / 批阅' : '管理考试'}</Link>
           {(!paper.ai_enabled || paper.ai_retryable > 0) && <button className="ghost-button admin-list-button" disabled={busy}
             onClick={() => void startAi(paper, ended)}><ListActionIcon name="ai" />{paper.ai_retryable > 0
               ? '重试 AI 评卷（' + paper.ai_retryable + '）' : '启动 AI 评卷'}</button>}
           {paper.pending_count === 0 && !ended && <Link className="ghost-button admin-list-button" to={manage + '?state=submitted'}><ListActionIcon name="review" />阅卷</Link>}
           <button className="ghost-button admin-list-button" disabled={busy}
             onClick={() => setAudience({id:paper.id,publish:false,ended})}><ListActionIcon name="people" />管理人员</button>
         </>}
         <button className="ghost-button admin-list-button" disabled={busy} onClick={() => void copy(paper)}><ListActionIcon name="copy" />复制为新草稿</button>
         {!draft && !ended && <button className="ghost-button admin-list-button is-danger" disabled={busy} onClick={() => void end(paper)}><ListActionIcon name="stop" />结束考试</button>}
         {(draft || ended) && <button className="ghost-button admin-list-button is-danger"
           disabled={busy || paper.has_records > 0} title={paper.has_records > 0 ? '已有考试记录，不能删除' : undefined}
           onClick={() => void remove(paper)}><ListActionIcon name="delete" />{draft ? '删除草稿' : '删除试卷'}</button>}
       </div>}
     </td>
   </tr>
   </Fragment>;
 })}</tbody></table></div>
 {!payload?.items.length&&<div className="paper-empty">当前分区没有符合条件的试卷</div>}
 <div className="pagination-bar"><button className="ghost-button" disabled={!payload||payload.page.pageNo<=1} onClick={()=>change({page:String((payload?.page.pageNo||1)-1)})}>上一页</button><span>第 {payload?.page.pageNo||1} / {payload?.page.totalPage||1} 页</span><button className="ghost-button" disabled={!payload||payload.page.pageNo>=payload.page.totalPage} onClick={()=>change({page:String((payload?.page.pageNo||1)+1)})}>下一页</button></div></>}
 </section>
 {audience&&<ExamAudienceDialog paperId={audience.id} publish={audience.publish} ended={audience.ended} onClose={()=>setAudience(null)} onSaved={()=>{const published=audience.publish;setAudience(null);setMessage(published?'试卷已发布':'考试名单已保存');if(published)change({bucket:'active',page:'1'});setTick(v=>v+1);}}/>}
 </div>;
}
