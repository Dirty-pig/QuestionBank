import { FormEvent, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  deleteAdminQuestion,
  fetchAdminQuestionAnswerStage,
  fetchAdminQuestionDetail,
  questionImageUrl,
  updateAdminQuestionClassification,
} from '../api';
import type { AdminQuestionDetailPayload } from '../types';
import { QuestionCatalogFields } from '../components/QuestionCatalogFields';

function DetailImage({ path, label }: { path?: string; label: string }) {
  if (!path?.trim()) return null;
  const url = questionImageUrl(path.trim());
  return (
    <a href={url} target="_blank" rel="noreferrer" aria-label={`查看原图：${label}`}>
      <img className="question-content-img" src={url} alt={label} />
    </a>
  );
}

export function AdminQuestionDetailPage() {
  const navigate = useNavigate();
  const { questionId } = useParams();
  const [payload, setPayload] = useState<AdminQuestionDetailPayload | null>(null);
  const [stageName, setStageName] = useState('');
  const [categoryL1, setCategoryL1] = useState('');
  const [categoryL2, setCategoryL2] = useState('');
  const [categoryL3, setCategoryL3] = useState('');
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const id = Number(questionId);
    if (!id) {
      setError('无效的试题 ID');
      return;
    }

    const load = async () => {
      try {
        const [detail, stage] = await Promise.all([
          fetchAdminQuestionDetail(id),
          fetchAdminQuestionAnswerStage(id),
        ]);
        setPayload(detail);
        setCategoryL1(detail.question.categoryL1 || '');
        setCategoryL2(detail.question.categoryL2 || '');
        setCategoryL3(detail.question.categoryL3 || '');

        setStageName(stage.object?.stageName || '');
      } catch (requestError) {
        setError(requestError instanceof Error ? requestError.message : '加载失败');
      }
    };

    void load();
  }, [questionId]);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!questionId) {
      return;
    }
    if (!categoryL1 || !categoryL2 || !stageName) {
      setError('请选择一级分类、二级分类和适用阶段');
      return;
    }
    setSaving(true);
    setError('');
    setMessage('');
    try {
      const response = await updateAdminQuestionClassification(Number(questionId), {
        pointId: 0,
        answerStageId: 0,
        stageName,
        categoryL1, categoryL2, categoryL3,
      });
      if (response.result === 'success') {
        setMessage('试题分类已更新');
      } else {
        setError(response.messageInfo || response.result || '更新失败');
      }
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '更新失败');
    } finally {
      setSaving(false);
    }
  };

  const handleDelete = async () => {
    if (!questionId) {
      return;
    }
    if (!window.confirm('确定删除此试题？')) {
      return;
    }
    try {
      const response = await deleteAdminQuestion(Number(questionId));
      if (response.result === 'success') {
        navigate('/admin/questions');
      } else {
        setError(response.messageInfo || response.result || '删除失败');
      }
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : '删除失败');
    }
  };

  const question = payload?.question;
  const content = question?.questionContent;
  const optionKeys = [...new Set([
    ...Object.keys(content?.choiceList ?? {}),
    ...Object.keys(content?.choiceImgList ?? {}),
  ])].sort();

  if (error && !payload) {
    return <div className="error-banner">{error}</div>;
  }
  if (!payload || !question) {
    return <div className="page-state">正在加载试题详情...</div>;
  }

  return (
    <div className="page-stack">
      <section className="panel">
        <div className="panel-heading">
          <h2>试题详情</h2>
          <span>
            <Link className="ghost-button" to="/admin/questions">
              返回试题列表
            </Link>
            <Link className="ghost-button" to={`/admin/questions/${question.id}/edit`} style={{ marginLeft: 12 }}>编辑试题</Link>
            <button className="ghost-button" type="button" style={{ marginLeft: 12 }} onClick={() => void handleDelete()}>
              删除试题
            </button>
          </span>
        </div>
        <div className="profile-grid" style={{ marginBottom: 16 }}>
          <div className="profile-card">
            <span>ID</span>
            <strong>{question.id}</strong>
          </div>
          <div className="profile-card">
            <span>标题</span>
            <strong>{question.name || '-'}</strong>
          </div>
          <div className="profile-card">
            <span>题型</span>
            <strong>{question.question_type_id === 1 || question.question_type_id === 2 ? '选择题' : question.question_type_id === 4 ? '填空题' : question.question_type_id === 5 ? '简答题' : question.questionTypeName || '-'}</strong>
          </div>
          <div className="profile-card">
            <span>题目总分</span>
            <strong>{typeof question.points === 'number' ? `${question.points} 分` : '-'}</strong>
          </div>
        </div>
        <div className="panel" style={{ margin: 0 }}>
          <div className="panel-heading">
            <h2>内容</h2>
            <span>查看题干、选项与参考答案</span>
          </div>
          {(content?.title || content?.titleImg || optionKeys.length > 0) ? (
            <div className="status-note" style={{ whiteSpace: 'pre-wrap', lineHeight: 1.6 }}>
              {content?.title && <p>{content.title}</p>}
              <DetailImage path={content?.titleImg} label="题干图片" />
              {optionKeys.map(key => (
                <p key={key}>
                  {key}. {content?.choiceList?.[key]}
                  <DetailImage path={content?.choiceImgList?.[key]} label={`选项 ${key} 图片`} />
                </p>
              ))}
              <p>参考答案：{question.answer || '-'}</p>
              {question.analysis ? <p>解析：{question.analysis}</p> : null}
            </div>
          ) : <pre className="status-note" style={{ whiteSpace: 'pre-wrap', lineHeight: 1.6 }}>{question.content || '-'}</pre>}
          <p className="status-note">
            分类：{question.categoryL1 || '-'} / {question.categoryL2 || '-'} / {question.categoryL3 || '-'}；出题人：{question.authorName || '-'}；来源小组：{question.sourceGroup || '-'}
            {question.scoreRule ? `；评分规则：${question.scoreRule}` : null}
          </p>
        </div>
      </section>

      <section className="panel">
        <div className="panel-heading">
          <h2>分类修改</h2>
          <span>按 Excel 分类标准修改</span>
        </div>
        <form className="filter-grid" onSubmit={handleSubmit}>
          <QuestionCatalogFields categoryL1={categoryL1} categoryL2={categoryL2} stageName={stageName}
            onFieldChange={setCategoryL1}
            onPointChange={setCategoryL2} onStageChange={setStageName} />
          <label>三级分类<input value={categoryL3} onChange={(event) => setCategoryL3(event.target.value)} placeholder="一个关键词" /></label>
          <button className="primary-button" type="submit" disabled={saving}>
            {saving ? '保存中...' : '保存分类'}
          </button>
        </form>
        {message ? <div className="status-note" style={{ marginTop: 12 }}>{message}</div> : null}
      </section>
    </div>
  );
}
