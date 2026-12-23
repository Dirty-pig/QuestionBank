import { useEffect, useRef, useState } from 'react';
import { fetchDepartments, updateMemberDepartment } from '../api';
import type { AdminUserItem, DepartmentItem } from '../types';

export function MemberDepartmentDialog({ user, onClose, onSaved }: {
  user: AdminUserItem;
  onClose(): void;
  onSaved(department: string): void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [items, setItems] = useState<DepartmentItem[]>([]);
  const [department, setDepartment] = useState(user.department || '');
  const [loading, setLoading] = useState(true);
  const [loaded, setLoaded] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [loadKey, setLoadKey] = useState(0);
  const valid = !department || items.some(item => item.name === department);

  useEffect(() => {
    if (dialog.current && !dialog.current.open) dialog.current.showModal();
    const controller = new AbortController();
    setLoading(true); setLoaded(false);
    fetchDepartments(controller.signal).then(value => { if (!controller.signal.aborted) { setItems(value.items); setLoaded(true); } })
      .catch(reason => { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '部门加载失败'); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [loadKey]);

  async function save() {
    if (loading || saving || !loaded || !valid) return;
    setSaving(true); setError('');
    try {
      const result = await updateMemberDepartment(user.id, department);
      if (result.result !== 'success') throw new Error(result.messageInfo || '保存部门失败');
      onSaved(department);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '保存部门失败');
    } finally { setSaving(false); }
  }

  return <dialog ref={dialog} className="category-access-dialog department-dialog department-member-dialog" aria-labelledby="member-department-title"
    onCancel={event => { event.preventDefault(); if (!saving) onClose(); }}>
    <div className="panel-heading"><h2 id="member-department-title">修改成员部门</h2>
      <button type="button" className="ghost-button" disabled={saving} onClick={onClose}>关闭</button>
    </div>
    <div className="department-member-card"><strong>{user.truename?.trim() || user.username}</strong><span>{user.email || user.username}</span></div>
    {error && <div className="error-banner" role="alert">{error}
      <button type="button" className="ghost-button" disabled={saving || loading} onClick={() => { setError(''); setLoadKey(value => value + 1); }}>重新加载部门</button>
    </div>}
    {loading ? <p className="department-empty" role="status">正在加载部门…</p> : !loaded ? null : <>
      <label className="department-member-field">所属部门
        <select value={department} disabled={saving} onChange={event => setDepartment(event.target.value)}>
          <option value="">未分配部门</option>
          {!valid && <option value={department} disabled>{department}（已不可用）</option>}
          {items.map(item => <option key={item.id} value={item.name}>{item.name}</option>)}
        </select>
      </label>
      {!valid && <p className="muted-text">所选部门已不可用，请重新选择。</p>}
      {items.length === 0 && <p className="muted-text">暂无可选部门，可先在“部门管理”中添加。</p>}
    </>}
    <div className="secondary-actions"><button type="button" className="ghost-button" disabled={saving} onClick={onClose}>取消</button>
      <button type="button" className="primary-button" disabled={loading || saving || !loaded || !valid || department === (user.department || '')}
        onClick={() => void save()}>{saving ? '正在保存…' : '保存修改'}</button>
    </div>
  </dialog>;
}
