import {useEffect, useRef, useState} from 'react';
import {fetchCategoryAccess, fetchCategoryFields, saveCategoryAccess} from '../api';
import type {CategoryAccess, CategoryField} from '../types';

export function CategoryAccessDialog({userId,name,onClose,onSaved}:{userId:number;name:string;onClose:()=>void;onSaved:()=>void}) {
  const [access,setAccess]=useState<CategoryAccess|null>(null);
  const [fields,setFields]=useState<CategoryField[]>([]);
  const [mode,setMode]=useState<CategoryAccess['mode']>('NONE');
  const [ids,setIds]=useState<number[]>([]);
  const [error,setError]=useState('');
  const [saving,setSaving]=useState(false);
  const dialog=useRef<HTMLDialogElement>(null);
  useEffect(()=>{
    dialog.current?.showModal();
    const controller=new AbortController();
    Promise.all([fetchCategoryAccess(userId,controller.signal),fetchCategoryFields(controller.signal)]).then(([value,options])=>{
      setAccess(value);setMode(value.mode);setIds(value.fields.map(f=>f.fieldId));setFields(options);
    }).catch(reason=>{if(!controller.signal.aborted)setError(reason instanceof Error?reason.message:'权限加载失败');});
    return()=>{controller.abort();};
  },[userId]);
  async function save(){
    if(!access)return;
    setSaving(true);setError('');
    try{await saveCategoryAccess(userId,{version:access.version,mode,fieldIds:mode==='SELECTED'?ids:[]});onSaved();}
    catch(reason){setError(reason instanceof Error?reason.message:'权限保存失败');}
    finally{setSaving(false);}
  }
  return <dialog ref={dialog} className="category-access-dialog" aria-labelledby="category-access-title" onCancel={event=>{event.preventDefault();if(!saving)onClose();}}>
    <div className="panel-heading"><h2 id="category-access-title">题库权限 · {name}</h2><button className="ghost-button" disabled={saving} onClick={onClose}>关闭</button></div>
    <p className="muted-text">控制成员日常练习和错题的可见范围。参加考试由考试名单决定。</p>
    {error?<div className="error-banner" role="alert">{error}</div>:null}
    {!access?<p>正在读取权限…</p>:<>
      <label className="category-access-mode">授权范围<select aria-label="授权范围" value={mode} disabled={saving} onChange={e=>setMode(e.target.value as CategoryAccess['mode'])}>
        <option value="NONE">无题库权限</option><option value="SELECTED">指定一级分类</option><option value="ALL">全部分类（含后续新增）</option>
      </select></label>
      {mode==='SELECTED'?<fieldset className="category-access-options" disabled={saving}><legend>选择可使用的一级分类</legend>
        {fields.length===0?<p>暂无可授权分类，请先维护一级分类。</p>:fields.map(field=><label key={field.fieldId}><input type="checkbox" checked={ids.includes(field.fieldId)} onChange={e=>setIds(previous=>e.target.checked?[...previous,field.fieldId]:previous.filter(id=>id!==field.fieldId))}/><span>{field.fieldName}</span></label>)}
      </fieldset>:<div className="status-note">{mode==='ALL'?'可使用全部有效分类，后续新增分类也自动开放。':'无法读取题库、练习或错题内容；原作答记录继续保留。'}</div>}
      <div className="secondary-actions"><button className="ghost-button" disabled={saving} onClick={onClose}>取消</button><button className="primary-button" disabled={saving||(mode==='SELECTED'&&ids.length===0)} onClick={()=>void save()}>{saving?'正在保存…':'保存权限'}</button></div>
    </>}
  </dialog>;
}
