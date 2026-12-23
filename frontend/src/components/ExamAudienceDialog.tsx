import {useEffect,useRef,useState} from 'react';
import {fetchAudience,fetchCandidates,saveAudience} from '../examAudience';
import type {Audience,AudienceMember,Candidates} from '../examAudience';
import {fetchDepartments} from '../api';

const rosterPageSize = 20;

export function ExamAudienceDialog({paperId,publish,ended=false,onClose,onSaved}:{paperId:number;publish:boolean;ended?:boolean;onClose:()=>void;onSaved:()=>void}) {
  const dialog=useRef<HTMLDialogElement>(null);
  const [pickedPage,setPickedPage]=useState(1);
  const [payload,setPayload]=useState<Audience>();
  const [selected,setSelected]=useState<Record<number,AudienceMember>>({});
  const [candidates,setCandidates]=useState<Candidates>();
  const [group,setGroup]=useState('');
  const [groups,setGroups]=useState<string[]>([]);
  const [groupLoadFailed,setGroupLoadFailed]=useState(false);
  const [stageId,setStageId]=useState(0),[search,setSearch]=useState(''),[query,setQuery]=useState(''),[page,setPage]=useState(1);
  const [busy,setBusy]=useState(false),[error,setError]=useState(''),[loading,setLoading]=useState(true);
  useEffect(() => {
    const element = dialog.current;
    if (!element) return;
    if (!element.open) element.showModal();
    return () => { if (element.open) element.close(); };
  }, []);
  useEffect(()=>{
    const controller=new AbortController();
    fetchAudience(paperId,controller.signal).then(value=>{setPayload(value);setSelected(Object.fromEntries(value.members.map(member=>[member.id,member])));}).catch(e=>{if(!controller.signal.aborted)setError(e.message);}).finally(()=>{if(!controller.signal.aborted)setLoading(false);});
    return ()=>controller.abort();
  },[paperId]);
  useEffect(()=>{
    const controller=new AbortController();setCandidates(undefined);
    fetchCandidates(stageId,query,group,page,false,controller.signal).then(value=>{
      if (controller.signal.aborted) return;
      const lastPage=Math.max(1,Math.ceil(value.total/value.pageSize));
      if (page>lastPage) setPage(lastPage);
      else setCandidates(value);
    }).catch(e=>{if(!controller.signal.aborted)setError(e.message);});
    return ()=>controller.abort();
  },[stageId,query,group,page]);
  useEffect(()=>{
    const controller=new AbortController();
    fetchDepartments(controller.signal).then(value=>{
      if (!controller.signal.aborted) setGroups(value.items.map(item=>item.name));
    }).catch(()=>{
      if (!controller.signal.aborted) setGroupLoadFailed(true);
    });
    return ()=>controller.abort();
  },[]);
  function add(members:AudienceMember[]) {setSelected(current=>{const next={...current};members.forEach(member=>{if(!next[member.id])next[member.id]=member;});return next;});}
  function remove(id:number) {setSelected(current=>{if(current[id]?.started)return current;const next={...current};delete next[id];return next;});}
  async function addFiltered() {
    setBusy(true);setError('');
    try {const all=await fetchCandidates(stageId,query,group,1,true);add(all.items);}catch(e){setError(e instanceof Error?e.message:'加入成员失败');}finally{setBusy(false);}
  }
  async function save() {
    if(!payload || busy)return;
    setBusy(true);setError('');
    try {await saveAudience(paperId,payload.version,Object.keys(selected).map(Number),publish);onSaved();}
    catch(e){setError(e instanceof Error?e.message:'保存失败');}finally{setBusy(false);}
  }
  const picked=Object.values(selected);
  const pickedPages=Math.max(1,Math.ceil(picked.length/rosterPageSize));
  const candidatePages=candidates ? Math.ceil(candidates.total/candidates.pageSize) : 0;
  useEffect(()=>{setPickedPage(value=>Math.min(value,pickedPages));},[pickedPages]);
  return <dialog ref={dialog} aria-labelledby="exam-audience-title" className="panel exam-audience-dialog" onCancel={event=>{event.preventDefault();if(!busy)onClose();}}>
    <div className="panel-heading audience-header"><h2 id="exam-audience-title">{publish?'选择考试成员并发布':'管理考试成员'}{payload?` · ${payload.name}`:''}</h2><button className="ghost-button" disabled={busy} onClick={onClose}>关闭</button></div>
    <div className="audience-body">
    <p className="audience-intro">{ended
      ? '本场考试已结束。调整名单仅用于人员管理，保留原答卷和成绩。'
      : '工程师阶段按账号注册时长自动计算，满14天、满自然月依次晋级。阶段用于批量选人，最终勾选名单决定考试资格。后续新加入或阶段发生变化的成员不会自动加入本场考试。'}</p>
    {!ended&&payload&&!payload.configured&&payload.status===1&&<p className="training-feedback">这是旧版开放范围试卷。保存后将仅对名单成员开放；已开始考试的成员已自动保留。</p>}
    {loading?<p className="exam-loading" role="status"><span className="exam-spinner" aria-hidden="true"/>正在加载名单...</p>:payload&&<>
      <div className="audience-columns"><section className="audience-available"><h3>添加考试成员</h3>
      <form className="audience-search" onSubmit={event=>{event.preventDefault();setQuery(search);setPage(1);}}>
        <label>工程师阶段筛选<select aria-label="工程师阶段筛选" value={stageId} disabled={busy} onChange={event=>{setStageId(Number(event.target.value));setPage(1);}}><option value={0}>全部工程师阶段</option>{payload.stages.map(stage=><option key={stage.id} value={stage.id}>{stage.name}</option>)}</select></label>
        <label>部门小组<select value={group} disabled={busy} onChange={event=>{setGroup(event.target.value);setPage(1);}}>
          <option value="">全部组别</option>
          <option value="unassigned">未分组</option>
          {groups.map(name=><option key={name} value={`group:${name}`}>{name}</option>)}
        </select>{groupLoadFailed&&<small role="status">组别加载失败，请重新打开名单</small>}</label>
        <label>搜索成员<input value={search} maxLength={100} disabled={busy} placeholder="姓名、账号或邮箱" onChange={event=>setSearch(event.target.value)}/></label>
        <button className="ghost-button" disabled={busy} type="submit">搜索</button>
        <button className="ghost-button" disabled={busy||!candidates?.total} type="button" onClick={()=>void addFiltered()}>加入当前筛选的全部成员</button>
      </form>
      <p>可选成员 {candidates?.total || 0} 人 · 切换筛选会保留已选名单。</p>
      <div className="table-shell"><table className="data-table"><thead><tr><th>选择</th><th>姓名 / 账号</th><th>工程师阶段</th></tr></thead><tbody>
        {candidates?.items.map(member=><tr key={member.id}><td><input aria-label={`选择 ${member.name}`} type="checkbox" disabled={busy||!!selected[member.id]?.started} checked={!!selected[member.id]} onChange={event=>event.target.checked?add([member]):remove(member.id)}/></td><td><strong>{member.name}</strong><small className="member-account">{member.username}</small></td><td>{payload.stages.find(stage=>stage.id===member.stageId)?.name || '注册时间缺失/异常'}</td></tr>)}
      </tbody></table></div>
      <div className="pagination-bar"><button className="ghost-button" disabled={busy||page<=1} onClick={()=>setPage(value=>value-1)}>上一页</button><span aria-live="polite">{candidates ? `${candidatePages ? page : 0} / ${candidatePages}` : '—'}</span><button className="ghost-button" disabled={busy||page>=candidatePages} onClick={()=>setPage(value=>value+1)}>下一页</button></div>
      </section><section className="audience-picked"><h3>最终考试名单 · {picked.length} 人</h3>
      <p>已开始或提交考试的成员不能移除，考试记录和成绩继续保留。</p>
      <div className="table-shell"><table className="data-table"><thead><tr><th>考试成员</th><th>状态</th><th>操作</th></tr></thead><tbody>{picked.slice((pickedPage-1)*rosterPageSize,pickedPage*rosterPageSize).map(member=><tr key={member.id}><td><strong>{member.name}</strong><small className="member-account">{member.username}</small></td><td><span className={`member-state ${member.started?'is-locked':''}`}>{member.started?'已开始 / 已提交':!member.enabled?'已禁用':'未开始'}</span></td><td><button className="ghost-button" title={member.started?'保留已有答卷，不能移除':`将 ${member.name} 移出本场考试`} disabled={busy||member.started} onClick={()=>remove(member.id)}>移除</button></td></tr>)}</tbody></table>{!picked.length&&<p className="audience-empty">暂无考试成员，请从左侧选择加入。</p>}</div>
      {pickedPages>1&&<div className="pagination-bar"><button className="ghost-button" disabled={pickedPage<=1} onClick={()=>setPickedPage(v=>v-1)}>上一页</button><span>{pickedPage} / {pickedPages}</span><button className="ghost-button" disabled={pickedPage>=pickedPages} onClick={()=>setPickedPage(v=>v+1)}>下一页</button></div>}
      </section></div>
    </>}
    </div>
    {error&&<p className="error-banner audience-error" role="alert">{error}</p>}
    {!loading&&payload&&<div className="audience-footer"><strong>确认范围：{picked.length} 人</strong><button className="primary-button" disabled={busy||!picked.length} onClick={()=>void save()}>{busy?<><span className="exam-spinner" aria-hidden="true"/>正在处理…</>:publish?'确认名单并发布':'保存考试名单'}</button><button className="ghost-button" disabled={busy} onClick={onClose}>取消</button></div>}
  </dialog>;
}
