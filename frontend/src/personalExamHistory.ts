export interface PersonalExam {
  historyId: number;
  paperId: number;
  name: string;
  paperType: string;
  submittedAt: string;
  status: 'passed' | 'failed' | 'pending' | 'unavailable';
  scaled: boolean;
  grade: number | null;
  raw: number | null;
  maximum: number | null;
  passRate: number | null;
  rate: number | null;
}

export interface PersonalExamTopic {
  name: string;
  earned: number;
  maximum: number;
  missed: number;
  lossRate: number;
  exams: number;
  lossExams: number;
}

export interface PersonalExamHistory {
  items: PersonalExam[];
  page: number;
  pages: number;
  total: number;
  suggested: PersonalExam | null;
}

export interface PersonalExamReport {
  entry: PersonalExam;
  topics: PersonalExamTopic[];
  missingQuestions: number;
  answerAvailable: boolean;
}

export interface PersonalExamTrends {
  exams: PersonalExam[];
  topics: PersonalExamTopic[];
  limit: number;
}

export const paperTypes = { '1': '随机试卷', '2': '模拟考试', '3': '专家试卷' } as const;
export type PaperType = keyof typeof paperTypes;
export const isPaperType = (type: string | null | undefined): type is PaperType =>
  type != null && Object.prototype.hasOwnProperty.call(paperTypes, type);
export const gradeLabels: Record<PersonalExam['status'], string> = {
  passed: '已及格', failed: '未及格', pending: '待批阅', unavailable: '成绩待核',
};
const numbers = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 2 });
export const pointText = (value: number | null) => value == null ? '—' : numbers.format(value);
export const rateText = (value: number | null) => value == null ? '—' : pointText(value) + '%';
const timeZone = 'Asia/Shanghai';
const short = new Intl.DateTimeFormat('zh-CN', { month: '2-digit', day: '2-digit', timeZone });
const full = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone });
export const examDate = (value: string | number, abbreviated = false) =>
  (abbreviated ? short : full).format(new Date(value));
