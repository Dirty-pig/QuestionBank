import {CategoryAccessDialog} from '../components/CategoryAccessDialog';
import type {CategoryAccess} from '../types';
import {fetchMemberStages} from '../examAudience';
import type {MemberStage} from '../examAudience';
import { DepartmentSelect } from '../components/DepartmentSelect';
import { DepartmentManagementDialog } from '../components/DepartmentManagementDialog';
import { MemberDepartmentDialog } from '../components/MemberDepartmentDialog';
import { MemberRoleButton } from '../components/MemberRoleButton';
import { useAuth } from '../App';
import { isSuperAdmin } from '../permissions';
import { FormEvent, useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { createAdminUser, disableAdminUser, enableAdminUser, fetchAdminUsers, fetchDepartments } from '../api';
import type { AdminListPayload, AdminUserItem } from '../types';

function formatDate(value?: string) {
  if (!value) {
    return '-';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
}

function isWordLike(value: string) {
  return /^[A-Za-z0-9_]+$/.test(value);
}

const defaultMemberQuery = { search: '', group: '', page: 1 };

export function AdminUsersPage() {
  const canChangeRole = isSuperAdmin(useAuth().user);
  const [stages,setStages]=useState<MemberStage[]>([]);
  const [memberStages,setMemberStages]=useState<Record<number,number>>({});
  useEffect(()=>{fetchMemberStages().then(result=>{setStages(result.stages);setMemberStages(Object.fromEntries(result.assignments.map(value=>[value.userId,value.stageId])));}).catch(reason=>setError(reason instanceof Error?reason.message:'阶段加载失败'));},[]);
  const location = useLocation();
  const navigate = useNavigate();
  const mode = location.pathname === '/admin/add-user' ? 'add' : 'list';
  const [payload, setPayload] = useState<AdminListPayload<AdminUserItem> | null>(null);
  const [permissions,setPermissions]=useState<Record<number,CategoryAccess>>({});
  const [editing,setEditing]=useState<AdminUserItem|null>(null);
  const [managingDepartments, setManagingDepartments] = useState(false);
  const [departmentMember, setDepartmentMember] = useState<AdminUserItem | null>(null);
  const [departmentRevision, setDepartmentRevision] = useState(0);
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [department, setDepartment] = useState('');
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [saving, setSaving] = useState(false);
  const [keyword, setKeyword] = useState('');
  const [query, setQuery] = useState(defaultMemberQuery);
  const [groups, setGroups] = useState<string[]>([]);
  const [groupLoadFailed, setGroupLoadFailed] = useState(false);
  const [loading, setLoading] = useState(true);

  const refreshUsers = () => setQuery(previous => ({ ...previous }));

  useEffect(() => {
    if (mode !== 'list') return;
    const controller = new AbortController();
    setLoading(true);
    setPayload(null);
    fetchAdminUsers(3, query.page, {
      search: query.search,
      department: query.group.startsWith('group:') ? query.group.slice('group:'.length) : undefined,
      unassigned: query.group === 'unassigned',
    }, controller.signal).then(result => {
      if (controller.signal.aborted) return;
      setPayload(result);
      setPermissions(result.categoryAccess);
    }).catch(requestError => {
      if (!controller.signal.aborted) setError(requestError instanceof Error ? requestError.message : '成员列表加载失败');
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false);
    });
    return () => controller.abort();
  }, [mode, query]);

  useEffect(() => {
    if (mode !== 'list') return;
    const controller = new AbortController();
    setGroupLoadFailed(false);
    fetchDepartments(controller.signal).then(result => {
      if (!controller.signal.aborted) setGroups(result.items.map(item => item.name));
    }).catch(() => {
      if (!controller.signal.aborted) setGroupLoadFailed(true);
    });
    return () => controller.abort();
  }, [mode, departmentRevision]);

  const searchMembers = (group: string) => {
    setError('');
    setMessage('');
    setQuery({ search: keyword.trim(), group, page: 1 });
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setError('');
    setMessage('');

    if (!username || username.length > 40 || !isWordLike(username)) {
      setError('用户名只能由 1 到 40 位字母、数字或下划线组成');
      return;
    }
    if (department.length > 40) {
      setError('部门小组不能超过40个字符');
      return;
    }
    if (!email || email.length > 40) {
      setError('邮箱不能为空，且长度不能超过 40 个字符');
      return;
    }
    if (!/^(([^<>()[\]\\.,;:\s@"]+(\.[^<>()[\]\\.,;:\s@"]+)*)|(".+"))@((\[[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}\])|(([a-zA-Z\-0-9]+\.)+[a-zA-Z]{2,}))$/.test(email)) {
      setError('邮箱格式无效');
      return;
    }
    if (!password.trim() || password.length > 40) {
      setError('密码须为1至40个字符，且不能全为空格');
      return;
    }

    setSaving(true);
    try {
      const response = await createAdminUser({
        username,
        email,
        password,
        department,
      });
      if (response.result === 'success') {
        setMessage('成员已创建');
        setUsername('');
        setEmail('');
        setPassword('');
        setDepartment('');
        setKeyword('');
        setQuery(defaultMemberQuery);
        navigate('/admin/user-list');
      } else {
        setError(response.messageInfo || response.result || '创建失败');
      }
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '创建失败');
    } finally {
      setSaving(false);
    }
  };

  const handleDisable = async (userId: number) => {
    if (!window.confirm('确定要禁用该用户吗？')) {
      return;
    }
    setError('');
    await disableAdminUser(userId);
    refreshUsers();
  };

  const handleEnable = async (userId: number) => {
    setError('');
    await enableAdminUser(userId);
    refreshUsers();
  };

  return (
    <div className="page-stack">
      <section className="panel">
        <div className="panel-heading">
          <h2>成员管理</h2>
          <button type="button" className="ghost-button" onClick={() => setManagingDepartments(true)}>部门管理</button>
        </div>
        <nav className="admin-section-tabs" aria-label="成员管理功能">
          <Link to="/admin/user-list" className={mode === 'list' ? 'is-active' : undefined} aria-current={mode === 'list' ? 'page' : undefined}>成员列表</Link>
          <Link to="/admin/add-user" className={mode === 'add' ? 'is-active' : undefined} aria-current={mode === 'add' ? 'page' : undefined}>添加成员</Link>
        </nav>
      </section>

      {mode !== 'list' ? (
        <section className="panel">
          <div className="panel-heading">
            <h2>添加成员</h2>
            <span>新成员默认无题库权限，创建后在成员列表配置</span>
          </div>
          <form className="filter-grid" onSubmit={handleSubmit}>
            <label>
              用户名
              <input value={username} onChange={(event) => setUsername(event.target.value)} />
            </label>
            <label>
              邮箱
              <input value={email} onChange={(event) => setEmail(event.target.value)} />
            </label>
            <label>
              密码
              <input value={password} onChange={(event) => setPassword(event.target.value)} />
            </label>
            <label>
              部门小组
              <DepartmentSelect key={departmentRevision} value={department} onChange={setDepartment} />
            </label>
            <button className="primary-button" type="submit" disabled={saving}>
              {saving ? '提交中...' : '确认添加'}
            </button>
          </form>
        </section>
      ) : null}

      {mode !== 'add' ? (
        <section className="panel">
          <div className="panel-heading">
            <h2>成员列表</h2>
            {payload && <span>{payload.page.totalRecord} 名成员</span>}
          </div>
          <form className="filter-grid" style={{ alignItems: 'end', marginBottom: 16 }} role="search" onSubmit={event => {
            event.preventDefault();
            searchMembers(query.group);
          }}>
            <label>搜索人员
              <input type="search" placeholder="姓名、账号或邮箱" value={keyword} maxLength={100}
                onChange={event => setKeyword(event.target.value)} />
            </label>
            <label>部门小组
              <select value={query.group} onChange={event => searchMembers(event.target.value)}>
                <option value="">全部组别</option>
                <option value="unassigned">未分组</option>
                {groups.map(group => <option key={group} value={`group:${group}`}>{group}</option>)}
              </select>
              {groupLoadFailed && <small role="status">组别加载失败，刷新页面可重试</small>}
            </label>
            <div className="secondary-actions">
              <button className="primary-button" type="submit">搜索</button>
              <button className="ghost-button" type="button" onClick={() => {
                setKeyword('');
                setError('');
                setMessage('');
                setQuery({ ...defaultMemberQuery });
              }}>重置</button>
            </div>
          </form>
          <div className="table-shell">
            <table className="data-table">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>成员</th>
                  <th>邮箱</th>
                  <th>部门</th>
                  <th>题库权限</th>
                  <th>成员阶段（按注册时间）</th>
                  <th>注册时间</th>
                  <th>状态</th>
                  <th>操作</th>
                </tr>
              </thead>
              <tbody>
                {loading && <tr><td colSpan={9} role="status">正在加载成员…</td></tr>}
                {payload?.items.length === 0 && <tr><td colSpan={9}>没有符合条件的成员</td></tr>}
                {payload?.items.map((item) => (
                  <tr key={item.id}>
                    <td>{item.id}</td>
                    <td>
                      {item.truename?.trim() || item.username}
                      {item.truename?.trim() && item.truename.trim() !== item.username &&
                        <small className="member-account">{item.username}</small>}
                    </td>
                    <td>{item.email || '-'}</td>
                    <td>{item.department || '-'}</td>
                    <td>{permissions[item.id]?.mode==='ALL'?'全部分类（含后续新增）':permissions[item.id]?.fields.map(f=>f.fieldName).join('、')||'暂无题库权限'}</td>
                    <td>{stages.find(stage=>stage.id===memberStages[item.id])?.name || '读取中'}</td>
                    <td>{formatDate(item.create_date)}</td>
                    <td>{item.enabled === '1' ? '启用' : '注销'}</td>
                    <td><div className="member-list-actions">
                      <Link className="ghost-button" to={`/admin/users/${item.id}/exam-history`}>考试报告</Link>
                      <button className="ghost-button" type="button" onClick={()=>setEditing(item)}>设置题库权限</button>
                      <button className="ghost-button" type="button" onClick={() => setDepartmentMember(item)}>修改部门</button>
                      {canChangeRole && <MemberRoleButton member={item} roleId={1} onError={setError}
                        onChanged={async () => {
                          setMessage('已升为业务管理员，请在管理员列表查看');
                          refreshUsers();
                        }} />}
                      {item.enabled === '1' ? (
                        <button className="ghost-button" type="button" onClick={() => void handleDisable(item.id)}>
                          禁用
                        </button>
                      ) : (
                        <button className="ghost-button" type="button" onClick={() => void handleEnable(item.id)}>
                          启用
                        </button>
                      )}
                    </div></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {payload ? (
            <div className="pagination-bar">
              <button
                className="ghost-button"
                disabled={payload.page.pageNo <= 1}
                type="button"
                onClick={() => setQuery(previous => ({ ...previous, page: payload.page.pageNo - 1 }))}
              >
                上一页
              </button>
              <span>
                第 {payload.page.pageNo} / {payload.page.totalPage} 页
              </span>
              <button
                className="ghost-button"
                disabled={payload.page.pageNo >= payload.page.totalPage}
                type="button"
                onClick={() => setQuery(previous => ({ ...previous, page: payload.page.pageNo + 1 }))}
              >
                下一页
              </button>
            </div>
          ) : null}
        </section>
      ) : null}

      {editing?<CategoryAccessDialog userId={editing.id} name={editing.truename||editing.username} onClose={()=>setEditing(null)} onSaved={()=>{setEditing(null);setMessage('题库权限已保存，成员下次请求立即生效');refreshUsers();}}/>:null}
      {managingDepartments && <DepartmentManagementDialog onClose={() => setManagingDepartments(false)} onChanged={deletedName => {
        setDepartmentRevision(value => value + 1);
        if (deletedName) {
          setDepartment(value => value === deletedName ? '' : value);
          setQuery(previous => previous.group === `group:${deletedName}`
            ? { ...previous, group: '', page: 1 } : { ...previous });
        }
      }} />}
      {departmentMember && <MemberDepartmentDialog user={departmentMember} onClose={() => setDepartmentMember(null)} onSaved={() => {
        setDepartmentMember(null); setMessage('成员部门已保存'); setError('');
        refreshUsers();
      }} />}
      {error ? <div className="error-banner">{error}</div> : null}
      {message ? <div className="status-note">{message}</div> : null}
    </div>
  );
}
