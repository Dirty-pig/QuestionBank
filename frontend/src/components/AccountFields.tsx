import type { ChangeEvent } from 'react';
import { PasswordInput } from './PasswordInput';

export const emptyAccountFields = { truename: '', email: '', password: '', confirmPassword: '' };
type AccountFieldValues = typeof emptyAccountFields;

export function accountFieldsError(value: AccountFieldValues) {
  if (!value.truename.trim() || /[@\p{Cc}]/u.test(value.truename.trim())) {
    return '请填写姓名，邮箱请填在公司邮箱栏';
  }
  const email = value.email.trim();
  if (email.length > 40 || !/^[a-z0-9._%+\-]+@seavo\.com$/i.test(email)) {
    return '请使用有效的 @seavo.com 公司邮箱（不超过40个字符）';
  }
  if (!value.password.trim() || value.password.length > 40) {
    return '密码须为1至40个字符，且不能全为空格';
  }
  if (value.password !== value.confirmPassword) {
    return '两次输入的密码不一致，请重新确认';
  }
  return '';
}

export function AccountFields({ value, onChange }: { value: AccountFieldValues; onChange: (value: AccountFieldValues) => void }) {
  const change = (key: keyof AccountFieldValues) => (event: ChangeEvent<HTMLInputElement>) => {
    onChange({ ...value, [key]: event.target.value });
  };
  return <>
    <label>公司邮箱
      <input name="email" type="email" autoComplete="email" required maxLength={40}
        placeholder="name@seavo.com" value={value.email} onChange={change('email')} />
    </label>
    <label>姓名
      <input name="truename" autoComplete="name" required placeholder="请输入真实姓名"
        value={value.truename} onChange={change('truename')} />
    </label>
    <PasswordInput label="密码" name="password" autoComplete="new-password" required maxLength={40}
      placeholder="输入密码" value={value.password} onChange={change('password')} />
    <PasswordInput label="确认密码" name="confirmPassword" autoComplete="new-password" required maxLength={40}
      placeholder="请再次输入密码" value={value.confirmPassword} onChange={change('confirmPassword')} />
  </>;
}
