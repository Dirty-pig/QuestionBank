import { DepartmentSelect } from '../components/DepartmentSelect';
import { displayAccount } from '../identity';
import { FormEvent, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { fetchStudentSetting, updateStudentSetting } from '../api';
import type { UserProfile } from '../types';

export function StudentSettingPage() {
  const [loadKey, setLoadKey] = useState(0);
  const [user, setUser] = useState<UserProfile | null>(null);
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [truename, setTruename] = useState('');
  const [department, setDepartment] = useState('');
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    setError('');
    void fetchStudentSetting()
      .then((payload) => {
        setUser(payload.user);
        setEmail(payload.user?.email || '');
        setPhone(payload.user?.phone || '');
        setTruename(payload.user?.truename || '');
        setDepartment(payload.user?.department || '');
      })
      .catch((requestError) => {
        setError(requestError instanceof Error ? requestError.message : '加载失败');
      });
  }, [loadKey]);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setError('');
    setMessage('');
    try {
      const response = await updateStudentSetting({
        id: user?.id,
        username: user?.username,
        email,
        phone,
        truename,
        department,
      });
      if (response.result === 'success') {
        setMessage('资料已更新');
      } else {
        setError(response.messageInfo || response.result || '更新失败');
      }
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '更新失败');
    } finally {
      setSaving(false);
    }
  };

  if (!user) {
    if (error) return <section className="panel"><div className="error-banner" role="alert">{error}</div><button className="ghost-button" onClick={() => setLoadKey(value => value + 1)}>重新加载</button></section>;
    return <div className="page-state">正在加载个人设置...</div>;
  }

  return (
    <div className="page-stack">
      <section className="panel">
        <div className="panel-heading">
          <h2>个人设置</h2>
          <span>维护个人资料与联系方式</span>
        </div>
        <div className="secondary-actions" style={{ marginBottom: 16 }}>
          <Link className="ghost-button" to="/student/change-password">
            修改密码
          </Link>
        </div>
        <form className="filter-grid" onSubmit={handleSubmit}>
          <label>
            账号
            <input value={displayAccount(user.username)} disabled />
          </label>
          <label>
            邮箱
            <input value={email} onChange={(event) => setEmail(event.target.value)} />
          </label>
          <label>
            手机
            <input value={phone} onChange={(event) => setPhone(event.target.value)} />
          </label>
          <label>
            姓名
            <input value={truename} onChange={(event) => setTruename(event.target.value)} />
          </label>
          <label>
            部门小组
            <DepartmentSelect value={department} onChange={setDepartment} />
          </label>
          <label>
            题库权限
            <input value={user.fieldName || '暂无题库权限'} disabled />
          </label>
          <button className="primary-button" type="submit" disabled={saving}>
            {saving ? '保存中...' : '保存修改'}
          </button>
        </form>
        {error ? <div className="error-banner" role="alert" style={{ marginTop: 12 }}>{error}</div> : null}
        {message ? <div className="status-note" role="status" style={{ marginTop: 12 }}>{message}</div> : null}
      </section>
    </div>
  );
}
