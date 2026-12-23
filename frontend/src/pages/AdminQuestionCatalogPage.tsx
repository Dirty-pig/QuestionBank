import { FormEvent, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  createAdminAnswerStage, createAdminField, createAdminPoint, fetchQuestionCatalog, setQuestionCatalogState, updateQuestionCatalogMemo,
} from '../api';
import type { CatalogKind, QuestionCatalog } from '../questionCatalog';

const labels: Record<CatalogKind, string> = { fields: '一级分类', points: '二级分类', stages: '适用阶段' };

export function AdminQuestionCatalogPage() {
  const [params, setParams] = useSearchParams();
  const selected = params.get('tab');
  const tab = selected === 'points' || selected === 'stages' ? selected : 'fields';
  const [catalog, setCatalog] = useState<QuestionCatalog | null>(null);
  const [name, setName] = useState('');
  const [memo, setMemo] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [editingMemo, setEditingMemo] = useState<number | null>(null);
  const [memoDraft, setMemoDraft] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    fetchQuestionCatalog(controller.signal).then(setCatalog).catch(err => {
      if (!controller.signal.aborted) setError(err instanceof Error ? err.message : '加载题库目录失败');
    });
    return () => controller.abort();
  }, []);

  const fields = catalog?.fields ?? [];
  const rows = {
    fields: fields.map(item => ({ id: item.fieldId, name: item.fieldName, enabled: item.state,
      memo: item.memo, fixed: false, conflict: false })),
    points: (catalog?.sharedPoints ?? []).map(item => ({
      id: item.pointId, name: item.pointName, enabled: item.state === 1, memo: item.memo,
      fixed: false, conflict: item.stateConflict,
    })),
    stages: (catalog?.stages ?? []).map(item => ({ id: item.stageId, name: item.stageName,
      enabled: item.state === 1, memo: item.memo, fixed: item.systemStage, conflict: false })),
  };

  const change = async (action: () => ReturnType<typeof createAdminField>, description: string) => {
    setPending(true);
    setError('');
    setNotice('');
    try {
      const result = await action();
      if (result.result !== 'success') throw new Error(result.messageInfo || description + '失败');
      setCatalog(await fetchQuestionCatalog());
      setNotice(description + '成功');
      return true;
    } catch (err) {
      setError(err instanceof Error ? err.message : description + '失败');
      return false;
    } finally {
      setPending(false);
    }
  };

  const create = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const success = await change(() => {
      if (tab === 'fields') return createAdminField({ fieldName: name, memo });
      if (tab === 'points') return createAdminPoint({ pointName: name, memo });
      return createAdminAnswerStage({ stageName: name, memo });
    }, '新增' + labels[tab]);
    if (success) {
      setName('');
      setMemo('');
    }
  };

  return <div className="page-stack">
    <section className="panel">
      <div className="panel-heading">
        <h2>题库目录</h2>
        <Link className="ghost-button" to="/admin/questions">返回试题管理</Link>
      </div>
      <div className="q-import-actions" role="group" aria-label="目录类型">
        {(Object.keys(labels) as CatalogKind[]).map(kind => <button type="button" key={kind}
          className={tab === kind ? 'primary-button' : 'ghost-button'} disabled={pending}
          aria-pressed={tab === kind} onClick={() => {
            setParams({ tab: kind });
            setName('');
            setMemo('');
            setError('');
            setNotice('');
            setEditingMemo(null);
          }}>{labels[kind]}</button>)}
      </div>
      {tab === 'points' && <p>二级分类由所有一级题库共用，新增和启停会同步到各一级题库及新下载的 Excel 模板。</p>}
      {tab === 'stages' && <p>系统阶段用于发布试卷时的成员筛选，管理员新增的阶段用于试题归类。</p>}
      <form className="filter-grid" onSubmit={create}>
        <label>{labels[tab]}名称
          <input value={name} onChange={event => setName(event.target.value)} maxLength={50} required />
        </label>
        <label>说明（选填）
          <input value={memo} onChange={event => setMemo(event.target.value)} maxLength={100} />
        </label>
        <button className="primary-button" disabled={pending || !catalog || (tab === 'points' && fields.length === 0)}>
          新增{labels[tab]}
        </button>
      </form>
      {tab === 'points' && catalog && fields.length === 0 && <p role="status">请先添加一级分类。</p>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
    </section>

    <section className="panel" aria-label={labels[tab] + '列表'}>
      <div className="table-shell">
        <table className="data-table">
          <thead><tr>
            <th>编号</th><th>名称</th><th>说明</th><th>状态</th><th>操作</th>
          </tr></thead>
          <tbody>
            {rows[tab].map(row => <tr key={row.id}>
              <td>{row.id}</td><td>{row.name}</td>
              <td>{editingMemo === row.id ? <input aria-label={row.name + '说明'} value={memoDraft} maxLength={100}
                disabled={pending} onChange={event => setMemoDraft(event.target.value)} /> : row.memo || '-'}</td>
              <td>{row.conflict ? '状态待统一' : row.enabled ? '已启用' : '已停用'}</td>
              <td><div className="paper-row-actions">{row.conflict ? <>
                <button type="button" className="ghost-button" disabled={pending} onClick={() => void change(
                  () => setQuestionCatalogState(tab, row.id, true), '统一启用',
                )}>统一启用</button>
                <button type="button" className="ghost-button" disabled={pending} onClick={() => void change(
                  () => setQuestionCatalogState(tab, row.id, false), '统一停用',
                )}>统一停用</button>
              </> : row.fixed && row.enabled ? '系统阶段' : <button type="button" className="ghost-button"
                disabled={pending} onClick={() => void change(
                  () => setQuestionCatalogState(tab, row.id, !row.enabled), row.enabled ? '停用' : '启用',
                )}>{row.enabled ? '停用' : '启用'}</button>}
                {editingMemo === row.id ? <>
                  <button type="button" className="ghost-button" disabled={pending} onClick={() => {
                    void change(() => updateQuestionCatalogMemo(tab, row.id, memoDraft), '保存说明').then(success => {
                      if (success) setEditingMemo(null);
                    });
                  }}>保存说明</button>
                  <button type="button" className="ghost-button" disabled={pending}
                    onClick={() => setEditingMemo(null)}>取消</button>
                </> : <button type="button" className="ghost-button" disabled={pending} onClick={() => {
                  setMemoDraft(row.memo ?? '');
                  setEditingMemo(row.id);
                }}>编辑说明</button>}
              </div></td>
            </tr>)}
            {rows[tab].length === 0 && <tr>
              <td colSpan={5}>{catalog ? '暂无' + labels[tab] : '正在加载目录'}</td>
            </tr>}
          </tbody>
        </table>
      </div>
    </section>
  </div>;
}
