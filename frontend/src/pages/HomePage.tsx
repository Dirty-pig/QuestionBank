import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { fetchHome } from '../api';
import { canAnswerExam, StudentExamAction, studentExamStates, useStudentExamEntries } from '../components/StudentExamEntries';
import { displayAccount } from '../identity';
import type { HomePayload } from '../types';

const examCategories = ['全部', '随机试卷', '模拟试卷', '专家试卷'];

function WorkbenchIcon({ kind }: { kind: 'book' | 'wrong' | 'paper' }) {
  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {kind === 'book' ? <><path d="M12 5c-3-2-7-2-9-1v15c3-1 6-1 9 1 3-2 6-2 9-1V4c-2-1-6-1-9 1Z" /><path d="M12 5v15" /></> :
      <><path d="M14 3H5v18h14V8l-5-5Z" /><path d="M14 3v5h5M8 11h5" />{kind === 'wrong' ? <path d="m9 15 5 4m0-4-5 4" /> : <path d="M8 15h7M8 18h5" />}</>}
  </svg>;
}

export function HomePage() {
  const navigate = useNavigate();
  const [payload, setPayload] = useState<HomePayload | null>(null);
  const [error, setError] = useState('');
  const [paperType, setPaperType] = useState(0);
  const [reloadKey, setReloadKey] = useState(0);
  const { papers: allPapers, error: examError, retry: retryExams } = useStudentExamEntries(0);

  useEffect(() => {
    let active = true;
    setError('');
    fetchHome().then((data) => { if (active) setPayload(data); })
      .catch((reason) => { if (active) setError(reason instanceof Error ? reason.message : '工作台加载失败'); });
    return () => { active = false; };
  }, [reloadKey]);

  if (error) return <section className="panel"><div className="error-banner" role="alert">{error}</div>
    <button className="ghost-button" type="button" onClick={() => setReloadKey((key) => key + 1)}>重新加载</button></section>;
  if (!payload) return <div className="page-state" role="status">正在加载工作台...</div>;

  const papers = paperType === 0 ? allPapers : allPapers?.filter((paper) => Number(paper.paper_type) === paperType);
  const name = payload.user?.profile?.truename?.trim() || payload.user?.trueName?.trim()
    || displayAccount(payload.user?.username || '') || '学员';
  const examUrl = `/student/exam-papers?paperType=${paperType}`;
  const metrics = [
    { kind: 'book' as const, title: '可练习题目', value: payload.practiceQuestionCount, description: '当前练习范围内的题目' },
    { kind: 'wrong' as const, title: '错题数量', value: payload.wrongQuestionCount, description: '按当前答题记录统计' },
    { kind: 'paper' as const, title: '可参加考试', value: examError ? '—' : allPapers?.filter(canAnswerExam).length ?? '—', description: '当前可开始或继续作答' },
  ];

  return <div className="workbench page-stack">
    <section className="panel workbench-welcome">
      <div><p className="workbench-eyebrow">学习工作台</p><h2>你好，{name}</h2><p>从练习开始，逐步检验学习成果。</p></div>
      <Link className="primary-button" to="/student/practice"><span aria-hidden="true">▷</span> 开始练习</Link>
    </section>

    <div className="workbench-metrics" aria-label="学习概况">
      {metrics.map((metric) => <article className="panel workbench-metric" key={metric.kind}>
        <span className={`workbench-icon ${metric.kind}`}><WorkbenchIcon kind={metric.kind} /></span>
        <div><h3>{metric.title}</h3><strong>{metric.value}</strong><p>{metric.description}</p></div>
      </article>)}
    </div>

    <div className="workbench-columns">
      <section className="panel workbench-practice">
        <div className="panel-heading"><h2>日常练习</h2><span>巩固知识，查漏补缺</span></div>
        <div className="workbench-practice-grid">
          <article className="workbench-practice-card" onDoubleClick={event => {if (!(event.target as HTMLElement).closest('a,button')) navigate('/student/practice');}}>
            <span className="workbench-icon book"><WorkbenchIcon kind="book" /></span>
            <h3><Link to="/student/practice">分类练习 ↗</Link></h3><p>{payload.practiceQuestionCount > 0 ? '按知识类选择题目，巩固学习内容。' : '暂无可练习题目，发布后可在这里选择。'}</p>
            <Link className="ghost-button" to="/student/question-training?source=practice">开始分类训练</Link>
          </article>
          <article className="workbench-practice-card" onDoubleClick={event => {if (!(event.target as HTMLElement).closest('a,button')) navigate('/student/analysis');}}>
            <span className="workbench-icon wrong"><WorkbenchIcon kind="wrong" /></span>
            <h3><Link to="/student/analysis">错题复习 ↗</Link></h3><p>{payload.wrongQuestionCount > 0 ? `${payload.wrongQuestionCount} 道错题可复习，按知识类逐步巩固。` : '当前没有可复习错题，练习答错后会在这里汇总。'}</p>
            <Link className="ghost-button" to="/student/question-training?source=wrong">开始错题训练</Link>
          </article>
        </div>

      </section>

      <section className="panel workbench-exams">
        <div className="panel-heading"><h2>考试测评</h2>{papers && !examError && <span>{papers.filter(canAnswerExam).length} 份可作答</span>}</div>
        <div className="workbench-filters" role="group" aria-label="试卷分类">
          {examCategories.map((name, index) =>
            <button key={name} type="button" aria-pressed={paperType === index} onClick={() => setPaperType(index)}>
              {name}</button>)}
        </div>
        <div className="workbench-paper-list">
          {examError ? <div className="error-banner" role="alert">{examError} <button type="button" className="ghost-button" onClick={retryExams}>重新加载</button></div> :
          !papers ? <p className="page-state" role="status">正在加载试卷…</p> :
          papers.length === 0 ? <div className="workbench-empty" role="status"><WorkbenchIcon kind="paper" />
            <strong>{paperType === 0 ? '暂无考试' : '该分类暂无考试'}</strong></div> :
            papers.slice(0, 2).map((paper) => <article key={paper.id} className="workbench-paper">
              <span className="workbench-icon paper"><WorkbenchIcon kind="paper" /></span>
              <div><h3>{paper.name}</h3><p>{paper.duration} 分钟 · 总分 {paper.total_point} 分 · {studentExamStates[paper.examState].label}</p></div>
              <StudentExamAction paper={paper} />
            </article>)}
        </div>
        <Link className="workbench-more" to={examUrl}>查看{paperType === 0 ? '全部考试' : examCategories[paperType]} →</Link>
      </section>
    </div>

    <section className="panel workbench-recent">
      <div className="panel-heading"><h2>最近考试</h2><Link className="workbench-more" to="/student/exam-history">查看全部记录 →</Link></div>
      {payload.recentExams.length === 0 ? <div className="workbench-empty workbench-empty-inline" role="status"><strong>还没有已提交的考试记录</strong><p>完成考试后，可在这里查看成绩与报告。</p></div> :
        <div className="table-shell"><table className="data-table"><thead><tr><th>试卷名称</th><th>提交时间（北京时间）</th><th>成绩</th><th>操作</th></tr></thead>
          <tbody>{payload.recentExams.map((exam) => <tr key={exam.histId}><td>{exam.paperName}</td><td>{exam.submitTime}</td><td><strong>{exam.pointGet == null ? '待批阅' : exam.scaledScore ? `${exam.pointGet} / 100` : `${exam.pointGet} 分`}</strong></td><td>
            <Link className="workbench-more" to={`/student/exam-report/${exam.examPaperId}`}>查看报告</Link></td></tr>)}</tbody>
        </table></div>}
    </section>
  </div>;
}
