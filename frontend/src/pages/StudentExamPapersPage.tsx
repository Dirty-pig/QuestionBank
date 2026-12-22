import { Link, useSearchParams } from 'react-router-dom';
import { useAuth } from '../App';
import { StudentExamAction, studentExamStates, useStudentExamEntries } from '../components/StudentExamEntries';
import { isAdmin } from '../permissions';
import type { StudentExamPaper } from '../types';

const stateDescriptions: Record<StudentExamPaper['examState'], string> = {
  not_started: '请在规定时间内完成作答并提交。',
  returned: '管理员已退回答卷。重新进入可修改原来的答案和附件，从上次交卷的剩余时间继续倒计时。',
  not_open: '考试尚未开放，请在开放后进入作答。',
  closed: '考试已截止，无法再进入作答。',
  in_progress: '已开始本场考试，可继续作答并提交。',
  collecting: '作答时间已到，系统正在收卷，请稍后查看答卷。',
  pending: '已交卷，等待人工批阅，可查看本次答卷。',
  complete: '已交卷，可查看本次作答及评分。',
};

export function StudentExamPapersPage() {
  const auth = useAuth();
  const [searchParams] = useSearchParams();
  const requestedType = Number(searchParams.get('paperType') || 0);
  const paperType = [1, 2, 3].includes(requestedType) ? requestedType : 0;
  const title = ['参加考试', '随机组卷', '模拟试卷', '专家试卷'][paperType];
  const { papers, error, retry } = useStudentExamEntries(paperType);
  return <section className="panel page-stack">
    <div className="panel-heading"><h2>{title}</h2>
      <div className="secondary-actions"><Link className="ghost-button" to="/home">返回工作台</Link>
        {isAdmin(auth.user) ? <Link className="ghost-button" to="/admin/exam-papers">管理试卷</Link> : null}
      </div>
    </div>
    <p>未参加的考试可进入作答，作答中可继续答题，交卷后可查看自己的答卷及评分。</p>
    {error ? <div className="error-banner" role="alert">{error} <button type="button" className="ghost-button" onClick={retry}>重新加载</button></div> : papers === null ? <p>正在加载试卷...</p> :
      papers.length === 0 ? <div className="status-note">
        <h3>现在没有试卷，敬请期待。</h3>
        <p>管理员创建试卷、配置题目并上线后，会显示在这里。</p>
        {isAdmin(auth.user) ? <Link className="primary-button" to="/admin/exam-papers/new">创建试卷</Link> : <p>请联系管理员发布考试。</p>}
      </div> : <div className="paper-grid">{papers.map((paper) => {
        const submitted = paper.examState === 'pending' || paper.examState === 'complete';
        return <article className="paper-card" key={paper.id}>
          <div className="panel-heading"><h3>{paper.name}</h3>
            <span className={'paper-state ' + (paper.examState === 'in_progress' ? 'state-running' : submitted ? 'state-expired' : 'state-draft')}>
              {studentExamStates[paper.examState].label}
            </span>
          </div>
          <p>{paper.examState === 'not_started' && paper.summary ? paper.summary : stateDescriptions[paper.examState]}</p>
          <p>时长 {paper.duration} 分钟 · 总分 {paper.total_point}</p>
          <StudentExamAction paper={paper} />
        </article>;
      })}</div>}
  </section>;
}
