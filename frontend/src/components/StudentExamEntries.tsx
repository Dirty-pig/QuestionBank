import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { fetchStudentExamPapers } from '../api';
import type { StudentExamPaper } from '../types';

type ExamState = StudentExamPaper['examState'];

export const studentExamStates: Record<ExamState, {
  priority: number; label: string; action: string; destination: 'exam' | 'exam-report' | null;
}> = {
  in_progress: { priority: 0, label: '作答中', action: '继续答题', destination: 'exam' },
  returned: { priority: 1, label: '已退回 · 待修改', action: '修改答卷', destination: 'exam' },
  not_started: { priority: 1, label: '未参加', action: '进入考试', destination: 'exam' },
  not_open: { priority: 2, label: '尚未开放', action: '尚未开放', destination: null },
  pending: { priority: 3, label: '已交卷 · 待批阅', action: '查看答卷', destination: 'exam-report' },
  complete: { priority: 4, label: '已完成', action: '查看答卷', destination: 'exam-report' },
  collecting: { priority: 5, label: '正在收卷', action: '正在收卷', destination: null },
  closed: { priority: 6, label: '已截止', action: '已截止', destination: null },
};

export function canAnswerExam(paper: StudentExamPaper) {
  return studentExamStates[paper.examState].destination === 'exam';
}

export function StudentExamAction({ paper }: { paper: StudentExamPaper }) {
  const { action, destination } = studentExamStates[paper.examState];
  if (!destination) return <button type="button" className="ghost-button" disabled>{action}</button>;
  return <Link className={canAnswerExam(paper) ? 'primary-button' : 'ghost-button'}
    to={`/student/${destination}/${paper.id}`}>{action}</Link>;
}

export function useStudentExamEntries(paperType: number) {
  const [papers, setPapers] = useState<StudentExamPaper[] | null>(null);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);

  useEffect(() => {
    let controller: AbortController | null = null;
    setPapers(null);
    setError('');
    const refresh = () => {
      if (document.visibilityState !== 'visible') return;
      controller?.abort();
      controller = new AbortController();
      const { signal } = controller;
      void fetchStudentExamPapers(paperType, signal).then(({ items }) => {
        if (signal.aborted) return;
        setPapers([...items].sort((a, b) => studentExamStates[a.examState].priority - studentExamStates[b.examState].priority));
        setError('');
      }).catch((reason) => {
        if (!signal.aborted) setError(reason instanceof Error ? reason.message : '试卷加载失败');
      });
    };
    refresh();
    const timer = window.setInterval(refresh, 30_000);
    window.addEventListener('focus', refresh);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      controller?.abort();
      window.clearInterval(timer);
      window.removeEventListener('focus', refresh);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [paperType, reload]);

  return { papers, error, retry: () => setReload((key) => key + 1) };
}
