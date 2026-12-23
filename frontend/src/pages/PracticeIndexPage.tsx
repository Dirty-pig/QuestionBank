import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { fetchPracticeCatalog } from '../api';
import type { PracticeCatalog, QuestionImproveResult } from '../types';
import '../practice.css';

const icons = {
  library: <path d="M5 5v14M9 5v14m4-12 5 12m2-13v13" />,
  stage: <path d="M4 7h4m4 0h8M4 17h8m4 0h4M8 4v6m8 4v6" />,
  chevron: <path d="m6 9 6 6 6-6" />,
  choice: <path d="m3 7 2 2 3-4m2 2h11M3 14l2 2 3-4m2 2h11m-11 6h11" />,
  fill: <path d="M9 6H4v12h5m6-12h5v12h-5M12 4v16m-2-16h4m-4 16h4" />,
  written: <path d="M12 5H5v14h14v-7M10 14l2.5-.5L21 5l-2-2-8.5 8.5L10 14Z" />,
};

function PracticeIcon({ name }: { name: keyof typeof icons }) {
  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7"
    strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{icons[name]}</svg>;
}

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

type FilterOption = { id: number; name: string };

function PracticeFilter({ label, placeholder, icon, value, options, onChange }: {
  label: string;
  placeholder: string;
  icon: 'library' | 'stage';
  value: string;
  options: FilterOption[];
  onChange: (value: string) => void;
}) {
  const selected = options.find(option => String(option.id) === value);
  return <label className={selected ? 'practice-filter is-filtered' : 'practice-filter'}>
    <PracticeIcon name={icon} />
    <span className="practice-filter-label">{label}</span>
    <strong className="practice-filter-value" aria-hidden="true">{selected?.name ?? placeholder}</strong>
    <span className="practice-filter-chevron"><PracticeIcon name="chevron" /></span>
    <select aria-label={label} value={selected ? value : ''} onChange={event => onChange(event.target.value)}>
      <option value="">{placeholder}</option>
      {options.map(option => <option key={option.id} value={option.id}>{option.name}</option>)}
    </select>
  </label>;
}

export function PracticeIndexPage() {
  const [search, setSearch] = useSearchParams();
  const fieldId = search.get('fieldId') || '';
  const stageId = search.get('stageId') || '';
  const filters = new URLSearchParams();
  if (fieldId) filters.set('fieldId', fieldId);
  if (stageId) filters.set('stageId', stageId);
  const key = filters.toString();
  const [result, setResult] = useState<{ key: string; data: PracticeCatalog } | null>(null);
  const [failure, setFailure] = useState<{ key: string; message: string } | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setFailure(null);
    fetchPracticeCatalog(key, controller.signal)
      .then(data => {
        if (!controller.signal.aborted) setResult({ key, data });
      })
      .catch(reason => {
        if (!controller.signal.aborted)
          setFailure({ key, message: reason instanceof Error ? reason.message : '题目加载失败' });
      });
    return () => controller.abort();
  }, [key]);

  function changeFilter(name: 'fieldId' | 'stageId', value: string) {
    const next = new URLSearchParams(search);
    if (value) next.set(name, value);
    else next.delete(name);
    setSearch(next);
  }

  const current = result?.key === key ? result.data : null;
  const error = failure?.key === key ? failure.message : '';
  const groups = groupPractice(current?.items ?? []);
  const bankOptions = result?.data.banks.map(bank => ({ id: bank.fieldId, name: bank.fieldName })) ?? [];
  const stageOptions = result?.data.stages.map(stage => ({ id: stage.stageId, name: stage.stageName })) ?? [];

  return <section className="panel practice-catalog">
    <header className="practice-catalog-heading">
      <div className="practice-catalog-title">
        <h2>强化练习</h2>
        <span className="practice-catalog-summary" aria-live="polite">
          {current && key ? `${groups.length} 个分类有题` : null}
        </span>
      </div>
      <div className="practice-catalog-filters" role="group" aria-label="练习筛选">
        <PracticeFilter label="题库" placeholder="全部题库" icon="library"
          value={fieldId} options={bankOptions} onChange={value => changeFilter('fieldId', value)} />
        <PracticeFilter label="入职阶段" placeholder="全部阶段" icon="stage"
          value={stageId} options={stageOptions} onChange={value => changeFilter('stageId', value)} />
      </div>
    </header>

    {error ? <div className="error-banner" role="alert">
      {error}
      {key && <Link className="practice-clear-filter" to="/student/practice">清除筛选</Link>}
    </div> : !current ? <p className="practice-catalog-state" role="status">正在加载题目…</p> :
      !groups.length ? <div className="practice-catalog-state" role="status">
        {key ? <>当前筛选下暂无可练习题目。<Link className="practice-clear-filter" to="/student/practice">清除筛选</Link></>
          : '当前没有可练习的题目，请查看个人中心的题库权限或联系管理员。'}
      </div> : <div className="practice-category-grid">
        {groups.map(([name, types]) => <article className="practice-category-tile" key={name}>
          <header>
            <h3>{name}</h3>
            <span className="practice-quantity">共 {[...types.values()].reduce((sum, type) => sum + type.amount, 0)} 题</span>
          </header>
          <div className="practice-category-types" role="group" aria-label={`${name}的题型`}>
            {[...types.values()].map(item => {
              const params = new URLSearchParams(filters);
              params.set('source', 'practice');
              params.set('pointName', name);
              params.set('typeId', String(item.questionTypeId));
              return <Link className="practice-type-link" key={item.questionTypeId}
                to={'/student/question-training?' + params}
                aria-label={`练习${name}的${item.questionTypeName}，共 ${item.amount} 题`}>
                <span className="practice-type-label">
                  <PracticeIcon name={item.questionTypeId === 1 ? 'choice' : item.questionTypeId === 4 ? 'fill' : 'written'} />
                  {item.questionTypeName}
                </span>
                <span className="practice-quantity">{item.amount} 题</span>
              </Link>;
            })}
          </div>
        </article>)}
      </div>}
    <Link className="practice-catalog-back" to="/home">返回工作台</Link>
  </section>;
}
