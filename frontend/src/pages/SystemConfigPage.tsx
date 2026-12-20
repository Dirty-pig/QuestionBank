import { DepartmentSelect } from '../components/DepartmentSelect';
import { MemberRoleButton } from '../components/MemberRoleButton';
import { FormEvent, useEffect, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { createAdminAdmin, disableAdminUser, enableAdminUser, fetchAdminSystemConfig } from '../api';
import type { AdminSystemConfigPayload } from '../types';

export function SystemConfigPage() {
  const location = useLocation();
  const [payload, setPayload] = useState<AdminSystemConfigPayload | null>(null);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [email, setEmail] = useState('');
  const [truename, setTruename] = useState('');
  const [phone, setPhone] = useState('');
  const [department, setDepartment] = useState('');
  const mode = location.pathname === '/admin/add-admin'
    ? 'add-admin'
    : location.pathname === '/admin/sys-admin-list'
      ? 'admin-list'
      : 'backup';

  const load = async (page = 1) => {
    try {
      let data = await fetchAdminSystemConfig(page);
      if (page > 1 && data.admins.length === 0) data = await fetchAdminSystemConfig(page - 1);
      setPayload(data);
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '加载失败');
    }
  };

  useEffect(() => {
    void load();
  }, []);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setMessage('');
    setError('');
    try {
      const response = await createAdminAdmin({
        username,
        password,
        email,
        truename,
        phone,
        department,
        fieldId: 0,
      });
      if (response.result === 'success') {
        setMessage('管理员已创建');
        setUsername('');
        setPassword('');
        setEmail('');
        setTruename('');
        setPhone('');
        setDepartment('');
        await load();
      } else {
        setError(response.messageInfo || response.result || '创建失败');
      }
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '创建失败');
    }
  };

  const handleDisable = async (userId: number) => {
    await disableAdminUser(userId);
    await load();
  };

  const handleEnable = async (userId: number) => {
    await enableAdminUser(userId);
    await load();
  };

  return (
    <div className="page-stack">
      <section className="panel">
        <div className="panel-heading">
          <h2>超级管理员管理</h2>
        </div>
        <nav className="admin-section-tabs" aria-label="超级管理员功能">
          <Link to="/admin/sys-admin-list" className={mode === 'admin-list' ? 'is-active' : undefined} aria-current={mode === 'admin-list' ? 'page' : undefined}>管理员列表</Link>
          <Link to="/admin/add-admin" className={mode === 'add-admin' ? 'is-active' : undefined} aria-current={mode === 'add-admin' ? 'page' : undefined}>添加管理员</Link>
          <Link to="/admin/sys-backup" className={mode === 'backup' ? 'is-active' : undefined} aria-current={mode === 'backup' ? 'page' : undefined}>数据备份</Link>
        </nav>
      </section>

      {mode === 'backup' ? <section className="panel"><div className="panel-heading"><h2>数据备份</h2></div><p>{payload?.backupMessage || '暂不支持在页面发起备份，如需备份请联系系统维护人员。'}</p></section> : null}

      {mode === 'add-admin' ? (
        <section className="panel">
          <div className="panel-heading">
            <h2>添加管理员</h2>
            <span>填写账号信息，创建业务管理员</span>
          </div>
          <form className="filter-grid" onSubmit={handleSubmit}>
            <label>
              用户名
              <input value={username} onChange={(event) => setUsername(event.target.value)} />
            </label>
            <label>
              密码
              <input value={password} onChange={(event) => setPassword(event.target.value)} />
            </label>
            <label>
              邮箱
              <input value={email} onChange={(event) => setEmail(event.target.value)} />
            </label>
            <label>
              姓名
              <input value={truename} onChange={(event) => setTruename(event.target.value)} />
            </label>
            <label>
              手机
              <input value={phone} onChange={(event) => setPhone(event.target.value)} />
            </label>
            <label>
              部门小组
              <DepartmentSelect value={department} onChange={setDepartment} />
            </label>
            <button className="primary-button" type="submit">
              新增管理员
            </button>
          </form>
          {message ? <div className="status-note" style={{ marginTop: 12 }}>{message}</div> : null}
          {error ? <div className="error-banner" style={{ marginTop: 12 }}>{error}</div> : null}
        </section>
      ) : null}

      {mode === 'admin-list' ? (
        <section className="panel">
          <div className="panel-heading">
            <h2>管理员列表</h2>
            <span>{payload?.adminCount || 0} 项</span>
          </div>
          <div className="table-shell">
            <table className="data-table">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>账号</th>
                  <th>姓名</th>
                  <th>邮箱</th>
                  <th>状态</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {payload?.admins.map((item) => (
                  <tr key={item.id}>
                    <td>{item.id}</td>
                    <td>{item.username}</td>
                    <td>{item.truename || '-'}</td>
                    <td>{item.email || '-'}</td>
                    <td>{item.enabled === '1' ? '启用' : '禁用'}</td>
                    <td>{item.username === 'admin' ? <span>超级管理员（受保护）</span> : <>
                      <MemberRoleButton member={item} roleId={3} onError={setError} onChanged={async () => {
                        setMessage('已降为普通成员，请在成员列表查看');
                        await load(payload.page.pageNo);
                      }} />
                      <button className="ghost-button" type="button" onClick={() => void handleDisable(item.id)}>
                        禁用
                      </button>
                      <button className="ghost-button" type="button" onClick={() => void handleEnable(item.id)}>
                        启用
                      </button>
                    </>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {payload && payload.page.totalPage > 1 && (
            <div className="pagination-bar">
              <button className="ghost-button" type="button" disabled={payload.page.pageNo <= 1}
                onClick={() => void load(payload.page.pageNo - 1)}>上一页</button>
              <span>第 {payload.page.pageNo} / {payload.page.totalPage} 页</span>
              <button className="ghost-button" type="button" disabled={payload.page.pageNo >= payload.page.totalPage}
                onClick={() => void load(payload.page.pageNo + 1)}>下一页</button>
            </div>
          )}
          {message && <div className="status-note" role="status">{message}</div>}
          {error && <div className="error-banner" role="alert">{error}</div>}
        </section>
      ) : null}
    </div>
  );
}
