import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ListFilter, ListIcon, ListPager, ListRefresh, ListSearch } from '../components/AdminListControls';
import { useQuestionCatalog } from '../questionCatalog';
import { fetchAdminQuestions } from '../api';
import type { QuestionListPayload } from '../types';

const initialFilters = {
  fieldId: 0,
  knowledge: 0,
  questionType: 0,
  answerStageId: 0,
  categoryL1: '',
  categoryL2: '',
  searchParam: '',
  page: 1,
};

const questionTypes: Record<number, string> = { 1: '选择题', 2: '选择题', 4: '填空题', 5: '简答题' };

export function AdminQuestionsPage() {
  const { catalog, error: catalogError } = useQuestionCatalog();
  const [filters, setFilters] = useState(initialFilters);
  const [result, setResult] = useState<{ filters: typeof initialFilters; payload: QuestionListPayload }>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [tick, setTick] = useState(0);
  const payload = result?.filters === filters ? result.payload : undefined;

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    void fetchAdminQuestions(filters, undefined, controller.signal)
      .then(value => {
        if (!controller.signal.aborted) setResult({ filters, payload: value });
      })
      .catch((reason: unknown) => {
        if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '加载失败');
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [filters, tick]);

  const search = useCallback((searchParam: string) => {
    setFilters(previous => ({ ...previous, searchParam, page: 1 }));
  }, []);
  function filterBy(values: Partial<typeof initialFilters>) {
    setFilters(previous => ({ ...previous, ...values, page: 1 }));
  }

  const fields = catalog?.fields.filter(field => field.state) ?? [];
  const points = catalog?.sharedPoints.filter(point => point.state === 1 && !point.stateConflict) ?? [];
  const filtered = filters.searchParam || filters.questionType || filters.categoryL1 || filters.categoryL2 || filters.answerStageId;

  return <div className="admin-list-page">
    <section className="panel admin-list">
      <div className="list-heading">
        <h2>试题管理</h2>
        <div className="list-heading-actions">
          <Link className="list-action" to="/admin/question-catalog"><ListIcon name="folder" />题库目录</Link>
          <Link className="list-action" to="/admin/question-import"><ListIcon name="upload" />导入试题</Link>
          <Link className="list-create" to="/admin/questions/new"><ListIcon name="plus" />新增试题</Link>
        </div>
      </div>
      <div className="list-toolbar">
        <div className="list-filters list-question-filters">
          <ListSearch value={filters.searchParam} onSearch={search} placeholder="搜索题干或关键词" />
          <ListFilter label="一级分类" value={filters.categoryL1} onChange={event => filterBy({ categoryL1: event.target.value })}>
            <option value="">全部一级分类</option>
            {fields.map(field => <option key={field.fieldId}>{field.fieldName}</option>)}
          </ListFilter>
          <ListFilter label="二级分类" value={filters.categoryL2} onChange={event => filterBy({ categoryL2: event.target.value })}>
            <option value="">全部二级分类</option>
            {points.map(point => <option key={point.pointId}>{point.pointName}</option>)}
          </ListFilter>
          <ListFilter label="题型" value={filters.questionType} onChange={event => filterBy({ questionType: Number(event.target.value) })}>
            <option value={0}>全部题型</option>
            <option value={1}>选择题</option>
            <option value={4}>填空题</option>
            <option value={5}>简答题</option>
          </ListFilter>
          <ListFilter label="适用阶段" value={filters.answerStageId} onChange={event => filterBy({ answerStageId: Number(event.target.value) })}>
            <option value={0}>全部阶段</option>
            {catalog?.stages.map(item => <option key={item.stageId} value={item.stageId}>{item.stageName}</option>)}
          </ListFilter>
          <ListRefresh loading={loading} onClick={() => setTick(value => value + 1)} />
        </div>
      </div>
      {(error || catalogError) && <div className="error-banner" role="alert">{error || catalogError}</div>}
      <div aria-busy={loading}>
        {payload?.items.length ? <table className="list-table">
          <thead><tr><th scope="col">试题内容</th><th scope="col">所属题库</th><th scope="col">创建人</th><th scope="col">操作</th></tr></thead>
          <tbody>{payload.items.map((item, index) => {
            const detail = `/admin/questions/${item.id}`;
            const order = (payload.page.pageNo - 1) * payload.page.pageSize + index + 1;
            const category = [item.categoryL1, item.categoryL2, item.categoryL3].filter(Boolean).join(' / ');
            return <tr key={item.id}>
              <td className="list-name">
                <Link className="list-title" to={detail}>{item.name || '未命名试题'}</Link>
                <small className="list-note">{questionTypes[item.question_type_id ?? 0] || '—'} · {item.points ?? '—'} 分</small>
              </td>
              <td className="list-detail">{category || '—'}</td>
              <td className="list-meta">{item.creatorName || '未知用户'}<small className="list-note">序号 {order}</small></td>
              <td className="list-operations">
                <div className="list-row-actions">
                  <Link className="list-action is-key" to={detail + '/edit'}>编辑</Link>
                </div>
              </td>
            </tr>;
          })}</tbody>
        </table> : <div className="list-empty" role="status">
          {loading ? '正在加载试题…' : error ? '试题加载失败' : '没有符合条件的试题'}
          {!loading && !error && Boolean(filtered) &&
            <button className="list-action is-key" onClick={() => setFilters(initialFilters)}>清除筛选</button>}
        </div>}
      </div>
      {payload && <ListPager page={payload.page.pageNo} totalPages={payload.page.totalPage}
        total={payload.page.totalRecord} unit="道试题" disabled={loading}
        onPage={page => setFilters(previous => ({ ...previous, page }))} />}
    </section>
  </div>;
}
