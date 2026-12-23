import type {
  AnswerSheetItemPayload,
  AdminExamPaperDetailPayload,
  AdminExamPaperContentPayload,
  AdminQuestionAnswerStagePayload,
  AdminQuestionDetailPayload,
  AdminSystemConfigPayload,
  AuthState,
  AdminAnswerStageItem,
  AdminFieldItem,
  AdminListPayload,
  AdminPointItem,
  AdminUserItem,
  ExamPaper,
  ExamPaperCreatePayload,
  ExamReportPayload,
  ExamResultPayload,
  HomePayload,
  LegacyMessage,
  QuestionListPayload,
  PracticeCatalog,
  ExamPayload,
  CommentListPayload,
  PracticePayload,
  RenderedQuestion,
  StudentAnalysisPayload,
  StudentExamHistoryPayload,
  StudentExamPaper,
  StudentSettingPayload,
  UserCenterPayload,
  PracticeSubmitResponse,
} from './types';

const apiBaseUrl = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/, '');
let authEpoch = 0;

export class ApiError extends Error {
  constructor(message: string, public readonly status: number) { super(message); }
}

function expireSession(input: string, messageInfo: string | undefined, epoch: number, payload?: unknown) {
  if (epoch !== authEpoch || input === '/api/app/auth/login' || input === '/api/app/auth/register') return;
  const reason = typeof payload === 'object' && payload && 'reason' in payload ? payload.reason : undefined;
  window.dispatchEvent(new CustomEvent('auth-expired', { detail: { messageInfo, reason } }));
}

import type { AssemblyCategory, AssemblyConfig, AssemblyPreview, AssemblyCandidates, AssemblyStage } from './paperAssembly';
import type { ExamAnalysis } from './examAnalysis';
import type { PersonalExamHistory, PersonalExamReport, PersonalExamTrends } from './personalExamHistory';
export const fetchExamAnalysis = (paperId: number, signal?: AbortSignal) =>
  request<ExamAnalysis>(`/api/app/admin/exam-management/${paperId}/analysis`, { signal });
export const fetchAssemblyCategories = () => request<AssemblyCategory[]>('/api/app/admin/paper-assembly/categories');
export const fetchAssemblyStages = () => request<AssemblyStage[]>('/api/app/admin/paper-assembly/stages');
export const generateAssembly = (config: AssemblyConfig) => assemblyPost<AssemblyPreview>('generate', config);
export const editAssembly = (edit: { generationId: string; revision: number; questionId: number; replacementId?: number; fingerprint?: string; score?: number }) => assemblyPost<AssemblyPreview>('edit', edit);
export const saveAssembly = (generationId: string, revision: number, ignoreRatioWarning = false) =>
  assemblyPost<LegacyMessage>('save', { generationId, revision, ignoreRatioWarning });
export const fetchAssemblyCandidates = (id: string, questionId: number, differentScore: boolean, search: string, page: number, signal?: AbortSignal) =>
  request<AssemblyCandidates>(`/api/app/admin/paper-assembly/${encodeURIComponent(id)}/candidates?${new URLSearchParams({ questionId: String(questionId), differentScore: String(differentScore), search, page: String(page) })}`, { signal });
async function assemblyPost<T>(action: string, payload: unknown): Promise<T> {
  return request<T>(`/api/app/admin/paper-assembly/${action}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload) });
}

function resolveUrl(input: string): string {
  if (/^https?:\/\//i.test(input) || !apiBaseUrl) {
    return input;
  }
  if (input.startsWith('/')) {
    return `${apiBaseUrl}${input}`;
  }
  return `${apiBaseUrl}/${input}`;
}

async function parseResponse<T>(response: Response): Promise<T> {
  const contentType = response.headers.get('content-type') || '';
  if (contentType.includes('application/json')) {
    return (await response.json()) as T;
  }
  return (await response.text()) as T;
}

export async function request<T>(input: string, init?: RequestInit): Promise<T> {
  const epoch = authEpoch;
  const response = await fetch(resolveUrl(input), {
    credentials: 'include',
    headers: {
      Accept: 'application/json',
      ...(init?.headers || {}),
    },
    ...init,
  });
  const payload = await parseResponse<T | LegacyMessage>(response);
  if (!response.ok) {
    const message = typeof payload === 'object' && payload && 'messageInfo' in payload
      ? (payload as LegacyMessage).messageInfo || (payload as LegacyMessage).result
      : response.status === 401 ? '登录已失效，请重新登录'
        : response.status === 403 ? '当前账号没有此操作权限' : `请求失败（${response.status}）`;
    if (response.status === 401) expireSession(input, message, epoch, payload);
    throw new ApiError(message || '请求失败', response.status);
  }
  return payload as T;
}

/**
 * 上传类接口：后端返回的是裸字符串（如文件路径），不是 JSON。
 * 必须按文本解析，否则 response.json() 会在路径文本首字符处抛 "not valid JSON"。
 */
async function requestText(input: string, init?: RequestInit): Promise<string> {
  const epoch = authEpoch;
  const response = await fetch(resolveUrl(input), {
    credentials: 'include',
    headers: {
      Accept: 'application/json',
      ...(init?.headers || {}),
    },
    ...init,
  });
  const payload = await response.text();
  if (!response.ok) {
    let message = payload;
    if (payload) {
      try {
        const parsed = JSON.parse(payload) as LegacyMessage;
        if (parsed && parsed.messageInfo) {
          message = parsed.messageInfo;
        }
      } catch {
        // 响应体不是 JSON，保持原文
      }
    }
    if (response.status === 401) expireSession(input, message || '登录已失效，请重新登录', epoch);
    throw new ApiError(message || `请求失败（${response.status}）`, response.status);
  }
  return payload;
}

export async function fetchMe(signal?: AbortSignal): Promise<AuthState> {
  return request<AuthState>('/api/app/auth/me', { signal });
}

export async function fetchDepartmentOptions(): Promise<{ departments: string[] }> {
  return request<{ departments: string[] }>('/api/app/auth/options');
}

export async function login(username: string, password: string): Promise<LegacyMessage<{ username: string }>> {
  const result = await request<LegacyMessage<{ username: string }>>('/api/app/auth/login', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json;charset=UTF-8',
    },
    body: JSON.stringify({ username, password }),
  });
  if (result.result === 'success') authEpoch++;
  return result;
}

export async function registerUser(payload: {
  truename: string;
  accountType?: 'member' | 'admin';
  registrationCode?: string;
  password: string;
  email: string;
  phone?: string;
  department?: string;
}): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/auth/register', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify({ ...payload, fieldId: 0 }),
  });
}

export async function logout(): Promise<void> {
  await request<LegacyMessage>('/api/app/auth/logout', { method: 'POST' });
}

export async function fetchHome(): Promise<HomePayload> {
  return request<HomePayload>('/api/app/home');
}

export async function fetchStudentExamPapers(paperType = 0, signal?: AbortSignal): Promise<{ items: StudentExamPaper[] }> {
  return request<{ items: StudentExamPaper[] }>(`/api/app/student/exam-papers?paperType=${paperType}`, { signal });
}

export async function fetchUserCenter(): Promise<UserCenterPayload> {
  return request<UserCenterPayload>('/api/app/student/user-center?frequency=true');
}

export async function fetchStudentSetting(): Promise<StudentSettingPayload> {
  return request<StudentSettingPayload>('/api/app/student/setting');
}

export async function updateStudentSetting(payload: Record<string, unknown>): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/student/setting', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function changeStudentPassword(payload: { password: string }): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/student/change-password', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function fetchStudentAnalysis(): Promise<StudentAnalysisPayload> {
  return request<StudentAnalysisPayload>('/api/app/student/analysis');
}

export async function fetchStudentExamHistory(page = 1): Promise<StudentExamHistoryPayload> {
  return request<StudentExamHistoryPayload>(`/api/app/student/exam-history?page=${page}`);
}

export const fetchPersonalExamHistory = (page: number, signal?: AbortSignal) =>
  request<PersonalExamHistory>(`/api/app/student/exam-history/reports?page=${page}`, { signal });
export const fetchManagedExamHistory = (memberId: number, page: number, signal?: AbortSignal) =>
  request<{ memberName: string; history: PersonalExamHistory }>(`${examHistoryPath(memberId)}/reports?page=${page}`, { signal });
export const fetchPersonalExamReport = (historyId: number, signal?: AbortSignal, memberId?: number) =>
  request<PersonalExamReport>(`${examHistoryPath(memberId)}/reports/${historyId}`, { signal });
export const fetchPersonalExamTrends = (paperType: string, signal?: AbortSignal, memberId?: number) =>
  request<PersonalExamTrends>(`${examHistoryPath(memberId)}/trends?paperType=${encodeURIComponent(paperType)}`, { signal });

function examHistoryPath(memberId?: number) {
  return memberId == null ? '/api/app/student/exam-history' : `/api/app/admin/users/${memberId}/exam-history`;
}

export async function fetchAdminQuestions(params: Record<string, string | number>, excludedIds?: number[], signal?: AbortSignal): Promise<QuestionListPayload> {
  if (excludedIds) return request<QuestionListPayload>('/api/app/admin/questions/candidates', {
    method:'POST',signal,headers:{'Content-Type':'application/json'},body:JSON.stringify({...params,excludedIds}),
  });
  const query = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    query.set(key, String(value));
  });
  return request<QuestionListPayload>(`/api/app/admin/questions?${query.toString()}`, {signal});
}

export async function fetchAdminQuestionDetail(questionId: number): Promise<AdminQuestionDetailPayload> {
  return request<AdminQuestionDetailPayload>(`/api/app/admin/questions/${questionId}`);
}

export async function fetchAdminQuestionAnswerStage(questionId: number): Promise<AdminQuestionAnswerStagePayload> {
  return request<AdminQuestionAnswerStagePayload>(`/api/app/admin/question-answer-stage/${questionId}`);
}

export async function updateAdminQuestionClassification(
  questionId: number,
  payload: { pointId: number; answerStageId: number; fieldId?: number; stageName?: string; categoryL1?: string; categoryL2?: string; categoryL3?: string },
): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/questions/${questionId}/classification`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function deleteAdminQuestion(questionId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/questions/${questionId}`, { method: 'DELETE' });
}

export function fetchAdminQuestionEdit(questionId: number, signal?: AbortSignal) {
  return request<import('./types').AdminQuestionEditPayload>(`/api/app/admin/questions/${questionId}/edit`, { signal });
}

export function updateAdminQuestion(questionId: number, values: import('./types').AdminQuestionEditValues) {
  return request<LegacyMessage>(`/api/app/admin/questions/${questionId}/edit`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(values),
  });
}

export interface DuplicateItem {
  id: number; row: number; type: number; title: string; options: Record<string, string>;
  answer: string; images: boolean; category: string; topic: string; subtopic: string;
  stage: string; points: number; difficulty: number; analysis: string; author: string; group: string;
}
export interface DuplicateMatch {
  incoming: DuplicateItem; original: DuplicateItem; similarity: number; sameText: boolean;
  sameAnswer: boolean; crossType: boolean; autoSkip: boolean;
}
export interface DuplicateReview {
  token: string; total: number; matches: DuplicateMatch[]; unreadable: number;
}
export type ReviewChoices = Record<number, 'skip' | 'add'>;

export async function createAdminQuestion(payload: Record<string, unknown>, token?: string) {
  const query = token ? '?reviewToken=' + encodeURIComponent(token) : '';
  return request<LegacyMessage<DuplicateReview>>('/api/app/admin/questions' + query, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function uploadQuestionFile(file: File): Promise<string> {
  const formData = new FormData();
  formData.append('file', file);
  return requestText('/api/app/admin/files/question-upload', {
    method: 'POST',
    body: formData,
  });
}

export function questionImageUrl(path: string): string {
  const segments = path.replace(/^\/+/, '').split('/');
  return resolveUrl('/' + segments.map(encodeURIComponent).join('/'));
}

export async function uploadQuestionImage(file: File): Promise<string> {
  const formData = new FormData();
  formData.append('file', file);
  return requestText('/api/app/admin/files/question-image-upload', {
    method: 'POST',
    body: formData,
  });
}

export async function uploadStudentQuestionImage(file: File): Promise<string> {
  const formData = new FormData();
  formData.append('file', file);
  return requestText('/api/app/student/files/question-image-upload', {
    method: 'POST',
    body: formData,
  });
}

export async function reviewQuestionFile(fieldId: number, filePath: string, importImages: boolean,
    token?: string, decisions?: ReviewChoices) {
  return request<LegacyMessage<DuplicateReview>>(`/api/app/admin/questions/import/${fieldId}/review`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify({ filePath, importImages, token, decisions }),
  });
}

export function fetchQuestionCatalog(signal?: AbortSignal): Promise<import('./questionCatalog').QuestionCatalog> {
  return request('/api/app/admin/question-catalog', { signal });
}

export function setQuestionCatalogState(kind: import('./questionCatalog').CatalogKind, id: number, enabled: boolean): Promise<LegacyMessage> {
  return request(`/api/app/admin/question-catalog/${kind}/${id}/state`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify({ enabled }),
  });
}


export function updateQuestionCatalogMemo(kind: import('./questionCatalog').CatalogKind, id: number, memo: string): Promise<LegacyMessage> {
  return request(`/api/app/admin/question-catalog/${kind}/${id}/memo`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify({ memo }),
  });
}

export async function fetchAdminFields(page = 1): Promise<AdminListPayload<AdminFieldItem>> {
  return request<AdminListPayload<AdminFieldItem>>(`/api/app/admin/fields?page=${page}`);
}

export async function createAdminField(payload: { fieldName: string; memo: string; state?: boolean }): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/admin/fields', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function deleteAdminField(fieldId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/fields/${fieldId}`, { method: 'DELETE' });
}

export async function fetchAdminPoints(fieldId: number, page = 1, pageSize = 8): Promise<AdminListPayload<AdminPointItem> & { fieldId: number }> {
  return request<AdminListPayload<AdminPointItem> & { fieldId: number }>(`/api/app/admin/points/${fieldId}?page=${page}&pageSize=${pageSize}`);
}

export async function createAdminPoint(payload: { fieldId?: number; pointName: string; memo: string; state?: number }): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/admin/points', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function deleteAdminPoint(pointId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/points/${pointId}`, { method: 'DELETE' });
}

export async function fetchAdminAnswerStages(page = 1, pageSize = 8): Promise<AdminListPayload<AdminAnswerStageItem>> {
  return request<AdminListPayload<AdminAnswerStageItem>>(`/api/app/admin/answer-stages?page=${page}&pageSize=${pageSize}`);
}

export async function createAdminAnswerStage(payload: { stageName: string; memo: string; state?: number }): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/admin/answer-stages', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function deleteAdminAnswerStage(stageId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/answer-stages/${stageId}`, { method: 'DELETE' });
}

export function fetchAdminUsers(roleId = 3, page = 1, filters: {
  search?: string; department?: string; unassigned?: boolean;
} = {}, signal?: AbortSignal) {
  const params = new URLSearchParams({ roleId: String(roleId), page: String(page) });
  if (filters.search) params.set('search', filters.search);
  if (filters.department) params.set('department', filters.department);
  if (filters.unassigned) params.set('unassigned', 'true');
  return request<AdminListPayload<AdminUserItem> & { roleId: number; categoryAccess: Record<number, import("./types").CategoryAccess> }>(
    `/api/app/admin/users?${params}`, { signal },
  );
}

export async function fetchAdminSystemConfig(page = 1): Promise<AdminSystemConfigPayload> {
  return request<AdminSystemConfigPayload>(`/api/app/admin/system-config?page=${page}`);
}

export async function createAdminUser(payload: { truename: string; email: string; password: string; department?: string }): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/admin/users', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function createAdminAdmin(payload: { truename: string; email: string; password: string; phone?: string; department?: string }): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/admin/admins', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export function changeMemberRole(userId: number, roleId: 1 | 3): Promise<LegacyMessage> {
  return request(`/api/app/admin/admins/${userId}/role`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ roleId }),
  });
}

export async function disableAdminUser(userId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/users/${userId}/disable`, { method: 'POST' });
}

export async function enableAdminUser(userId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/users/${userId}/enable`, { method: 'POST' });
}

export async function fetchAdminExamPapers(paperType = 0, page = 1): Promise<AdminListPayload<ExamPaper> & { paperType: number }> {
  return request<AdminListPayload<ExamPaper> & { paperType: number }>(`/api/app/admin/exam-papers?paperType=${paperType}&page=${page}`);
}

export async function fetchAdminExamPaperDetail(examPaperId: number): Promise<AdminExamPaperDetailPayload> {
  return request<AdminExamPaperDetailPayload>(`/api/app/admin/exam-papers/${examPaperId}`);
}

export async function fetchAdminExamPaperContent(examPaperId: number): Promise<AdminExamPaperContentPayload> {
  return request<AdminExamPaperContentPayload>(`/api/app/admin/exam-papers/${examPaperId}/content`);
}

export async function createAdminExamPaper(payload: ExamPaperCreatePayload): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/admin/exam-papers', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function updateAdminExamPaper(examPaperId: number, payload: Record<string, unknown>): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/exam-papers/${examPaperId}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function publishAdminExamPaper(examPaperId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/exam-papers/${examPaperId}/publish`, { method: 'POST' });
}

export async function offlineAdminExamPaper(examPaperId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/exam-papers/${examPaperId}/offline`, { method: 'POST' });
}

export async function deleteAdminExamPaper(examPaperId: number): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/exam-papers/${examPaperId}`, { method: 'DELETE' });
}

export async function saveAdminExamPaperContent(examPaperId: number, payload: Record<number, number>): Promise<LegacyMessage> {
  return request<LegacyMessage>(`/api/app/admin/exam-papers/${examPaperId}/content`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(payload),
  });
}

export async function fetchAdminQuestionDetailForAdd(ids: number[]): Promise<RenderedQuestion[]> {
  return request<RenderedQuestion[]>('/api/app/admin/question-detail4add', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json;charset=UTF-8' },
    body: JSON.stringify(ids),
  });
}

export async function fetchPracticeByPoint(knowledgePointId: string, questionTypeId: string): Promise<PracticePayload> {
  return request<PracticePayload>(`/api/app/student/practice/by-point/${knowledgePointId}/${questionTypeId}`);
}

export async function fetchPracticeByStage(answerStageId: string, questionTypeId: string): Promise<PracticePayload> {
  return request<PracticePayload>(`/api/app/student/practice/by-stage/${answerStageId}/${questionTypeId}`);
}

export async function fetchPracticeIncorrect(knowledgePointId: string): Promise<PracticePayload> {
  return request<PracticePayload>(`/api/app/student/practice/incorrect/${knowledgePointId}`);
}

export async function submitPractice(payload: {
  questionId: number;
  questionTypeId: number;
  pointId: number;
  myAnswer: string;
  from: number;
}): Promise<PracticeSubmitResponse> {
  return request<PracticeSubmitResponse>('/api/app/student/practice/submit', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json;charset=UTF-8',
    },
    body: JSON.stringify(payload),
  });
}

export async function fetchQuestionComments(
  questionId: number,
  index = 1,
  indexId = 0,
): Promise<LegacyMessage<CommentListPayload>> {
  return request<LegacyMessage<CommentListPayload>>(`/api/app/student/comment-list/${questionId}/${index}/${indexId}`);
}

export async function submitQuestionComment(payload: {
  questionId: number;
  contentMsg: string;
  quotoId?: number;
  reId?: number;
  indexId?: number;
}): Promise<LegacyMessage> {
  return request<LegacyMessage>('/api/app/student/submit-comment', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json;charset=UTF-8',
    },
    body: JSON.stringify({
      ...payload,
      quotoId: payload.quotoId ?? 0,
      reId: payload.reId ?? 0,
    }),
  });
}

export async function fetchExam(examPaperId: string, entryId?: string): Promise<ExamPayload> {
  return request<ExamPayload>(`/api/app/student/exams/${examPaperId}`, entryId ? { headers: { 'X-Exam-Entry-Id': entryId } } : undefined);
}

export async function submitExam(payload: {
  exam_history_id: number;
  duration: number;
  as: Record<number, AnswerSheetItemPayload>;
  revision?: number;
}): Promise<ExamResultPayload> {
  return request<ExamResultPayload>('/api/app/student/exams/submit', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json;charset=UTF-8',
    },
    body: JSON.stringify(payload),
  });
}

export function saveExamDraft(payload: { exam_history_id: number; revision: number; as: Record<number, AnswerSheetItemPayload> }) {
  return request<import('./types').ExamDraftResult>('/api/app/student/exams/draft', {
    method: 'POST', headers: { 'Content-Type': 'application/json;charset=UTF-8' }, body: JSON.stringify(payload),
  });
}

export async function fetchExamResult(examPaperId: string, historyId?: string, signal?: AbortSignal): Promise<ExamResultPayload> {
  return request<ExamResultPayload>(`/api/app/student/exams/${examPaperId}/result${historyId ? '?historyId=' + encodeURIComponent(historyId) : ''}`, { signal });
}

export async function fetchExamReport(examPaperId: string, historyId?: string, signal?: AbortSignal): Promise<ExamReportPayload> {
  return request<ExamReportPayload>(`/api/app/student/exams/${examPaperId}/report${historyId ? '?historyId=' + encodeURIComponent(historyId) : ''}`, { signal });
}

export function fetchWrongQuestions(params: URLSearchParams, signal: AbortSignal) {
  return request<import('./types').WrongQuestionPagePayload>(`/api/app/student/wrong-questions?${params}`, {signal});
}
export function fetchWrongQuestionDetail(id: number, signal: AbortSignal) {
  return request<import('./types').QuestionTrainingPayload>(`/api/app/student/wrong-questions/${id}`, {signal});
}
export function fetchPracticeCatalog(query: string, signal: AbortSignal) {
  return request<PracticeCatalog>('/api/app/student/practice-catalog' + (query ? '?' + query : ''), { signal });
}

export function fetchSelfAssessments(signal?: AbortSignal) {
  return request<import('./selfAssessment').SelfAssessmentOverview>('/api/app/student/self-assessments', { signal });
}

export function assessmentMutation<T>(path: string, method: 'POST' | 'PUT', body?: unknown) {
  return request<T>(path, { method, headers: { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body) });
}

export function fetchSelfAssessmentPool(stageId: number, fieldIds: string, signal: AbortSignal) {
  const params = new URLSearchParams({ fieldIds });
  return request<{ questionCount: number }>(
    `/api/app/student/self-assessments/stages/${stageId}/pool?${params}`, { signal });
}

export function startSelfAssessment(stageId: number, fieldIds: number[]) {
  return assessmentMutation<import('./selfAssessment').SelfAssessmentAttempt>(
    '/api/app/student/self-assessments/attempts', 'POST', { stageId, fieldIds });
}

export function fetchSelfAssessment(id: number, signal?: AbortSignal) {
  return request<import('./selfAssessment').SelfAssessmentSheet>(`/api/app/student/self-assessments/attempts/${id}`, { signal });
}

export function saveSelfAssessment(id: number, revision: number, answers: Record<number, string>, submit: boolean) {
  return assessmentMutation<import('./selfAssessment').SelfAssessmentSheet>(
    `/api/app/student/self-assessments/attempts/${id}/${submit ? 'submit' : 'draft'}`,
    submit ? 'POST' : 'PUT', { revision, answers });
}

export function applyForFormalAssessment(stageId: number) {
  return assessmentMutation<import('./selfAssessment').SelfAssessmentApplication>(
    `/api/app/student/self-assessments/stages/${stageId}/application`, 'POST');
}

export function fetchSelfAssessmentApplications(status: string, page: number, signal?: AbortSignal) {
  const query = new URLSearchParams({ status, page: String(page) });
  return request<import('./selfAssessment').SelfAssessmentApplicationPage>(
    `/api/app/admin/self-assessments/applications?${query}`, { signal });
}

export function fetchSelfAssessmentPapers(stageId: number, signal?: AbortSignal) {
  return request<import('./selfAssessment').SelfAssessmentFormalPaper[]>(
    `/api/app/admin/self-assessments/formal-papers?stageId=${stageId}`, { signal });
}

export function reviewSelfAssessmentApplication(id: number, decision: 'approved' | 'rejected', paperId?: number, note?: string) {
  return assessmentMutation<import('./selfAssessment').SelfAssessmentApplication>(
    `/api/app/admin/self-assessments/applications/${id}`, 'PUT', { decision, paperId, note });
}

export function fetchQuestionTraining(params: URLSearchParams, signal: AbortSignal) {
  return request<import('./types').QuestionTrainingPayload>(`/api/app/student/question-training?${params}`, {signal});
}
export function submitQuestionTraining(source: string, questionId: number, myAnswer: string, signal: AbortSignal) {
  return request<import('./types').TrainingFeedback>(
    `/api/app/student/question-training/submit?source=${source}`, {
      method: 'POST', signal, headers: {'Content-Type':'application/json'}, body: JSON.stringify({questionId, myAnswer}),
    });
}

export function reviewQuestionTraining(questionId: number, isRight: boolean, signal: AbortSignal) {
  return request<import('./types').TrainingFeedback>('/api/app/student/question-training/review', {
    method: 'POST', signal, headers: {'Content-Type':'application/json'}, body: JSON.stringify({questionId, isRight}),
  });
}

export function submitQuestionTrainingBatch(batchId: string, answers: Array<{questionId: number; myAnswer: string}>, signal: AbortSignal) {
  return request<{result: string; submittedCount: number; results: Record<number, import('./types').TrainingFeedback>; messageInfo?: string}>('/api/app/student/question-training/batch-submit', {
    method: 'POST', signal, headers: {'Content-Type':'application/json'}, body: JSON.stringify({batchId, answers}),
  });
}

export const fetchCategoryFields=(signal?:AbortSignal)=>request<import('./types').CategoryField[]>('/api/app/admin/category-access/fields',{signal});
export const fetchCategoryAccess=(userId:number,signal?:AbortSignal)=>request<import('./types').CategoryAccess>(`/api/app/admin/users/${userId}/category-access`,{signal});
export const saveCategoryAccess=(userId:number,value:{version:number;mode:string;fieldIds:number[]})=>request<import('./types').CategoryAccess>(`/api/app/admin/users/${userId}/category-access`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(value)});

export const fetchDepartments = (signal?: AbortSignal) =>
  request<{ items: import('./types').DepartmentItem[] }>('/api/app/admin/departments', { signal });
export const createDepartment = (name: string) => request<LegacyMessage>('/api/app/admin/departments', {
  method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name }),
});
export const deleteDepartment = (id: number) =>
  request<LegacyMessage>(`/api/app/admin/departments/${id}`, { method: 'DELETE' });
export const updateMemberDepartment = (userId: number, department: string) =>
  request<LegacyMessage>(`/api/app/admin/users/${userId}/department`, {
    method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ department }),
  });
