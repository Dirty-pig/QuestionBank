import { FormEvent, useEffect, useRef, useState } from 'react';
import { createDepartment, deleteDepartment, fetchDepartments } from '../api';
import type { DepartmentItem } from '../types';

export function DepartmentManagementDialog({ onClose, onChanged }: {
  onClose(): void;
  onChanged(deletedName?: string): void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const nameInput = useRef<HTMLInputElement>(null);
  const [items, setItems] = useState<DepartmentItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [loaded, setLoaded] = useState(false);
  const [pending, setPending] = useState(false);
  const [name, setName] = useState('');
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [confirmDelete, setConfirmDelete] = useState<number | null>(null);

  useEffect(() => {
    if (dialog.current && !dialog.current.open) dialog.current.showModal();
    const controller = new AbortController();
    fetchDepartments(controller.signal).then(value => { if (!controller.signal.aborted) { setItems(value.items); setLoaded(true); } })
      .catch(reason => { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '部门加载失败'); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, []);

  async function reload() {
    setLoading(true);
    try {
      setItems((await fetchDepartments()).items);
      setLoaded(true);
      return true;
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '部门列表刷新失败，请重新加载');
      return false;
    } finally { setLoading(false); }
  }

  async function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const value = name.trim();
    if (!value || pending || loading || !loaded) return;
    setPending(true); setError(''); setNotice('');
    try {
      const result = await createDepartment(value);
      if (result.result !== 'success') throw new Error(result.messageInfo || '添加部门失败');
      setName(''); setNotice('部门已添加'); onChanged();
      await reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '添加部门失败');
    } finally { setPending(false); window.requestAnimationFrame(() => nameInput.current?.focus()); }
  }

  async function remove(item: DepartmentItem) {
    if (pending || loading) return;
    setPending(true); setError(''); setNotice('');
    try {
      const result = await deleteDepartment(item.id);
      if (result.result !== 'success') throw new Error(result.messageInfo || '删除部门失败');
      setConfirmDelete(null); setNotice('部门已删除'); onChanged(item.name);
      setItems(previous => previous.filter(value => value.id !== item.id));
      await reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '删除部门失败');
      setConfirmDelete(null);
      await reload();
    } finally { setPending(false); }
  }

  return <dialog ref={dialog} className="category-access-dialog department-dialog" aria-labelledby="department-management-title"
    onCancel={event => { event.preventDefault(); if (!pending) onClose(); }}>
    <div className="panel-heading">
      <h2 id="department-management-title">部门管理</h2>
      <button className="ghost-button" type="button" disabled={pending} onClick={onClose}>关闭</button>
    </div>
    <p className="muted-text department-dialog-intro">统一维护成员可选择的部门。有账号使用的部门需先调整归属，再删除。</p>
    <form className="department-add-form" onSubmit={event => void add(event)}>
      <label htmlFor="new-department-name">新增部门
        <input ref={nameInput} id="new-department-name" value={name} maxLength={40} required placeholder="输入部门名称，最多40字"
          disabled={pending || loading || !loaded} onChange={event => setName(event.target.value)} />
      </label>
      <button className="primary-button" disabled={pending || loading || !loaded || !name.trim()}>{pending && confirmDelete === null ? '正在添加…' : '添加部门'}</button>
    </form>
    {error && <div className="error-banner" role="alert">{error}
      <button type="button" className="ghost-button" disabled={pending || loading} onClick={() => { setError(''); void reload(); }}>重新加载</button>
    </div>}
    {notice && <p className="department-notice" role="status">{notice}</p>}
    <div className="department-list-heading"><h3>现有部门</h3><span>{items.length} 个部门</span></div>
    {loading ? <p className="department-empty" role="status">正在加载部门…</p> : !loaded ? null : items.length === 0 ? <div className="department-empty">
      <p>暂无部门</p><span>添加后即可在成员资料中选择。</span>
    </div> : <ul className="department-list" aria-label="部门列表">
      {items.map(item => <li key={item.id} className={'department-row' + (confirmDelete === item.id ? ' is-confirming' : '')}>
        <div className="department-row-label"><strong>{item.name}</strong><span>{item.memberCount} 个账号使用</span></div>
        {confirmDelete === item.id ? <div className="department-delete-confirm">
          <span>确认删除此部门？</span>
          <div><button type="button" className="ghost-button" disabled={pending} onClick={() => setConfirmDelete(null)}>取消</button>
            <button type="button" className="ghost-button department-delete" disabled={pending} onClick={() => void remove(item)}>{pending ? '正在删除…' : '确认删除'}</button></div>
        </div> : <button type="button" className="ghost-button department-delete" disabled={pending || item.memberCount > 0}
          title={item.memberCount > 0 ? '请先调整使用此部门的账号归属' : undefined} onClick={() => setConfirmDelete(item.id)}>删除</button>}
      </li>)}
    </ul>}
  </dialog>;
}
