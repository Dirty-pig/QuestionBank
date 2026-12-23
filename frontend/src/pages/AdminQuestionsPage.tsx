import { FormEvent, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuestionCatalog } from '../questionCatalog';
import { fetchAdminQuestions } from '../api';
import { ListActionIcon } from '../components/AdminListControls';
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

export function AdminQuestionsPage() {
  const { catalog, error: catalogError } = useQuestionCatalog();
  const [filters, setFilters] = useState(initialFilters);
  const [payload, setPayload] = useState<QuestionListPayload | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    void fetchAdminQuestions(filters)
      .then(setPayload)
      .catch((requestError) => {
        setError(requestError instanceof Error ? requestError.message : '加载失败');
      });
  }, [filters]);

  const fields = catalog?.fields.filter(field => field.state) ?? [];
  const points = catalog?.sharedPoints.filter(point => point.state === 1 && !point.stateConflict) ?? [];

  const handleSubmit = (event: FormEvent) => {
    event.preventDefault();
    setFilters((previous) => ({ ...previous, page: 1 }));
  };

  return (
    <div className="page-stack">
      <section className="panel">
        <div className="panel-heading">
          <h2>试题管理</h2>
          <span>
            按条件筛选并查看试题
            {' '}
            <Link className="primary-button admin-list-button" to="/admin/questions/new" style={{ marginLeft: 12 }}>
              <ListActionIcon name="add" />新增试题
            </Link>
            <Link className="ghost-button admin-list-button" to="/admin/question-import" style={{ marginLeft: 12 }}>
              <ListActionIcon name="upload" />导入试题
            </Link>
            <Link className="ghost-button admin-list-button" to="/admin/question-catalog" style={{ marginLeft: 12 }}>
              <ListActionIcon name="folder" />题库目录
            </Link>
          </span>
        </div>
        <form className="filter-grid" onSubmit={handleSubmit}>
          <label>
            题型
            <select
              value={filters.questionType}
              onChange={(event) =>
                setFilters((previous) => ({ ...previous, questionType: Number(event.target.value) }))
              }
            >
              <option value={0}>全部</option>
              <option value={1}>选择题</option>
              <option value={4}>填空题</option>
              <option value={5}>简答题</option>
            </select>
          </label>
          <label>一级分类
            <select value={filters.categoryL1} onChange={(event) => setFilters((previous) => ({
              ...previous, categoryL1: event.target.value, page: 1,
            }))}>
              <option value="">全部</option>
              {fields.map(field => <option key={field.fieldId}>{field.fieldName}</option>)}
            </select>
          </label>
          <label>二级分类
            <select value={filters.categoryL2} onChange={(event) => setFilters((previous) => ({
              ...previous, categoryL2: event.target.value, page: 1,
            }))}>
              <option value="">全部</option>
              {points.map(point => <option key={point.pointId}>{point.pointName}</option>)}
            </select>
          </label>
          <label>
            适用阶段
            <select
              value={filters.answerStageId}
              onChange={(event) =>
                setFilters((previous) => ({
                  ...previous,
                  answerStageId: Number(event.target.value),
                }))
              }
            >
              <option value={0}>全部</option>
              {catalog?.stages.map((item) => (
                <option key={item.stageId} value={item.stageId}>
                  {item.stageName}
                </option>
              ))}
            </select>
          </label>
          <label>
            关键字
            <input
              value={filters.searchParam}
              onChange={(event) =>
                setFilters((previous) => ({
                  ...previous,
                  searchParam: event.target.value,
                }))
              }
            />
          </label>
          <button className="primary-button admin-list-button" type="submit">
            <ListActionIcon name="filter" />筛选
          </button>
        </form>
      </section>

      {error || catalogError ? <div className="error-banner">{error || catalogError}</div> : null}

      <section className="panel">
        <div className="panel-heading">
          <h2>试题列表</h2>
          <span>{payload?.page.totalRecord || 0} 条记录</span>
        </div>
        <div className="table-shell">
          <table className="data-table">
            <thead>
              <tr>
                <th>序号</th>
                <th>标题</th>
                <th>题型</th>
                <th>题目总分</th>
                <th>创建人</th>
                <th>一级分类</th>
                <th>二级分类</th>
                <th>三级分类</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {payload?.items.map((item, index) => (
                <tr key={item.id}>
                  <td>{(payload.page.pageNo - 1) * payload.page.pageSize + index + 1}</td>
                  <td>{item.name || '-'}</td>
                  <td>{item.question_type_id === 1 || item.question_type_id === 2 ? '选择题' : item.question_type_id === 4 ? '填空题' : item.question_type_id === 5 ? '简答题' : '-'}</td>
                  <td>{item.points ?? '-'}</td>
                  <td>{item.creatorName || '未知用户'}</td>
                  <td>{item.categoryL1 || '-'}</td>
                  <td>{item.categoryL2 || '-'}</td>
                  <td>{item.categoryL3 || '-'}</td>
                  <td>
                    <Link className="ghost-button" to={`/admin/questions/${item.id}`}>详情</Link>
                    <Link className="ghost-button" to={`/admin/questions/${item.id}/edit`}>编辑</Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <div className="pagination-bar">
          <button
            className="ghost-button"
            disabled={!payload || payload.page.pageNo <= 1}
            onClick={() =>
              setFilters((previous) => ({ ...previous, page: Math.max(1, previous.page - 1) }))
            }
          >
            上一页
          </button>
          <span>
            第 {payload?.page.pageNo || 1} / {payload?.page.totalPage || 1} 页
          </span>
          <button
            className="ghost-button"
            disabled={!payload || payload.page.pageNo >= payload.page.totalPage}
            onClick={() =>
              setFilters((previous) => ({ ...previous, page: previous.page + 1 }))
            }
          >
            下一页
          </button>
        </div>
      </section>
    </div>
  );
}
