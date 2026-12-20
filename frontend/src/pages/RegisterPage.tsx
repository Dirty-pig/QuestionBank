import { FormEvent, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { registerUser } from '../api';
import { AuthLayout } from '../components/AuthLayout';
import { PasswordInput } from '../components/PasswordInput';

export function RegisterPage() {
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [truename, setTruename] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [accountType, setAccountType] = useState<'member' | 'admin'>('member');
  const [registrationCode, setRegistrationCode] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const normalizedEmail = email.trim().toLowerCase();
    if (!/^[a-z0-9._%+\-]+@seavo\.com$/.test(normalizedEmail)) {
      setError('请使用 @seavo.com 公司邮箱');
      return;
    }
    if (password !== confirmPassword) {
      setError('两次输入的密码不一致，请重新确认');
      return;
    }
    if (accountType === 'admin' && !registrationCode) {
      setError('请输入管理员注册码');
      return;
    }
    setSubmitting(true);
    setError('');
    try {
      const response = await registerUser({ email: normalizedEmail, password, truename: truename.trim(),
        accountType, ...(accountType === 'admin' ? { registrationCode } : {}) });
      if (response.result !== 'success') throw new Error(response.messageInfo || '注册失败');
      navigate('/login', { replace: true, state: { registered: true } });
    } catch (submitError) {
      setError(submitError instanceof Error ? submitError.message : '注册失败');
    } finally { setSubmitting(false); }
  };
  return (
    <AuthLayout title="注册题库账号">
      <form className="auth-form" aria-labelledby="auth-title" onSubmit={handleSubmit}>
        <fieldset className="auth-role-field">
          <legend>注册身份</legend>
          <div className="auth-role-options">
            {(['member', 'admin'] as const).map((role) => (
              <label className="auth-role-option" key={role}>
                <input type="radio" name="accountType" value={role} checked={accountType === role} onChange={() => {
                  setAccountType(role);
                  setRegistrationCode('');
                  setError('');
                }} />
                <span>{role === 'member' ? '普通成员' : '业务管理员'}</span>
              </label>
            ))}
          </div>
        </fieldset>
        {accountType === 'admin' ? <label>管理员注册码
          <input type="password" autoComplete="off" required maxLength={128}
            placeholder="请向管理员获取注册码" value={registrationCode}
            onChange={(event) => setRegistrationCode(event.target.value)} />
        </label> : null}
        <label>公司邮箱
          <input type="email" autoComplete="email" required maxLength={40}
            placeholder="name@seavo.com" value={email} onChange={(event) => setEmail(event.target.value)} />
        </label>
        <label>姓名
          <input autoComplete="name" required maxLength={40} placeholder="请输入真实姓名"
            value={truename} onChange={(event) => setTruename(event.target.value)} />
        </label>
        <PasswordInput label="密码" name="password" autoComplete="new-password" required minLength={1} maxLength={40}
          placeholder="输入密码" value={password} onChange={(event) => setPassword(event.target.value)} />
        <PasswordInput label="确认密码" name="confirmPassword" autoComplete="new-password" required minLength={1} maxLength={40}
          placeholder="请再次输入密码" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} />
        {error ? <div className="error-banner" role="alert">{error}</div> : null}
        <button className="primary-button auth-submit" type="submit" disabled={submitting}>
          {submitting ? '注册中...' : accountType === 'admin' ? '注册管理员账号' : '注册账号'}
        </button>
        <p className="auth-switch">已有账号？<Link to="/login">返回登录</Link></p>
      </form>
    </AuthLayout>
  );
}
