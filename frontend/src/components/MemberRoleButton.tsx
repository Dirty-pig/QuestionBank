import { useState } from 'react';
import { changeMemberRole } from '../api';
import type { AdminUserItem } from '../types';

interface Props {
  member: AdminUserItem;
  roleId: 1 | 3;
  onChanged: () => Promise<void>;
  onError: (message: string) => void;
}

export function MemberRoleButton({ member, roleId, onChanged, onError }: Props) {
  const [pending, setPending] = useState(false);
  const role = roleId === 1 ? '业务管理员' : '普通成员';
  const label = roleId === 1 ? '升为管理员' : '降为普通成员';

  const change = async () => {
    const name = member.truename?.trim() || member.username;
    const access = roleId === 3 ? '降级后按该成员原有的题库授权使用。' : '业务管理员可管理全部题库。';
    if (!window.confirm(`将「${name}」设为${role}？${access}对方需要重新登录。`)) return;
    setPending(true);
    onError('');
    try {
      const result = await changeMemberRole(member.id, roleId);
      if (result.result !== 'success') throw new Error(result.messageInfo || '角色修改失败');
      await onChanged();
    } catch (error) {
      onError(error instanceof Error ? error.message : '角色修改失败');
    } finally {
      setPending(false);
    }
  };

  return <button className="ghost-button" type="button" disabled={pending} onClick={() => void change()}>
    {pending ? '保存中…' : label}
  </button>;
}
