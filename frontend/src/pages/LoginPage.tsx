import { FormEvent, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { fetchMe, login } from '../api';
import { useAuth } from '../App';
import { AuthLayout } from '../components/AuthLayout';
import { PasswordInput } from '../components/PasswordInput';

export function LoginPage() {
  const navigate = useNavigate();
  const auth = useAuth();
  const location = useLocation();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const state = location.state as { from?: string; registered?: boolean; sessionMessage?: string } | null;

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSubmitting(true);
    setError('');
    try {
      await login(username, password);
      if (window.self !== window.top && !(await fetchMe()).authenticated) {
        setError('嵌入页面无法保持登录。请在 WebView 中直接打开题库的 /embed.html，或使用同站代理。');
        return;
      }
      await auth.refresh();
      const next = state?.from || '/home';
      navigate(next, { replace: true });
    } catch (submitError) {
      setError(submitError instanceof Error ? submitError.message : '登录失败');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AuthLayout title="研发部题库">
      <form className="auth-form" aria-labelledby="auth-title" onSubmit={handleSubmit}>
        <label>
          公司邮箱或姓名
          <input
            name="username"
            autoComplete="username"
            placeholder="输入公司邮箱或姓名"
            value={username}
            onChange={(event) => setUsername(event.target.value)}
          />
        </label>
        <PasswordInput
          label="密码"
          name="password"
          autoComplete="current-password"
          placeholder="输入密码"
          value={password}
          onChange={(event) => setPassword(event.target.value)}
        />
        {state?.registered ? <div className="status-note" role="status">注册成功，请使用公司邮箱或姓名登录。</div> : null}
        {state?.sessionMessage ? <div className="status-note" role="status">{state.sessionMessage}</div> : null}
        {error ? <div className="error-banner" role="alert">{error}</div> : null}
        <button className="primary-button auth-submit" type="submit" disabled={submitting}>
          {submitting ? '登录中...' : '登录系统'}
        </button>
        <p className="auth-switch">没有账号？<Link to="/user-register">注册账号</Link></p>
      </form>
    </AuthLayout>
  );
}
