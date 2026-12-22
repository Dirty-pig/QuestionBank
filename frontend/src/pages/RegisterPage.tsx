import { FormEvent, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { registerUser } from '../api';
import { AuthLayout } from '../components/AuthLayout';
import { AccountFields, accountFieldsError, emptyAccountFields } from '../components/AccountFields';

export function RegisterPage() {
  const navigate = useNavigate();
  const [account, setAccount] = useState(emptyAccountFields);
  const [accountType, setAccountType] = useState<'member' | 'admin'>('member');
  const [registrationCode, setRegistrationCode] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const validationError = accountFieldsError(account);
    if (validationError) {
      setError(validationError);
      return;
    }
    if (accountType === 'admin' && !registrationCode) {
      setError('请输入管理员注册码');
      return;
    }
    setSubmitting(true);
    setError('');
    try {
      const response = await registerUser({ email: account.email.trim().toLowerCase(),
        password: account.password, truename: account.truename.trim(),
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
        <AccountFields value={account} onChange={setAccount} />
        {error ? <div className="error-banner" role="alert">{error}</div> : null}
        <button className="primary-button auth-submit" type="submit" disabled={submitting}>
          {submitting ? '注册中...' : accountType === 'admin' ? '注册管理员账号' : '注册账号'}
        </button>
        <p className="auth-switch">已有账号？<Link to="/login">返回登录</Link></p>
      </form>
    </AuthLayout>
  );
}
