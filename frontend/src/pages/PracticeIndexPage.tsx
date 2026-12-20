import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { fetchPracticeCategories } from '../api';
import type { QuestionImproveResult } from '../types';

function groupPractice(items: QuestionImproveResult[]) {
  const groups = new Map<string, Map<number, QuestionImproveResult>>();
  for (const item of items) {
    const types = groups.get(item.questionPointName) ?? new Map<number, QuestionImproveResult>();
    const typeId = item.questionTypeId === 2 ? 1 : item.questionTypeId;
    types.set(typeId, {
      ...item,
      questionTypeId: typeId,
      questionTypeName: typeId === 1 ? '选择题' : item.questionTypeName,
      amount: (types.get(typeId)?.amount ?? 0) + item.amount,
    });
    groups.set(item.questionPointName, types);
  }
  return [...groups];
}

export function PracticeIndexPage() {
  const [items, setItems] = useState<QuestionImproveResult[] | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    fetchPracticeCategories(controller.signal).then(setItems)
      .catch((reason) => {
        if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '题目加载失败');
      });
    return () => controller.abort();
  }, []);

  const groups = groupPractice(items ?? []);
  return <section className="panel page-stack">
    <div className="panel-heading"><h2>强化练习</h2><Link className="ghost-button" to="/home">返回工作台</Link></div>
    {error ? <div className="error-banner" role="alert">{error}</div> : !items ? <p>正在加载题目...</p> :
      groups.length === 0 ? <div className="status-note" role="status"><h3>当前没有可练习的题目，请查看个人中心的题库权限或联系管理员。</h3></div> :
      <div className="practice-grid">{groups.map(([name, types]) => <article className="practice-card" key={name}>
        <h3>{name}</h3>
        <ul>{[...types.values()].map((item) => <li key={item.questionTypeId}>
          <div><strong>{item.questionTypeName}</strong><span>共 {item.amount} 题</span></div>
          <Link className="primary-button"
            to={'/student/question-training?' + new URLSearchParams({ source: 'practice', pointName: name, typeId: String(item.questionTypeId) })}
            aria-label={`练习 ${name} 的${item.questionTypeName}`}>开始练习</Link>
        </li>)}</ul>
      </article>)}</div>}
  </section>;
}
