import type { AdminUserItem } from '../types';

export const accountColumnCount = 4;

export function AccountTableHeadings() {
  return <>
    <th scope="col">姓名</th>
    <th scope="col">公司邮箱</th>
    <th scope="col">部门小组</th>
    <th scope="col">状态</th>
  </>;
}

export function AccountTableCells({ account }: { account: AdminUserItem }) {
  const name = account.truename?.trim();
  const email = account.email?.trim();
  const username = account.username?.trim();
  const legacyUsername = username && username !== email && username !== name ? username : '';
  return <>
    <td className="account-identity">
      {name || legacyUsername || '—'}
      {name && legacyUsername && <small className="member-account">{legacyUsername}</small>}
    </td>
    <td className="account-identity">{email || '—'}</td>
    <td>{account.department?.trim() || '未分组'}</td>
    <td>{account.enabled === '1' ? '启用' : '禁用'}</td>
  </>;
}
