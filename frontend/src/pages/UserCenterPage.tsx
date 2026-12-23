import { lazy, Suspense, useEffect, useState } from 'react';
import { fetchUserCenter } from '../api';
import { Link } from 'react-router-dom';
import { displayAccount } from '../identity';
import type { UserCenterPayload } from '../types';

const PracticeOverview = lazy(() => import('../components/PracticeOverview'));

export function UserCenterPage() {
  const [payload, setPayload] = useState<UserCenterPayload | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    void fetchUserCenter()
      .then(setPayload)
      .catch((requestError) => {
        setError(requestError instanceof Error ? requestError.message : '加载失败');
      });
  }, []);

  if (error) {
    return <div className="error-banner">{error}</div>;
  }
  if (!payload) {
    return <div className="page-state">正在加载成员信息...</div>;
  }

  return (
    <div className="page-stack">
      <section className="panel">
        <div className="panel-heading">
          <h2>成员中心</h2>
          <Link className="ghost-button" to="/student/setting">完善个人资料</Link>
        </div>
        <div className="profile-grid">
          <div className="profile-card">
            <span>账号</span>
            <strong>{displayAccount(payload.username)}</strong>
          </div>
          <div className="profile-card">
            <span>姓名</span>
            <strong>{payload.trueName?.trim() || '未填写'}</strong>
          </div>
          <div className="profile-card">
            <span>邮箱</span>
            <strong>{payload.email || '-'}</strong>
          </div>
          <div className="profile-card">
            <span>题库权限</span>
            <strong>{payload.field || '暂无题库权限'}</strong>
          </div>
        </div>
      </section>
      <Suspense fallback={<div className="page-state">正在加载练习统计…</div>}>
        <PracticeOverview practice={payload.practice} />
      </Suspense>
    </div>
  );
}
