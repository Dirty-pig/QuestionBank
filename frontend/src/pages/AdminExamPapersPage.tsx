import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { ListFilter, ListIcon, ListMoreActions, ListPager, ListRefresh, ListSearch } from '../components/AdminListControls';
import { ExamAudienceDialog } from '../components/ExamAudienceDialog';
import { deleteAdminExamPaper } from '../api';

type Bucket = 'active' | 'ended' | 'draft' | 'review';
type Paper = {
  id: number;
  name: string;
  duration: number;
  total_point: number;
  pass_point: number;
  paper_type: string;
  creator_name: string;
  badge: string;
  opens_at: number | null;
  closes_at: number | null;
  ended_at: number | null;
  pending_count: number;
  ai_enabled: number;
  ai_active: number;
  ai_retryable: number;
};
type Payload = {
  items: Paper[];
  counts: Record<Bucket, number>;
  page: { pageNo: number; totalPage: number; totalRecord: number; pageSize: number };
};

const buckets: { id: Bucket; label: string }[] = [
  { id: 'active', label: '正在进行' },
  { id: 'ended', label: '已经结束' },
  { id: 'review', label: '待阅卷' },
  { id: 'draft', label: '草稿试卷' },
];
const badges: Record<string, string> = {
  draft: '草稿', manual_end: '手动结束', expired: '已截止',
  scheduled: '待开始', unbounded: '未设置截止时间', running: '进行中',
};
const typeName: Record<string, string> = { '1': '随机组卷', '2': '模拟考试', '3': '专家试卷' };
const base = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/, '') + '/api/app/admin/paper-lifecycle';

async function call(path: string, init?: RequestInit) {
  const response = await fetch(base + path, { credentials: 'include', ...init });
  const body = await response.json();
  if (!response.ok) throw Error(body.messageInfo || '操作失败');
  return body;
}

const date = (value: number | null) => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '未设置';

export function AdminExamPapersPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const requested = params.get('bucket');
  const bucket: Bucket = requested === 'ended' || requested === 'draft' || requested === 'review' ? requested : 'active';
  const type = params.get('type') || '0';
  const query = params.get('search') || '';
  const page = Math.max(1, Number(params.get('page')) || 1);
  const request = new URLSearchParams({ bucket, type, search: query, page: String(page) }).toString();

  const [result, setResult] = useState<{ request: string; payload: Payload }>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [tick, setTick] = useState(0);
  const [busy, setBusy] = useState(false);
  const [audience, setAudience] = useState<{ id: number; publish: boolean } | null>(null);
  const payload = result?.request === request ? result.payload : undefined;

  const change = useCallback((values: Record<string, string>, replace = false) => {
    const next = new URLSearchParams(params);
    Object.entries(values).forEach(([key, value]) => next.set(key, value));
    setParams(next, { replace });
  }, [params, setParams]);
  const search = useCallback((text: string) => change({ search: text, page: '1' }, true), [change]);
  const refresh = () => setTick(value => value + 1);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    call('?' + request, { signal: controller.signal })
      .then(value => {
        if (!controller.signal.aborted) setResult({ request, payload: value });
      })
      .catch(reason => {
        if (!controller.signal.aborted) setError(reason.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [request, tick]);

  useEffect(() => {
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible' && !audience && !busy) setTick(value => value + 1);
    }, 30000);
    return () => clearInterval(timer);
  }, [audience, busy]);

  async function startAi(paper: Paper, ended: boolean) {
    const retry = paper.ai_retryable > 0;
    const scope = retry ? '仅把转人工的未完成答卷重新排队，保留已评题目，清除旧的转人工标注。'
      : ended ? '仅处理已交卷的待批阅答卷，不会重新开放考试。' : '已有待批阅答卷及后续交卷将由 AI 评阅。';
    if (!window.confirm('为“' + paper.name + '”' + (retry ? '重新加入 AI 评卷队列？' : '启动 AI 评卷？') +
      '\n' + scope + '\n保留已出分、人工暂存、申诉和退回重考记录。')) return;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      const { queued } = await call('/' + paper.id + '/ai-grading', { method: 'POST' });
      const count = queued > 0 ? '已加入评分队列 ' + queued + ' 份答卷。' : '当前没有可补评的答卷。';
      setMessage('“' + paper.name + '”已启用 AI 评卷。' + count + (ended ? '' : '后续交卷自动评分。'));
      refresh();
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }

  async function end(paper: Paper) {
    if (!window.confirm(`确认结束“${paper.name}”？将禁止新开考，并按已保存答案收取进行中的答卷。成绩和历史记录继续保留。`)) return;
    setBusy(true);
    setError('');
    try {
      await call(`/${paper.id}/end`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ reason: '管理员手动结束考试' }),
      });
      setMessage('考试已结束，进行中的答卷将由后台收卷');
      change({ bucket: 'ended', page: '1' });
      refresh();
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }

  async function copy(paper: Paper) {
    setBusy(true);
    setError('');
    try {
      const response = await call(`/${paper.id}/copy`, { method: 'POST' });
      navigate(`/admin/exam-papers/${response.generatedId}`);
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }

  async function remove(paper: Paper) {
    if (!window.confirm(`确认删除草稿“${paper.name}”？`)) return;
    setBusy(true);
    try {
      const response = await deleteAdminExamPaper(paper.id);
      if (response.result !== 'success') throw Error(response.messageInfo || '删除失败');
      setMessage('草稿已删除');
      refresh();
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }

  return <div className="admin-list-page">
    <section className="panel admin-list">
      <div className="list-heading">
        <h2>试卷管理</h2>
        <Link className="list-create" to="/admin/exam-papers/new"><ListIcon name="plus" />创建试卷</Link>
      </div>
      <div className="list-toolbar">
        <nav className="list-sections" aria-label="试卷状态分区">
          {buckets.map(tab => <button key={tab.id} aria-pressed={bucket === tab.id}
            onClick={() => change({ bucket: tab.id, page: '1' })}>
            {tab.label}<small>{result?.payload.counts[tab.id] ?? '—'}</small>
          </button>)}
        </nav>
        <div className="list-filters">
          <ListSearch value={query} onSearch={search} placeholder="搜索试卷" maxLength={100} />
          <ListFilter label="试卷类别" value={type} onChange={event => change({ type: event.target.value, page: '1' })}>
            <option value="0">全部类别</option>
            {Object.entries(typeName).map(([id, label]) => <option key={id} value={id}>{label}</option>)}
          </ListFilter>
          <ListRefresh loading={loading} onClick={refresh} />
        </div>
      </div>
      {error && <div className="error-banner" role="alert">{error}</div>}
      {message && <p className="exam-notice" role="status">{message}</p>}
      <div aria-busy={loading}>
        {payload?.items.length ? <table className="list-table">
          <thead><tr><th scope="col">试卷名称</th><th scope="col">考试时间</th><th scope="col">状态</th><th scope="col">操作</th></tr></thead>
          <tbody>{payload.items.map(paper => {
            const draft = paper.badge === 'draft';
            const ended = paper.badge === 'manual_end' || paper.badge === 'expired';
            const detail = '/admin/exam-papers/' + paper.id;
            const manage = detail + '/manage';
            const pending = paper.pending_count > 0;
            const review = pending || !ended;
            const actions = [];
            if (draft) {
              actions.push({ label: '发布试卷', run: () => setAudience({ id: paper.id, publish: true }) });
            } else {
              if (!paper.ai_enabled || paper.ai_retryable > 0) actions.push({
                label: paper.ai_retryable > 0 ? `重试 AI 评卷（${paper.ai_retryable}）` : '启动 AI 评卷',
                run: () => void startAi(paper, ended),
              });
              if (!ended) actions.push({ label: '管理人员', run: () => setAudience({ id: paper.id, publish: false }) });
            }
            actions.push({ label: '复制为新草稿', run: () => void copy(paper) });
            if (draft) actions.push({ label: '删除草稿', run: () => void remove(paper), danger: true });
            else if (!ended) actions.push({ label: '结束考试', run: () => void end(paper), danger: true });

            return <tr key={paper.id}>
              <td className="list-name">
                <Link className="list-title" to={draft ? detail : manage}>{paper.name}</Link>
                <small className="list-note">
                  {typeName[paper.paper_type] || '其他'} · {paper.duration} 分钟 · 总分 {paper.total_point} · 及格 {paper.pass_point}
                </small>
                {paper.creator_name && <small className="list-note">创建人 {paper.creator_name}</small>}
              </td>
              <td className="list-detail">{draft ? '发布前设置时间' : <>
                <span>开放 {date(paper.opens_at)}</span>
                <small className="list-note">{paper.ended_at ? '结束 ' + date(paper.ended_at) : '截止 ' + date(paper.closes_at)}</small>
              </>}</td>
              <td className="list-meta">
                <span className={'list-state state-' + paper.badge}>{badges[paper.badge] || '—'}</span>
                {paper.ai_enabled > 0 && <small className="list-note">
                  {paper.ai_active > 0 ? 'AI 评分中 · ' + paper.ai_active + ' 份' : 'AI 评卷已启用'}
                </small>}
              </td>
              <td className="list-operations">
                <div className="list-row-actions">
                  {draft ? <Link className="list-action is-key" to={detail}>编辑草稿</Link> : <>
                    {review && <Link className="list-action is-key" to={manage + (pending ? '?state=pending' : '?state=submitted')}>
                      {pending ? `阅卷（${paper.pending_count}）` : '阅卷'}
                    </Link>}
                    <Link className={review ? 'list-action' : 'list-action is-key'} to={manage}>
                      {ended ? '查看成绩' : '管理'}
                    </Link>
                  </>}
                  <ListMoreActions title={paper.name} actions={actions} disabled={busy} />
                </div>
              </td>
            </tr>;
          })}</tbody>
        </table> : <div className="list-empty" role="status">
          {loading ? '正在加载试卷…' : error ? '试卷加载失败' : '没有符合条件的试卷'}
          {!loading && !error && (query || type !== '0') &&
            <button className="list-action is-key" onClick={() => change({ search: '', type: '0', page: '1' })}>清除筛选</button>}
        </div>}
      </div>
      {payload && <ListPager page={payload.page.pageNo} totalPages={payload.page.totalPage}
        total={payload.page.totalRecord} unit="份试卷" disabled={loading}
        onPage={value => change({ page: String(value) })} />}
    </section>
    {audience && <ExamAudienceDialog paperId={audience.id} publish={audience.publish} onClose={() => setAudience(null)}
      onSaved={() => {
        const published = audience.publish;
        setAudience(null);
        setMessage(published ? '试卷已发布' : '考试名单已保存');
        if (published) change({ bucket: 'active', page: '1' });
        refresh();
      }} />}
  </div>;
}
