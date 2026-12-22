import { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { fetchExamAnalysis } from '../api';
import { ExamAnalysisChart } from '../components/ExamAnalysisChart';
import { bandText, numberText, percentText, questionView, scoreParts, views } from '../examAnalysis';
import type { AnalysisView, ExamAnalysis, ExamAnalysisQuestion } from '../examAnalysis';
import './examAnalysis.css';

const typeNames: Record<number, string> = { 1: '单选题', 2: '多选题', 4: '填空题', 5: '简答题' };
const questionLabel = (row: ExamAnalysisQuestion) => `第 ${row.number} 题`;

export default function ExamAnalysisPage() {
  const { examPaperId } = useParams();
  const paperId = Number(examPaperId);
  const [attempt, retry] = useState(0);
  const [data, setData] = useState<ExamAnalysis | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    setData(null);
    setError('');
    const load = async () => {
      try {
        const result = await fetchExamAnalysis(paperId, controller.signal);
        if (controller.signal.aborted) return;
        setData(result);
        if (result.summary.indexing > 0) timer = setTimeout(load, 800);
      } catch (failure) {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : '统计加载失败');
      }
    };
    void load();
    return () => { controller.abort(); clearTimeout(timer); };
  }, [paperId, attempt]);

  return <div className="page-stack exam-analysis-page">
    <header className="analysis-header">
      <div>
        <p className="analysis-muted">考试管理 / 统计分析</p>
        <h2>{data?.paper.name ?? '整场考试分析'}</h2>
        {data && <p className="analysis-muted">{data.paper.scaledScore ? '百分制成绩' : '卷面成绩'}
          {data.paper.passRate != null ? ` · 及格线 ${percentText(data.paper.passRate)}` : ''}
          {data.summary.assigned == null ? ' · 历史考试未配置应考名单' : ''}</p>}
      </div>
      <div className="action-row">
        {data && !data.summary.indexing && <button type="button" className="ghost-button" onClick={() => retry(n => n + 1)}>刷新</button>}
        <Link className="ghost-button" to={`/admin/exam-papers/${paperId}/manage`}>返回考试管理</Link>
      </div>
    </header>
    {error ? <div className="error-banner" role="alert">{error}
      <button type="button" className="ghost-button" onClick={() => retry(n => n + 1)}>重新加载</button>
    </div> : !data ? <p className="page-state" role="status">正在加载考试统计…</p>
      : data.summary.indexing > 0 ? <p className="page-state" role="status">正在整理答卷，剩余 {data.summary.indexing} 份…</p>
      : <ExamAnalysisWorkspace key={paperId} data={data} />}
  </div>;
}

function ExamAnalysisWorkspace({ data }: { data: ExamAnalysis }) {
  const { summary, bands, questions, topics } = data;
  const [view, setView] = useState<AnalysisView>('bands');
  const [bandIndex, selectBand] = useState(() => Math.max(0, bands.findIndex(band => band.count > 0)));
  const [questionIndex, selectQuestion] = useState(() => Math.max(0, questions.findIndex(row => row.rate != null)));
  const [topicIndex, selectTopic] = useState(0);
  const lowest = useMemo(() => [...questions].filter(row => row.rate != null)
    .sort((a, b) => a.rate! - b.rate! || a.number - b.number).slice(0, 3), [questions]);
  const selected = view === 'bands' ? bandIndex : view === 'topics' ? topicIndex : questionIndex;
  const band = view === 'bands' ? bands[bandIndex] : undefined;
  const topic = view === 'topics' ? topics[topicIndex] : undefined;
  const question = questionView(view) ? questions[questionIndex] : undefined;
  const row = band ?? topic ?? question;
  const passRatio = summary.graded ? 100 * summary.passed / summary.graded : null;

  const select = (index: number) => {
    if (view === 'bands' && bands[index]) selectBand(index);
    else if (view === 'topics' && topics[index]) selectTopic(index);
    else if (questionView(view) && questions[index]) selectQuestion(index);
  };
  const inspectQuestion = (id: number) => {
    const index = questions.findIndex(item => item.id === id);
    if (index >= 0) { selectQuestion(index); setView('questions'); }
  };
  const options = view === 'bands' ? bands.map(bandText) : view === 'topics' ? topics.map(item => item.label) : questions.map(questionLabel);
  const hasPlot = view === 'bands' ? summary.graded > 0
    : view === 'topics' ? topics.some(item => item.samples > 0) : questions.some(item => item.samples > 0);
  const progress = band ? summary.graded ? 100 * band.count / summary.graded : null : question?.rate ?? topic?.rate ?? null;
  const mean = !band && progress != null ? summary.meanRate : null;
  const delta = mean != null && progress != null ? Number((progress - mean).toFixed(2)) : null;
  const gap = delta == null ? '' : delta === 0 ? ' · 持平' : ` · ${delta < 0 ? '低' : '高'} ${numberText(Math.abs(delta))} 个百分点`;
  const status = [`${summary.graded} 人已出分`,
    summary.pending ? `${summary.pending} 人待批阅` : '',
    summary.unavailable ? `${summary.unavailable} 份成绩数据缺失或异常` : ''].filter(Boolean).join(' · ');

  return <>
    <dl className="analysis-metrics">
      <Metric label="交卷人数" value={summary.assigned == null ? String(summary.submitted) : `${summary.submitted} / ${summary.assigned}`} note="人" />
      <Metric label="平均成绩" value={numberText(summary.mean)} note={summary.mean != null ? '分' : undefined} />
      <Metric label="中位成绩" value={numberText(summary.median)} note={summary.median != null ? '分' : undefined} />
      <Metric label="及格率" value={percentText(passRatio)} note={summary.graded ? `${summary.passed} / ${summary.graded} 人` : undefined} />
    </dl>
    <div className="analysis-grid">
      <section className="panel analysis-main">
        <div className="analysis-tabs" role="group" aria-label="选择图表">
          {(Object.keys(views) as AnalysisView[]).map(key =>
            <button type="button" className="ghost-button" key={key} aria-pressed={key === view} onClick={() => setView(key)}>{views[key].label}</button>)}
        </div>
        <div className="analysis-chart-heading">
          <h3>{views[view].title}</h3>
          <p className="analysis-muted">{views[view].note} · {status}</p>
        </div>
        {hasPlot && <div className="analysis-legend">
          {view === 'bands' ? <><span><i className="analysis-dot-zero" />未及格</span><span><i className="analysis-dot-partial" />及格</span></>
            : view === 'composition' ? scoreParts.map(part => <span key={part.key}><i style={{ background: part.color }} />{part.label}</span>)
            : <span><i className="analysis-dot-partial" />当前选择</span>}
        </div>}
        {hasPlot ? <ExamAnalysisChart data={data} view={view} selected={selected} onSelect={select} /> :
          <div className="analysis-placeholder">{view === 'bands' ? '暂无可统计的正式成绩' : '暂无可核实的逐题评分'}</div>}
      </section>
      <aside className="analysis-inspect" aria-label="图表明细">
        <section className="panel analysis-detail">
          <div className="analysis-detail-head">
            <label htmlFor="analysis-item">{views[view].detail}</label>
            {options.length > 0 && <select id="analysis-item" value={selected} onChange={event => select(Number(event.target.value))}>
              {options.map((option, index) => <option key={index} value={index}>{option}</option>)}
            </select>}
          </div>
          {!row ? <p className="analysis-muted">暂无可查看的明细</p> : <>
            <div className="analysis-detail-body" aria-live="polite">
              <h3>{band ? bandText(band) : question?.title ?? topic?.label}</h3>
              <p className="analysis-muted">{band ? '按实际及格结果统计'
                : question ? `${question.topic} · ${typeNames[question.type] ?? '题目'}`
                  : `${topic?.questions ?? 0} 道题 · ${topic?.samples ?? 0} 条有效评分`}</p>
              <dl className="analysis-reading">
                <Metric label={band ? '本分段人数' : topic ? '加权得分率' : '平均得分率'}
                  value={band ? `${band.count} 人` : percentText(progress)} />
                <Metric label={band ? '占已出分比例' : topic ? '实得 / 可得总分' : '平均分 / 满分'}
                  value={band ? percentText(progress) : topic ? `${numberText(topic.earned)} / ${numberText(topic.possible)}`
                    : `${numberText(question?.average ?? null)} / ${numberText(question?.maximum ?? null)}`} />
              </dl>
              {progress != null && <div className="analysis-comparison" aria-hidden="true">
                <span style={{ width: `${progress}%` }} />
                {mean != null && <i style={{ left: `${mean}%` }} />}
              </div>}
              <p className="analysis-muted analysis-benchmark">
                {band ? `及格 ${band.passed} 人 · 未及格 ${band.count - band.passed} 人`
                  : mean != null ? `整卷均值 ${percentText(mean)}${gap}` : '暂无有效评分'}
              </p>
            </div>
            {question && <div className="analysis-mix">
              <div className="analysis-mix-heading"><h4>评分构成</h4><span className="analysis-muted">{question.samples} 份有效评分</span></div>
              {question.samples > 0 && <div className="analysis-mix-track" aria-hidden="true">
                {scoreParts.map(part => <span key={part.key} style={{ width: `${100 * question[part.key] / question.samples}%`, background: part.color }} />)}
              </div>}
              <dl className="analysis-mix-counts">
                {scoreParts.map(part => <div key={part.key}>
                  <dt><i style={{ background: part.color }} aria-hidden="true" />{part.label}</dt><dd>{question[part.key]} 人</dd>
                </div>)}
              </dl>
              {summary.graded > question.samples && <p className="analysis-muted">另有 {summary.graded - question.samples} 份答卷无可核对的本题评分。</p>}
            </div>}
            {topic?.lowestQuestionId != null && <button type="button" className="ghost-button analysis-topic-link"
              onClick={() => inspectQuestion(topic.lowestQuestionId!)}>查看该考点最低得分题</button>}
          </>}
        </section>
        {lowest.length > 0 && <section className="panel analysis-low">
          <h3>得分率最低的题</h3>
          <ol>{lowest.map(item => <li key={item.id}>
            <button type="button" aria-current={item.id === question?.id ? 'true' : undefined} onClick={() => inspectQuestion(item.id)}>
              <span>Q{item.number}</span><span>{item.title}</span><strong>{percentText(item.rate)}</strong>
            </button>
          </li>)}</ol>
        </section>}
      </aside>
    </div>
  </>;
}

function Metric({ label, value, note }: { label: string; value: string; note?: string }) {
  return <div><dt>{label}</dt><dd>{value}{note && <small>{note}</small>}</dd></div>;
}
