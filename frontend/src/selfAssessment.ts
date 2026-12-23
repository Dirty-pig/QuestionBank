export interface SelfAssessmentBank {
  fieldId: number;
  name: string;
  questionCount: number;
}
export interface SelfAssessmentAttempt {
  id: number;
  stageId: number;
  fieldId: number;
  bankName: string;
  banks: Array<{ fieldId: number; name: string }>;
  createdAt: number;
  submittedAt: number | null;
  totalPoints: number;
  earnedPoints: number | null;
  passed: boolean;
}
export interface SelfAssessmentApplication {
  id: number;
  userId: number;
  memberName: string;
  email?: string;
  stageId: number;
  stageName: string;
  status: 'pending' | 'approved' | 'rejected';
  paperId: number | null;
  paperName: string | null;
  requestedAt: number;
  reviewedAt: number | null;
  reviewNote: string | null;
}
export interface SelfAssessmentOverview {
  stages: Array<{
    id: number;
    name: string;
    banks: SelfAssessmentBank[];
    passCount: number;
    markedQuestionCount: number;
    active: SelfAssessmentAttempt | null;
    application: SelfAssessmentApplication | null;
  }>;
  recent: SelfAssessmentAttempt[];
  passesRequired: number;
}
export interface SelfAssessmentSheet {
  attempt: SelfAssessmentAttempt;
  revision: number;
  feedback: import('./components/AiGrading').Feedback | null;
  items: Array<{
    question: { questionId: number; questionTypeId: number; questionPoint: number };
    html: string;
    outcome: 'correct' | 'wrong' | 'blank' | 'partial' | null;
    referenceAnswer?: string;
    analysis?: string;
    earnedPoints: number | null;
    reviewMarked: boolean;
  }>;
  answers: Record<number, string>;
  sourceCounts: Partial<Record<'new' | 'wrong' | 'revisit', number>>;
}
export interface SelfAssessmentApplicationPage {
  items: SelfAssessmentApplication[];
  page: number;
  totalPages: number;
}
export interface SelfAssessmentFormalPaper {
  id: number;
  name: string;
  status: number;
  stageId: number | null;
}

export const applicationStatus = { pending: '待审核', approved: '已通过', rejected: '未通过' } as const;
export const assessmentDate = new Intl.DateTimeFormat('zh-CN', {
  dateStyle: 'short',
  timeStyle: 'short',
  timeZone: 'Asia/Shanghai',
});
