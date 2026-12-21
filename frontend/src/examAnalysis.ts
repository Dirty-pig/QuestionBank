export interface ExamAnalysisBand {
  from: number; to: number; count: number; passed: number;
}
export interface ExamAnalysisQuestion {
  id: number; number: number; title: string; type: number; topic: string; maximum: number;
  samples: number; zero: number; partial: number; full: number; average: number | null; rate: number | null;
}
export interface ExamAnalysisTopic {
  label: string; questions: number; samples: number; earned: number; possible: number;
  rate: number | null; lowestQuestionId: number | null;
}
export interface ExamAnalysis {
  paper: { name: string; scaledScore: boolean; total: number | null; passRate: number | null };
  summary: {
    assigned: number | null; submitted: number; graded: number; pending: number; unavailable: number;
    indexing: number; passed: number; mean: number | null; median: number | null; meanRate: number | null;
  };
  bands: ExamAnalysisBand[];
  questions: ExamAnalysisQuestion[];
  topics: ExamAnalysisTopic[];
}
export type AnalysisView = 'bands' | 'questions' | 'composition' | 'topics';
export const views = {
  bands: { label: '成绩分布', title: '成绩分布', note: '按卷面得分率分段', detail: '分段分析' },
  questions: { label: '逐题得分', title: '逐题平均得分率', note: '按卷面顺序 · 得分率按该题满分折算', detail: '试题分析' },
  composition: { label: '得分构成', title: '各题得分构成', note: '按各题有效评分人数计算比例', detail: '试题分析' },
  topics: { label: '考点排名', title: '考点得分率排名', note: '同一考点的各题按满分加权', detail: '考点分析' },
} satisfies Record<AnalysisView, { label: string; title: string; note: string; detail: string }>;

export const questionView = (view: AnalysisView) => view === 'questions' || view === 'composition';
export const numberText = (value: number | null) => value == null ? '—' : numberFormat.format(value);
export const percentText = (value: number | null) => value == null ? '—' : numberText(value) + '%';
export const bandText = (row: ExamAnalysisBand) => `${row.from}–${row.to === 100 ? '' : '<'}${row.to}%`;
const numberFormat = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 });

export const scoreParts = [
  { key: 'zero', label: '0 分', color: '#77879b' },
  { key: 'partial', label: '部分得分', color: '#e94a16' },
  { key: 'full', label: '满分', color: '#16756f' },
] as const;
