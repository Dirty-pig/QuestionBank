import { createContext, lazy, Suspense, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { Navigate, Route, Routes, useLocation, useNavigate, useParams } from 'react-router-dom';
import { fetchMe, logout } from './api';
import type { AuthState } from './types';
import { LoginPage } from './pages/LoginPage';
import { HomePage } from './pages/HomePage';
import { AdminQuestionsPage } from './pages/AdminQuestionsPage';
import { AdminQuestionCatalogPage } from './pages/AdminQuestionCatalogPage';
import { PracticePage } from './pages/PracticePage';
import { ExamPage } from './pages/ExamPage';
import { ExamReportPage } from './pages/ExamReportPage';
import { UserCenterPage } from './pages/UserCenterPage';
import { WrongQuestionsPage } from './pages/WrongQuestionsPage';
import { QuestionTrainingPage } from './pages/QuestionTrainingPage';
import { StudentExamHistoryPage } from './pages/StudentExamHistoryPage';
import { StudentSettingPage } from './pages/StudentSettingPage';
import { StudentChangePasswordPage } from './pages/StudentChangePasswordPage';
import { AdminUsersPage } from './pages/AdminUsersPage';
import { ExamManagementPage } from './pages/ExamManagementPage';
import { AdminExamPapersPage } from './pages/AdminExamPapersPage';
import { AdminExamPaperCreatePage } from './pages/AdminExamPaperCreatePage';
import { AdminExamPaperDetailPage } from './pages/AdminExamPaperDetailPage';
import { AdminQuestionCreatePage } from './pages/AdminQuestionCreatePage';
import { AdminQuestionEditPage } from './pages/AdminQuestionEditPage';
import { AdminQuestionDetailPage } from './pages/AdminQuestionDetailPage';
import { AdminQuestionImportPage } from './pages/AdminQuestionImportPage';
import { RegisterPage } from './pages/RegisterPage';
import { SystemConfigPage } from './pages/SystemConfigPage';
import { AppShell } from './components/AppShell';
import { isAdmin, isSuperAdmin } from './permissions';
import { StudentExamPapersPage } from './pages/StudentExamPapersPage';
import { PracticeIndexPage } from './pages/PracticeIndexPage';
import { SelfAssessmentPage } from './pages/SelfAssessmentPage';
import { GradeAppealsPage } from './pages/GradeAppealsPage';
import { SelfAssessmentApplicationsPage } from './pages/SelfAssessmentApplicationsPage';
import { ExamNavigationProvider } from './examNavigation';
import type { ExamNavigationController } from './examNavigation';

const ExamAnalysisPage = lazy(() => import('./pages/ExamAnalysisPage'));

interface AuthContextValue extends AuthState {
  loading: boolean;
  refresh(): Promise<void>;
  checkSession(signal?: AbortSignal): Promise<AuthState>;
  signOut(): Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('Auth context missing');
  }
  return context;
}

function RequireAuth({ children }: { children: JSX.Element }) {
  const auth = useAuth();
  const location = useLocation();
  if (auth.loading) {
    return <div className="page-state">正在验证登录状态...</div>;
  }
  if (!auth.authenticated) {
    return <Navigate to="/login" replace state={{ from: /^\/student\/exam\//.test(location.pathname) ? '/student/exam-papers' : location.pathname }} />;
  }
  return children;
}

function RequireAdmin({ children }: { children: JSX.Element }) {
  const auth = useAuth();
  if (!isAdmin(auth.user)) {
    return <Navigate to="/home" replace />;
  }
  return children;
}

function RequireSuperAdmin({ children }: { children: JSX.Element }) {
  const auth = useAuth();
  return isSuperAdmin(auth.user) ? children : <Navigate to="/home" replace />;
}

function HomeGate() {
  const auth = useAuth();
  if (auth.loading) {
    return <div className="page-state">正在加载系统...</div>;
  }
  return <Navigate to={auth.authenticated ? '/home' : '/login'} replace />;
}

function RedirectToExamPaperDetail() {
  const { examPaperId } = useParams();
  return <Navigate to={`/admin/exam-papers/${examPaperId || ''}`} replace />;
}

function RedirectToQuestionImport() {
  return <Navigate to="/admin/question-import" replace />;
}

function RedirectToUserCenter() {
  return <Navigate to="/student/user-center" replace />;
}

function RedirectToPracticePoint() {
  const { knowledgePointId, questionTypeId } = useParams();
  return <Navigate to={`/student/practice/point/${knowledgePointId || ''}/${questionTypeId || ''}`} replace />;
}

function RedirectToPracticeStage() {
  const { answerStageId, questionTypeId } = useParams();
  return <Navigate to={`/student/practice/stage/${answerStageId || ''}/${questionTypeId || ''}`} replace />;
}

function RedirectToPracticeIncorrect() {
  const { knowledgePointId } = useParams();
  return <Navigate to={`/student/question-training?source=wrong&pointId=${knowledgePointId || 0}`} replace />;
}

function RedirectToExam() {
  const { examPaperId } = useParams();
  return <Navigate to={`/student/exam/${examPaperId || ''}`} replace />;
}

function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<HomeGate />} />
      <Route path="/login" element={<LoginPage />} />
      <Route path="/user-login-page" element={<Navigate to="/login" replace />} />
      <Route path="/user-register" element={<RegisterPage />} />
      <Route path="/start-exam" element={<Navigate to="/home" replace />} />
      <Route
        path="/home"
        element={
          <RequireAuth>
            <>
              <HomePage />
            </>
          </RequireAuth>
        }
      />
      <Route
        path="/student/user-center"
        element={
          <RequireAuth>
            <>
              <UserCenterPage />
            </>
          </RequireAuth>
        }
      />
      <Route path="/student/usercenter" element={<RedirectToUserCenter />} />
      <Route path="/student/exam-papers" element={<RequireAuth><StudentExamPapersPage /></RequireAuth>} />
      <Route path="/student/practice" element={<RequireAuth><PracticeIndexPage /></RequireAuth>} />
      <Route path="/student/self-assessment" element={<RequireAuth><SelfAssessmentPage /></RequireAuth>} />
      <Route path="/student/self-assessment/:attemptId" element={<RequireAuth><SelfAssessmentPage /></RequireAuth>} />
      <Route
        path="/student/setting"
        element={
          <RequireAuth>
            <>
              <StudentSettingPage />
            </>
          </RequireAuth>
        }
      />
      <Route
        path="/student/change-password"
        element={
          <RequireAuth>
            <>
              <StudentChangePasswordPage />
            </>
          </RequireAuth>
        }
      />
      <Route
        path="/student/analysis"
        element={
          <RequireAuth>
            <>
              <WrongQuestionsPage />
            </>
          </RequireAuth>
        }
      />
      <Route
        path="/student/exam-history"
        element={
          <RequireAuth>
            <>
              <StudentExamHistoryPage />
            </>
          </RequireAuth>
        }
      />
      <Route
        path="/student/practice/:mode/:primaryId/:questionTypeId"
        element={
          <RequireAuth>
            <>
              <PracticePage />
            </>
          </RequireAuth>
        }
      />
      <Route path="/student/practice-improve/:knowledgePointId/:questionTypeId" element={<RedirectToPracticePoint />} />
      <Route path="/student/practice-improve-answer-stage/:answerStageId/:questionTypeId" element={<RedirectToPracticeStage />} />
      <Route path="/student/question-training" element={<RequireAuth><QuestionTrainingPage /></RequireAuth>} />
      <Route path="/student/practice-incorrect/:knowledgePointId" element={<RedirectToPracticeIncorrect />} />
      <Route path="/student/examing/:examPaperId" element={<RedirectToExam />} />
      <Route
        path="/student/exam-report/:examPaperId"
        element={
          <RequireAuth>
            <>
              <ExamReportPage />
            </>
          </RequireAuth>
        }
      />
      <Route path="/student/finish-exam/:examPaperId" element={<RedirectToExam />} />
      <Route
        path="/student/exam/:examPaperId"
        element={
          <RequireAuth>
            <>
              <ExamPage />
            </>
          </RequireAuth>
        }
      />
      <Route
        path="/admin/questions"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminQuestionsPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route path="/admin/question-list" element={<Navigate to="/admin/questions" replace />} />
      <Route
        path="/admin/questions/:questionId"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminQuestionDetailPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route path="/admin/questions/:questionId/edit" element={<RequireAuth><RequireAdmin><AdminQuestionEditPage /></RequireAdmin></RequireAuth>} />
      <Route path="/admin/question-add" element={<Navigate to="/admin/questions/new" replace />} />
      <Route
        path="/admin/questions/new"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminQuestionCreatePage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route
        path="/admin/question-import"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminQuestionImportPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route path="/admin/question-import/:fieldId" element={<RedirectToQuestionImport />} />
      <Route
        path="/admin/exam-papers/new"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminExamPaperCreatePage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route path="/admin/exampaper-list" element={<Navigate to="/admin/exam-papers" replace />} />
      <Route path="/admin/exampaper-add" element={<Navigate to="/admin/exam-papers/new" replace />} />
      <Route path="/admin/exampaper-edit/:examPaperId" element={<RedirectToExamPaperDetail />} />
      <Route path="/admin/exampaper-preview/:examPaperId" element={<RedirectToExamPaperDetail />} />
      <Route path="/admin/exam-papers/:examPaperId/manage" element={<RequireAuth><RequireAdmin><ExamManagementPage /></RequireAdmin></RequireAuth>} />
      <Route path="/admin/users/:userId/exam-history" element={<RequireAuth><RequireAdmin><StudentExamHistoryPage /></RequireAdmin></RequireAuth>} />
      <Route path="/admin/exam-papers/:examPaperId/analysis" element={<RequireAuth><RequireAdmin>
        <Suspense fallback={<div className="page-state">正在加载考试分析…</div>}><ExamAnalysisPage /></Suspense>
      </RequireAdmin></RequireAuth>} />
      <Route
        path="/admin/exam-papers/:examPaperId"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminExamPaperDetailPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route
        path="/admin/user-list"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminUsersPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route
        path="/admin/add-user"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminUsersPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route path="/admin/field-list-1" element={<Navigate to="/admin/questions" replace />} />
      <Route path="/admin/add-field" element={<Navigate to="/admin/questions" replace />} />
      <Route path="/admin/add-point" element={<Navigate to="/admin/questions" replace />} />
      <Route path="/admin/point-list/:fieldId" element={<Navigate to="/admin/questions" replace />} />
      <Route path="/admin/add-answer-stage" element={<Navigate to="/admin/questions" replace />} />
      <Route path="/admin/answer-stage-list" element={<Navigate to="/admin/questions" replace />} />
      <Route path="/admin/sys-backup" element={<RequireAuth><RequireSuperAdmin><><SystemConfigPage /></></RequireSuperAdmin></RequireAuth>} />
      <Route path="/admin/sys-admin-list" element={<RequireAuth><RequireSuperAdmin><><SystemConfigPage /></></RequireSuperAdmin></RequireAuth>} />
      <Route path="/admin/add-admin" element={<RequireAuth><RequireSuperAdmin><><SystemConfigPage /></></RequireSuperAdmin></RequireAuth>} />
      <Route path="/admin/question-catalog" element={<RequireAuth><RequireAdmin><AdminQuestionCatalogPage /></RequireAdmin></RequireAuth>} />
      <Route path="/admin/grade-appeals" element={<RequireAuth><RequireAdmin><GradeAppealsPage /></RequireAdmin></RequireAuth>} />
      <Route path="/admin/self-assessment-applications" element={<RequireAuth><RequireAdmin><SelfAssessmentApplicationsPage /></RequireAdmin></RequireAuth>} />
      <Route path="/admin/fields" element={<Navigate to="/admin/question-catalog" replace />} />
      <Route path="/admin/points/:fieldId" element={<Navigate to="/admin/question-catalog?tab=points" replace />} />
      <Route path="/admin/answer-stages" element={<Navigate to="/admin/question-catalog?tab=stages" replace />} />
      <Route
        path="/admin/users"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminUsersPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route
        path="/admin/exam-papers"
        element={
          <RequireAuth>
            <RequireAdmin>
              <>
                <AdminExamPapersPage />
              </>
            </RequireAdmin>
          </RequireAuth>
        }
      />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}

export function App() {
  const navigate = useNavigate();
  const location = useLocation();
  const [auth, setAuth] = useState<AuthState>({
    authenticated: false,
    user: null,
  });
  const [loading, setLoading] = useState(true);
  const navigation = useRef<ExamNavigationController | null>(null);
  const authRef = useRef(auth);
  authRef.current = auth;
  const sessionRevision = useRef(0);
  const refreshRevision = useRef(0);

  const checkSession = useCallback(async (signal?: AbortSignal) => {
    const revision = ++sessionRevision.current;
    const next = await fetchMe(signal);
    if (signal?.aborted || revision !== sessionRevision.current) return next;
    if (!next.authenticated && authRef.current.authenticated) {
      window.dispatchEvent(new CustomEvent('auth-expired', { detail: { messageInfo: '登录已失效，请重新登录' } }));
    } else setAuth(next);
    return next;
  }, []);

  const refresh = async () => {
    const revision = ++refreshRevision.current;
    setLoading(true);
    try {
      await checkSession();
    } catch {
      // A network interruption does not invalidate an already verified session.
      setAuth(previous => previous.authenticated ? previous : { authenticated: false, user: null });
    } finally {
      if (revision === refreshRevision.current) setLoading(false);
    }
  };

  const signOut = async () => {
    if (navigation.current?.isLocked()) { navigation.current.warn(); return; }
    await logout();
    sessionRevision.current++;
    setAuth({ authenticated: false, user: null });
    navigate('/login');
  };

  useEffect(() => {
    void refresh();
  }, []);

  useEffect(() => {
    const expire = (event: Event) => {
      const detail = (event as CustomEvent<{ messageInfo?: string }>).detail;
      const wasExam = navigation.current?.isLocked() || /^\/student\/exam\//.test(location.pathname);
      sessionRevision.current++;
      navigation.current?.release();
      setAuth({ authenticated: false, user: null });
      navigate('/login', { replace: true, state: {
        from: wasExam ? '/student/exam-papers' : location.pathname,
        sessionMessage: detail?.messageInfo || '登录已失效，请重新登录',
      } });
    };
    window.addEventListener('auth-expired', expire);
    return () => window.removeEventListener('auth-expired', expire);
  }, [navigate, location.pathname]);

  useEffect(() => {
    if (!auth.authenticated) return;
    let active = true;
    let pending = false;
    let controller: AbortController | null = null;
    const probe = async () => {
      if (!active || pending || document.visibilityState !== 'visible' || !navigator.onLine) return;
      pending = true;
      controller = new AbortController();
      try { await checkSession(controller.signal); } catch { /* Network failures keep the page and its draft available. */ }
      finally { pending = false; }
    };
    const timer = window.setInterval(() => { void probe(); }, 10_000);
    const wake = () => { void probe(); };
    window.addEventListener('focus', wake);
    window.addEventListener('online', wake);
    document.addEventListener('visibilitychange', wake);
    return () => {
      active = false;
      controller?.abort();
      window.clearInterval(timer);
      window.removeEventListener('focus', wake);
      window.removeEventListener('online', wake);
      document.removeEventListener('visibilitychange', wake);
    };
  }, [auth.authenticated, checkSession]);

  const value = useMemo<AuthContextValue>(
    () => ({
      ...auth,
      loading,
      refresh,
      checkSession,
      signOut,
    }),
    [auth, loading],
  );

  return (
    <AuthContext.Provider value={value}>
      <ExamNavigationProvider authenticated={auth.authenticated} serverPaperId={auth.activeExamPaperId} controller={navigation}>
      {auth.authenticated && !['/login', '/user-login-page', '/user-register'].includes(location.pathname) ? (
        <AppShell user={auth.user} onLogout={signOut}><AppRoutes /></AppShell>
      ) : <AppRoutes />}
      </ExamNavigationProvider>
    </AuthContext.Provider>
  );
}
