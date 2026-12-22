import { lazy, Suspense, useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { fetchManagedExamHistory, fetchPersonalExamHistory, fetchPersonalExamReport, fetchPersonalExamTrends } from '../api';
import { examDate, gradeLabels, isPaperType, paperTypes, pointText, rateText } from '../personalExamHistory';
import type { PaperType, PersonalExam, PersonalExamHistory, PersonalExamReport, PersonalExamTrends } from '../personalExamHistory';
import './personalExamHistory.css';

const PersonalExamTrendChart = lazy(() => import('../components/PersonalExamTrendChart'));

function positiveInt(value: string | null) {
  const parsed = Number(value);
  return Number.isInteger(parsed) && parsed > 0 && parsed <= 2147483647 ? parsed : null;
}

export function StudentExamHistoryPage() {
  const { userId } = useParams();
  const memberId = userId === undefined ? undefined : positiveInt(userId);
  if (memberId === null) return <div className="error-banner" role="alert">成员编号无效。</div>;
  return <ExamHistoryScreen key={memberId ?? 'self'} memberId={memberId} />;
}

function ExamHistoryScreen({ memberId }: { memberId?: number }) {
  const [params, setParams] = useSearchParams();
  const page = positiveInt(params.get('page')) ?? 1;
  const view = params.get('view') === 'trends' ? 'trends' : 'reports';
  const [history, setHistory] = useState<PersonalExamHistory | null>(null);
  const [memberName, setMemberName] = useState('');
  const [error, setError] = useState('');
  const [retry, reload] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setHistory(null);
    setError('');
    const pending = memberId == null ? fetchPersonalExamHistory(page, controller.signal)
      : fetchManagedExamHistory(memberId, page, controller.signal).then(data => {
        if (!controller.signal.aborted) setMemberName(data.memberName);
        return data.history;
      });
    void pending
      .then(value => { if (!controller.signal.aborted) setHistory(value); })
      .catch(reason => { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '考试记录加载失败'); });
    return () => controller.abort();
  }, [page, retry, memberId]);

  const selection = positiveInt(params.get('historyId')) ?? history?.suggested?.historyId ?? history?.items[0]?.historyId;
  const selectedEntry = history?.items.find(entry => entry.historyId === selection) ?? history?.suggested;
  const preferredType = params.get('paperType') ?? selectedEntry?.paperType;
  const type: PaperType = isPaperType(preferredType) ? preferredType : '2';
  const changeView = (next: 'reports' | 'trends') => {
    const query = new URLSearchParams(params);
    if (next === 'reports') query.delete('view');
    else query.set('view', next);
    setParams(query);
  };
  const changePage = (next: number) => {
    const query = new URLSearchParams(params);
    query.set('page', String(next));
    query.delete('historyId');
    setParams(query);
  };
  const select = (historyId: number) => {
    const query = new URLSearchParams(params);
    query.set('historyId', String(historyId));
    query.delete('view');
    setParams(query);
  };
  const changeType = (next: PaperType) => {
    const query = new URLSearchParams(params);
    query.set('paperType', next);
    setParams(query);
  };

  return <div className="page-stack personal-exam-history">
    <header className="personal-exam-header">
      <div className="personal-exam-row">
        <h2>{memberId == null ? '历史考试' : memberName ? `${memberName}的考试报告` : '成员考试报告'}</h2>
        {memberId != null && <Link className="ghost-button" to="/admin/user-list">返回成员列表</Link>}
      </div>
      <div className="personal-exam-tabs" role="group" aria-label="历史考试视图">
        <button type="button" aria-pressed={view === 'reports'} onClick={() => changeView('reports')}>考试报告</button>
        <button type="button" aria-pressed={view === 'trends'} onClick={() => changeView('trends')}>长期表现</button>
      </div>
    </header>
    {error ? <RequestError message={error} retry={() => reload(value => value + 1)} />
      : !history ? <div className="page-state" role="status">正在加载考试记录…</div>
        : !history.total ? <div className="panel">暂无考试记录，完成考试后可在这里查看。</div>
          : view === 'trends' ? <TrendView type={type} onType={changeType} onSelect={select} memberId={memberId} />
            : <ReportWorkspace history={history} selected={selection} onSelect={select} changePage={changePage} memberId={memberId} />}
  </div>;
}

function ReportWorkspace({ history, selected, onSelect, changePage, memberId }: {
  history: PersonalExamHistory; selected?: number; onSelect: (id: number) => void; changePage: (number: number) => void; memberId?: number;
}) {
  const [report, setReport] = useState<PersonalExamReport | null>(null);
  const [error, setError] = useState('');
  const [retry, reload] = useState(0);
  useEffect(() => {
    if (!selected) return;
    const controller = new AbortController();
    setReport(null);
    setError('');
    void fetchPersonalExamReport(selected, controller.signal, memberId)
      .then(value => { if (!controller.signal.aborted) setReport(value); })
      .catch(reason => { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '考试报告加载失败'); });
    return () => controller.abort();
  }, [selected, retry, memberId]);

  const current = report?.entry.historyId === selected ? report : null;
  const extra = current?.entry ?? history.suggested;
  const items = extra && extra.historyId === selected && !history.items.some(item => item.historyId === selected)
    ? [extra, ...history.items] : history.items;
  return <div className="personal-exam-grid">
    <aside className="panel personal-exam-records" aria-label="选择考试">
      <div className="personal-exam-row"><h3>考试记录</h3><span className="personal-exam-muted">{history.total} 场</span></div>
      <ul>
        {items.map(item => <li key={item.historyId}>
          <button type="button" className="personal-exam-record" aria-current={selected === item.historyId ? 'true' : undefined}
            onClick={() => onSelect(item.historyId)}>
            <span className="personal-exam-record-copy">
              <strong>{item.name}</strong>
              <small>{examDate(item.submittedAt, true)} · {gradeLabels[item.status]}</small>
            </span>
            <strong className="personal-exam-record-score">{gradeText(item)}</strong>
          </button>
        </li>)}
      </ul>
      {history.pages > 1 && <div className="personal-exam-pager">
        <button type="button" className="ghost-button" disabled={history.page <= 1} onClick={() => changePage(history.page - 1)}>上一页</button>
        <span>{history.page} / {history.pages}</span>
        <button type="button" className="ghost-button" disabled={history.page >= history.pages} onClick={() => changePage(history.page + 1)}>下一页</button>
      </div>}
    </aside>
    <section className="panel personal-exam-report" aria-label="当场考试报告">
      {error ? <RequestError message={error} retry={() => reload(value => value + 1)} />
        : !current ? <div className="page-state" role="status">正在加载考试报告…</div>
          : <ReportDetail report={current} managed={memberId != null} />}
    </section>
  </div>;
}

function gradeText(item: PersonalExam) {
  if (item.grade == null) return '—';
  const maximum = item.scaled ? 100 : item.maximum;
  return maximum == null ? pointText(item.grade) : `${pointText(item.grade)} / ${pointText(maximum)}`;
}

function ReportDetail({ report, managed }: { report: PersonalExamReport; managed: boolean }) {
  const { entry, topics, missingQuestions, answerAvailable } = report;
  const { name, submittedAt, paperType, status, grade, scaled, raw, maximum, rate, passRate, paperId, historyId } = entry;
  return <>
    <div className="personal-exam-report-head">
      <div><h3>{name}</h3><p className="personal-exam-muted">{examDate(submittedAt)}{isPaperType(paperType) && ` · ${paperTypes[paperType]}`}</p></div>
      <span className={`personal-exam-status grade-${status}`}>{gradeLabels[status]}</span>
    </div>
    {status === 'pending' ? <p className="personal-exam-empty">已交卷，批阅完成后可查看成绩和考点表现。</p> : <>
      <div className="personal-exam-scores">
        <div className="personal-exam-formal"><span className="personal-exam-muted">正式成绩</span>
          <div><strong>{pointText(grade)}</strong>
            {grade != null && (scaled || maximum != null) && <small> / {pointText(scaled ? 100 : maximum)} 分</small>}
          </div>
        </div>
        <dl>
          <div><dt>{scaled ? '卷面分' : '得分率'}</dt>
            <dd>{scaled ? `${pointText(raw)} / ${pointText(maximum)}` : rateText(rate)}</dd></div>
          <div><dt>及格线</dt><dd>{rateText(passRate)}</dd></div>
        </dl>
      </div>
      <div className="personal-exam-row"><h4>考点表现</h4><span className="personal-exam-muted">按失分排序 · 实得 / 满分</span></div>
      {topics.length ? <ol className="personal-exam-topics" aria-label="各考点实得分和满分">
        {topics.map(topic => <li key={topic.name}>
          <span>{topic.name}</span><span className="personal-exam-bar" aria-hidden="true">
            <i style={{ width: `${100 * topic.earned / topic.maximum}%` }} />
          </span><strong>{pointText(topic.earned)} / {pointText(topic.maximum)}</strong>
        </li>)}
      </ol> : <p className="personal-exam-empty">暂无可核对的考点得分。</p>}
      {missingQuestions > 0 && <p className="personal-exam-muted">{missingQuestions} 题缺少可核对的逐题评分。</p>}
    </>}
    {answerAvailable && <div className="personal-exam-answer">
      <Link to={managed ? `/admin/exam-papers/${paperId}/manage?historyId=${historyId}`
        : `/student/exam-report/${paperId}?historyId=${historyId}`}>查看答卷 <span aria-hidden="true">→</span></Link>
    </div>}
  </>;
}

function TrendView({ type, onType, onSelect, memberId }: {
  type: PaperType; onType: (value: PaperType) => void; onSelect: (historyId: number) => void; memberId?: number;
}) {
  const [report, setReport] = useState<PersonalExamTrends | null>(null);
  const [error, setError] = useState('');
  const [retry, reload] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    setReport(null);
    setError('');
    void fetchPersonalExamTrends(type, controller.signal, memberId)
      .then(value => { if (!controller.signal.aborted) setReport(value); })
      .catch(reason => { if (!controller.signal.aborted) setError(reason instanceof Error ? reason.message : '成绩走势加载失败'); });
    return () => controller.abort();
  }, [type, retry, memberId]);

  return <div className="personal-exam-trends">
    <section className="panel personal-exam-trend" aria-label="同类考试走势">
      <div className="personal-exam-row">
        <div><h3>同类考试走势</h3><p className="personal-exam-muted">{report?.exams.length
          ? `最近 ${report.exams.length} 场 · 卷面得分率` : '按考试日期 · 卷面得分率'}</p></div>
        <label className="personal-exam-filter">试卷类别 <select value={type} onChange={event => {
          if (isPaperType(event.target.value)) onType(event.target.value);
        }}>{Object.entries(paperTypes).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>
      </div>
      {error ? <RequestError message={error} retry={() => reload(value => value + 1)} />
        : !report ? <p className="page-state" role="status">正在加载长期表现…</p>
          : report.exams.length ? <Suspense fallback={<p className="page-state">正在加载图表…</p>}>
            <PersonalExamTrendChart exams={report.exams} onSelect={onSelect} />
          </Suspense> : <p className="personal-exam-empty">该类别暂无可统计的成绩。</p>}
    </section>
    <section className="panel personal-exam-review" aria-label="反复失分的考点">
      <h3>{report?.topics.some(topic => topic.lossExams > 1) ? '反复失分的考点' : '失分考点'}</h3>
      <p className="personal-exam-muted">按累计失分率排列</p>
      {report?.topics.some(topic => topic.missed > 0) ? <ol>{report.topics.filter(topic => topic.missed > 0).map(topic => <li key={topic.name}>
        <div><strong>{topic.name}</strong><span className="personal-exam-muted">
          覆盖 {topic.exams} 场 · {topic.lossExams} 场失分 · {pointText(topic.earned)} / {pointText(topic.maximum)} 分
        </span></div>
        <strong>{rateText(topic.lossRate)}</strong>
      </li>)}</ol> : <p className="personal-exam-empty">暂无失分考点。</p>}
    </section>
  </div>;
}

function RequestError({ message, retry }: { message: string; retry: () => void }) {
  return <div className="error-banner" role="alert">{message} <button type="button" className="ghost-button" onClick={retry}>重新加载</button></div>;
}
