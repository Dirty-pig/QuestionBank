import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import type { MutableRefObject, ReactNode } from 'react';
import { Navigate, useBlocker, useLocation } from 'react-router-dom';

export interface ExamNavigationController {
  release(): void;
  isLocked(): boolean;
  warn(): void;
}

interface ExamNavigationValue {
  paperId: number | null;
  notice: string;
  lock(paperId: number): void;
  release(paperId?: number): void;
}

const Context = createContext<ExamNavigationValue | null>(null);
const examPath = (id: number) => `/student/exam/${id}`;
const validId = (value: unknown): value is number => Number.isSafeInteger(value) && Number(value) > 0;

export function useExamNavigation() {
  const value = useContext(Context);
  if (!value) throw new Error('Exam navigation context missing');
  return value;
}

export function ExamNavigationProvider({ authenticated, serverPaperId, controller, children }: {
  authenticated: boolean;
  serverPaperId?: number;
  controller: MutableRefObject<ExamNavigationController | null>;
  children: ReactNode;
}) {
  const location = useLocation();
  const [paperId, setPaperId] = useState<number | null>(null);
  const [notice, setNotice] = useState('');
  const active = useRef<number | null>(null);
  const confirmedServerId = useRef<number | null>(null);
  const handledSeed = useRef('');
  const seed = `${authenticated}:${serverPaperId ?? ''}`;
  // Gate the first render as well, so a different page never starts loading
  // while auth/me is restoring an exam held by the current login session.
  const pendingServerId = handledSeed.current !== seed && authenticated && validId(serverPaperId) ? serverPaperId : null;
  const effectiveId = pendingServerId ?? paperId;

  const lock = useCallback((id: number) => {
    if (!validId(id)) return;
    active.current = id;
    setPaperId(id);
  }, []);
  const release = useCallback((id?: number) => {
    if (id !== undefined && active.current !== id) return;
    // The ref changes before navigation is requested, including a 401 redirect.
    active.current = null;
    setPaperId(null);
    setNotice('');
  }, []);
  const warn = useCallback(() => setNotice('考试进行中，请先提交试卷，再离开答题页面。'), []);

  useLayoutEffect(() => {
    if (handledSeed.current === seed) return;
    handledSeed.current = seed;
    const previousServerId = confirmedServerId.current;
    confirmedServerId.current = authenticated && validId(serverPaperId) ? serverPaperId : null;
    if (!authenticated) release();
    else if (validId(serverPaperId)) lock(serverPaperId);
    else if (previousServerId !== null) release(previousServerId);
  }, [authenticated, serverPaperId, seed, lock, release]);

  useLayoutEffect(() => {
    controller.current = { release, isLocked: () => active.current !== null, warn };
    return () => { controller.current = null; };
  }, [controller, release, warn]);

  const blocker = useBlocker(({ nextLocation }) => active.current !== null && nextLocation.pathname !== examPath(active.current));
  useEffect(() => {
    if (blocker.state === 'blocked') {
      warn();
      blocker.reset();
    }
  }, [blocker, warn]);

  useEffect(() => {
    const beforeUnload = (event: BeforeUnloadEvent) => {
      if (active.current !== null) { event.preventDefault(); event.returnValue = ''; }
    };
    const blockLink = (event: MouseEvent) => {
      if (active.current === null || !(event.target instanceof Element)) return;
      const link = event.target.closest<HTMLAnchorElement>('a[href]');
      if (!link) return;
      const target = new URL(link.href, window.location.href);
      const current = new URL(window.location.href);
      if (target.origin === current.origin && target.pathname === current.pathname && target.search === current.search && target.hash) return;
      event.preventDefault();
      event.stopPropagation();
      warn();
    };
    window.addEventListener('beforeunload', beforeUnload);
    document.addEventListener('click', blockLink, true);
    document.addEventListener('auxclick', blockLink, true);
    return () => {
      window.removeEventListener('beforeunload', beforeUnload);
      document.removeEventListener('click', blockLink, true);
      document.removeEventListener('auxclick', blockLink, true);
    };
  }, [warn]);

  const value = useMemo(() => ({ paperId: effectiveId, notice, lock, release }), [effectiveId, notice, lock, release]);
  return <Context.Provider value={value}>
    {authenticated && effectiveId !== null && location.pathname !== examPath(effectiveId)
      ? <Navigate to={examPath(effectiveId)} replace /> : children}
  </Context.Provider>;
}
