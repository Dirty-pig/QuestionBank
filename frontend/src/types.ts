export interface RoleLike {
  authority?: string;
  name?: string;
}

export interface UserProfile {
  id: number;
  username: string;
  truename?: string;
  email?: string;
  phone?: string;
  department?: string;
  fieldId?: number;
  fieldName?: string;
  enabled?: string;
  roleListStack?: RoleLike[];
}

export interface AuthUser {
  authorities?: string[];
  userid: number;
  username: string;
  trueName?: string;
  rolesName?: string;
  enabled?: string;
  fieldId?: number;
  fieldName?: string;
  email?: string;
  lastLoginTime?: string;
  loginTime?: string;
  profile?: UserProfile;
}

export interface AuthState {
  authenticated: boolean;
  user: AuthUser | null;
  activeExamPaperId?: number;
}

export interface LegacyMessage<T = unknown> {
  result: string;
  generatedId?: number;
  messageInfo?: string;
  object?: T;
}

export interface DepartmentItem {
  id: number;
  name: string;
  memberCount: number;
}

export interface PracticeCatalog {
  banks: { fieldId: number; fieldName: string }[];
  stages: { stageId: number; stageName: string }[];
  items: QuestionImproveResult[];
}

export interface QuestionImproveResult {
  questionPointId: number;
  questionPointName: string;
  questionTypeId: number;
  questionTypeName: string;
  amount: number;
  rightTimes: number;
  wrongTimes: number;
}

export interface ExamPaper {
  id: number;
  name: string;
  summary?: string;
  duration: number;
  pass_point: number;
  total_point: number;
  scaledScore?: boolean;
  aiGrading?: boolean;
  initialPassPercent?: number | null;
  paper_type: string;
  status: number;
  creator?: string;
  content?: string;
  answer_sheet?: string;
  create_time?: string;
}

export interface StudentExamPaper extends ExamPaper {
  examState: 'not_started' | 'returned' | 'not_open' | 'closed' | 'in_progress' | 'collecting' | 'pending' | 'complete';
  gradingStatus: string;
}

export interface QuestionListItem {
  creatorName?: string;
  id: number;
  name?: string;
  creator?: string;
  create_time?: string;
  question_type_id?: number;
  questionTypeName?: string;
  points?: number;
  fieldName?: string;
  referenceName?: string;
  examingPoint?: string;
  keyword?: string;
  analysis?: string;
  categoryL1?: string;
  categoryL2?: string;
  categoryL3?: string;
}

export interface PracticeQuestion {
  question: {
    questionId: number;
    questionTypeId: number;
    knowledgePointId: number;
    pointName: string;
    questionPoint: number;
  };
  html: string;
}

export interface HomePayload {
  practiceQuestionCount: number;
  wrongQuestionCount: number;
  wrongGroups: Array<{ pointId: number; pointName: string; amount: number }>;
  recentExams: Array<{ histId: number; examPaperId: number; paperName: string; pointGet: number | null; scaledScore?: boolean; submitTime: string }>;

  classifyMap: Record<string, QuestionImproveResult[]>;
  wrongKnowledgeMap: Record<string, Record<string, number>>;
  historypaper: ExamPaper[];
  practicepaper: ExamPaper[];
  expertpaper: ExamPaper[];
  user: AuthUser | null;
}

export interface QuestionListPayload {
  filters: {
    fieldId: number;
    knowledge: number;
    questionType: number;
    answerStageId: number;
    categoryL1: string;
    categoryL2: string;
    searchParam: string;
  };
  items: QuestionListItem[];
  fieldList: Array<{ fieldId: number; fieldName: string; state: boolean }>;
  knowledgeList: Array<{ pointId: number; pointName: string; fieldId: number; state: number }>;
  questionTypeList: Array<{ id: number; name: string }>;
  answerStageList: Array<{ stageId: number; stageName: string }>;
  page: {
    pageNo: number;
    pageSize: number;
    totalPage: number;
    totalRecord: number;
  };
}

export interface PageInfo {
  pageNo: number;
  pageSize: number;
  totalPage: number;
  totalRecord: number;
}

export interface StudentAnalysisItem {
  pointId: number;
  pointName: string;
  amount: number;
  rightTimes: number;
  wrongTimes: number;
  finishRate: number;
  rightRate: number;
}

export interface StudentAnalysisStageTypeItem {
  questionTypeId: number;
  questionTypeName: string;
  restAmount: number;
  rightAmount: number;
  wrongAmount: number;
}

export interface StudentAnalysisStageItem {
  knowledgePointId: number;
  knowledgePointName: string;
  typeAnalysis: StudentAnalysisStageTypeItem[];
  finishRate: number;
}

export interface StudentAnalysisPayload {
  lastLoginTime: string | null;
  kparl: StudentAnalysisItem[];
  labels: string;
  finishrate: string;
  correctrate: string;
  answerStageAnalysisList: StudentAnalysisStageItem[];
}

export interface ExamHistoryItem {
  histId: number;
  examPaperId: number;
  paperName: string;
  duration: number;
  pointGet: number | null;
  scaledScore?: boolean;
  createTime?: string | null;
  submitTime?: string | null;
}

export interface StudentExamHistoryPayload {
  items: ExamHistoryItem[];
  page: PageInfo;
}

export interface AdminFieldItem {
  fieldId: number;
  fieldName: string;
  memo?: string;
  state?: boolean;
  removeable?: boolean;
}

export interface AdminPointItem {
  pointId: number;
  pointName: string;
  fieldId: number;
  fieldName?: string;
  memo?: string;
  state?: number;
  removeable?: boolean;
}

export interface AdminAnswerStageItem {
  stageId: number;
  stageName: string;
  createTime?: string | null;
  creator?: number;
  memo?: string;
  state?: number;
  removeable?: boolean;
}

export interface QuestionContentPayload {
  title?: string;
  titleImg?: string;
  choiceList?: Record<string, string>;
  choiceImgList?: Record<string, string>;
}

export interface AdminQuestionEditValues {
  version: number;
  points: number;
  difficulty: number;
  answer?: string | null;
  analysis?: string | null;
  categoryL1?: string | null;
  categoryL2?: string | null;
  stageName?: string | null;
  categoryL3?: string | null;
  authorName?: string | null;
  sourceGroup?: string | null;
  questionContent: QuestionContentPayload;
}

export interface AdminQuestionEditPayload {
  questionId: number;
  questionTypeId: number;
  values: AdminQuestionEditValues;
}

export interface AdminQuestionDetailItem {
  id: number;
  name?: string;
  content?: string;
  question_type_id?: number;
  questionTypeName?: string;
  points?: number;
  fieldName?: string;
  pointList?: number[];
  answerStageId?: number;
  answer?: string;
  analysis?: string;
  referenceName?: string;
  examingPoint?: string;
  keyword?: string;
  categoryL1?: string;
  categoryL2?: string;
  categoryL3?: string;
  authorName?: string;
  sourceGroup?: string;
  scoreRule?: string;
  questionContent?: QuestionContentPayload;
}

export interface AdminQuestionDetailPayload {
  question: AdminQuestionDetailItem;
  pointList: Array<{ pointId: number; pointName: string }>;
  fieldList: Array<{ fieldId: number; fieldName: string }>;
  questionTypeList: Array<{ id: number; name: string }>;
  answerStageList: Array<{ stageId: number; stageName: string }>;
}

export interface AdminQuestionAnswerStagePayload {
  object?: { stageId: number; stageName?: string } | null;
}

export interface StudentSettingPayload {
  user: UserProfile | null;
}

export interface AdminExamPaperDetailPayload {
  paper: ExamPaper | null;
}

export interface RenderedQuestion {
  questionId: number;
  content: string;
  answer: string;
  analysis: string;
  questionTypeId: number;
  referenceName?: string;
  pointName?: string;
  fieldName?: string;
  questionPoint: number;
  examingPoint?: string;
  knowledgePointId: number;
}

export interface RenderedQuestionItem {
  question: RenderedQuestion;
  html: string;
}

export interface AdminExamPaperContentPayload {
  paper: ExamPaper | null;
  items: RenderedQuestionItem[];
}

export interface AdminUserItem {
  id: number;
  username: string;
  truename?: string;
  email?: string;
  phone?: string;
  enabled?: string;
  creator?: string;
  fieldId?: number;
  fieldName?: string;
  department?: string;
  create_date?: string;
}

export interface AdminListPayload<T> {
  items: T[];
  page: PageInfo;
}

export interface AdminSystemConfigPayload {
  backupSupported: boolean;
  backupMessage: string;
  adminCount: number;
  admins: AdminUserItem[];
  page: PageInfo;
}

export interface PracticePayload {
  practiceName: string;
  fieldName: string;
  questionTypeName: string;
  knowledgePointId?: number;
  answerStageId?: number;
  questionTypeId: number;
  amount: number;
  finishedQuestionIds?: number[];
  items: PracticeQuestion[];
}

export interface ExamPayload {
  paper: ExamPaper;
  examHistoryId: number;
  examPaperId: number;
  durationSeconds: number;
  items: PracticeQuestion[];
  serverNow: number;
  deadline: number;
  revision: number;
  submitted: boolean;
  draftAnswers: Record<number, AnswerSheetItemPayload>;
}

export interface ExamDraftResult {
  result: string;
  revision: number;
  submitted: boolean;
  savedAt: number;
  serverNow: number;
  deadline: number;
}

export interface PracticeSubmitResponse {
  result: string;
  messageInfo?: string;
  isRight?: boolean | null;
  questionId?: number;
}

export interface CommentItem {
  commentId: number;
  questionId: number;
  indexId: number;
  userId: number;
  username: string;
  contentMsg: string;
  quotoId: number;
  reId: number;
  createTime?: string;
}

export interface CommentListPayload {
  comments: CommentItem[];
  size: number;
}

export interface AnswerSheetItemPayload {
  question_type_id: number;
  answer: string;
  point: number;
  images?: string[];
}

export interface GradeCounts {
  total: number;
  right: number;
  partial: number;
  wrong: number;
  pending: number;
  unrecorded: number;
}

interface ExamScoreDisplay {
  scaledScore?: boolean;
  scoreMax?: number;
  rawPointGet?: number | null;
  rawTotal?: number;
  passPercent?: number | null;
}

export interface ExamResultPayload extends ExamScoreDisplay {
  gradingStatus?: string;
  result?: string;
  messageInfo?: string;
  examPaperId: number;
  submitted: boolean;
  pointGet: number | null;
  passed: boolean;
  total: number;
  right: number;
  wrong: number;
  partial?: number;
  pending?: number;
  unrecorded?: number;
  statistics?: GradeCounts;
  createTime?: string | null;
  submitTime?: string | null;
  paper: ExamPaper;
  knowledgeStats: Record<string, { sum: number; rightTimes: number; wrongTimes: number;
    partialTimes?: number; pendingTimes?: number; unrecordedTimes?: number }>
  answer: Record<string, boolean>;
}

export interface ExamReportItem {
  question: PracticeQuestion['question'];
  answerSheetItem: AnswerSheetItemPayload | null;
  html: string;
  score?: { earned: number | null; maximum: number; status: 'graded' | 'pending' | 'unrecorded' };
}

export interface ExamReportPayload extends ExamScoreDisplay {
  historyId?: number;
  feedback?: import('./components/AiGrading').Feedback;
  examPaperId: number;
  submitted: boolean;
  gradingStatus?: string;
  pointGet?: number | null;
  passed?: boolean;
  statistics?: GradeCounts;
  knowledgeStats?: Record<string, GradeCounts>;
  items: ExamReportItem[];
}

export interface UserCenterStatistic {
  pointId: number;
  pointName: string;
  amount: number;
  rightTimes: number;
  wrongTimes: number;
  finishRate: number;
  rightRate: number;
}

export interface UserCenterTypeAnalysis {
  questionTypeId: number;
  questionTypeName: string;
  restAmount: number;
  rightAmount: number;
  wrongAmount: number;
}

export interface UserCenterStageAnalysis {
  knowledgePointId: number;
  knowledgePointName: string;
  typeAnalysis: UserCenterTypeAnalysis[];
  finishRate: number;
}

export interface PracticeGroup {
  name: string;
  total: number;
  attempts: number;
  once: number;
  twice: number;
  more: number;
  types: PracticeGroup[];
}

export interface UserCenterPayload {
  trueName?: string | null;
  username: string | null;
  email: string | null;
  field: string | null;
  lastLoginTime: string | null;
  practice: { overview: PracticeGroup; points: PracticeGroup[]; stages: PracticeGroup[] };
}

export interface ExamPaperCreatePayload {
  paperName: string;
  questionTypeNum?: Record<string, number>;
  questionTypePoint?: Record<string, number>;
  questionKnowledgePointRate?: Record<string, number>;
  paperDifficulty?: number;
  passPoint: number;
  time: number;
  paperPoint: number;
  paperType: string;
  scaledScore?: boolean;
  aiGrading?: boolean;
}

export interface WrongQuestionItem {
  questionId: number; title: string; pointId: number; pointName: string; typeId: number; typeName: string;
}
export interface WrongQuestionPagePayload {
  items: WrongQuestionItem[]; points: Array<{id: number; name: string}>;
  nextCursor: number; hasMore: boolean; pageSize: number;
}
export interface QuestionTrainingPayload extends PracticePayload {
  batchId?: string;
  nextCursor: number; hasMore: boolean; pageSize: number;
  results?: Record<number, TrainingFeedback>;
}

export interface TrainingFeedback {
  result: string; questionId: number; gradingStatus: 'auto' | 'self_review' | 'self_marked';
  isRight: boolean | null; inWrongQuestions: boolean; myAnswer: string;
  messageInfo?: string;
}

export interface CategoryField {fieldId:number;fieldName:string}
export interface CategoryAccess {userId:number;mode:'NONE'|'SELECTED'|'ALL';version:number;fields:CategoryField[]}
