import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { fetchAdminQuestionEdit } from '../api';
import type { AdminQuestionEditPayload } from '../types';
import { AdminQuestionCreatePage } from './AdminQuestionCreatePage';

export function AdminQuestionEditPage() {
  const { questionId } = useParams();
  const id = Number(questionId);
  const [current, setCurrent] = useState<AdminQuestionEditPayload | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    if (!Number.isSafeInteger(id) || id <= 0) return;
    const controller = new AbortController();
    setError('');
    setCurrent(null);
    fetchAdminQuestionEdit(id, controller.signal)
      .then((payload) => { if (!controller.signal.aborted) setCurrent(payload); })
      .catch((reason: unknown) => {
        if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '无法加载试题');
      });
    return () => controller.abort();
  }, [id]);

  const invalid = !Number.isSafeInteger(id) || id <= 0;
  if (error || invalid) {
    return <div className="page-stack">
      <p className="error-banner" role="alert">{error || '试题编号无效'}</p>
      <Link className="ghost-button" to="/admin/questions">返回试题列表</Link>
    </div>;
  }
  if (!current || current.questionId !== id) return <div className="page-state">正在加载试题…</div>;
  return <AdminQuestionCreatePage key={id} initial={current} />;
}
