import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Link, NavLink, useLocation } from 'react-router-dom';
import type { AuthUser } from '../types';
import { isAdmin as hasAdminRole, isSuperAdmin } from '../permissions';
import { displayAccount } from '../identity';
import seavoLogo from '../assets/seavo-logo.svg';
import { useExamNavigation } from '../examNavigation';

interface AppShellProps {
  children: React.ReactNode;
  user: AuthUser | null;
  onLogout(): Promise<void>;
}

interface NavItem {
  to: string;
  label: string;
  matchPaths?: string[];
}

const OPEN_GROUPS_KEY = 'appshell-open-groups';
const COLLAPSED_KEY = 'appshell-collapsed';

export function AppShell({ children, user, onLogout }: AppShellProps) {
  const examNavigation = useExamNavigation();
  const location = useLocation();
  const [mobile, setMobile] = useState(() => window.matchMedia('(max-width: 960px)').matches);
  const [mobileOpen, setMobileOpen] = useState(false);
  const [collapsed, setCollapsed] = useState<boolean>(() => {
    try {
      return window.sessionStorage.getItem(COLLAPSED_KEY) === '1';
    } catch {
      return false;
    }
  });
  const isAdmin = hasAdminRole(user);
  const sidebarRef = useRef<HTMLElement>(null);
  const toggleRef = useRef<HTMLButtonElement>(null);
  const sidebarClosed = mobile ? !mobileOpen : collapsed;
  useEffect(() => {
    const media = window.matchMedia('(max-width: 960px)');
    const update = () => { setMobile(media.matches); setMobileOpen(false); };
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, []);
  useEffect(() => { setMobileOpen(false); }, [location.pathname, location.search]);
  useEffect(() => {
    if (!mobile || !mobileOpen) return;
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    sidebarRef.current?.querySelector<HTMLButtonElement>('button')?.focus();
    return () => {
      document.body.style.overflow = previousOverflow;
      toggleRef.current?.focus();
    };
  }, [mobile, mobileOpen]);
  useLayoutEffect(() => {
    try { if (sidebarRef.current) sidebarRef.current.scrollTop = Number(sessionStorage.getItem('appshell-scroll') || 0); } catch { /* storage unavailable */ }
  }, []);
  const navGroups = [
    {
      id: 'learning',
      title: '学习中心',
      items: [
        { to: '/student/user-center', label: '成员中心' },
        { to: '/student/practice', label: '强化练习', matchPaths: location.pathname === '/student/question-training' && new URLSearchParams(location.search).get('source') === 'practice' ? ['/student/practice', '/student/question-training'] : ['/student/practice'] },
        { to: '/student/exam-papers', label: '参加考试', matchPaths: ['/student/exam-papers', '/student/exam'] },
        { to: '/student/self-assessment', label: '阶段自考' },
        { to: '/student/analysis', label: '错题清单', matchPaths: new URLSearchParams(location.search).get('source') === 'practice' ? ['/student/analysis'] : ['/student/analysis', '/student/question-training'] },
        { to: '/student/exam-history', label: '考试历史', matchPaths: ['/student/exam-history', '/student/exam-report'] },
      ],
    },
    {
      id: 'account',
      title: '账户设置',
      items: [
        { to: '/student/setting', label: '个人设置' },
        { to: '/student/change-password', label: '修改密码' },
      ],
    },
    {
      id: 'question',
      title: '试题管理',
      adminOnly: true,
      items: [
        { to: '/admin/questions', label: '试题管理' },
        { to: '/admin/questions/new', label: '添加试题' },
        { to: '/admin/question-import', label: '导入试题' },
      ],
    },
    {
      id: 'paper',
      title: '试卷管理',
      adminOnly: true,
      items: [
        { to: '/admin/exam-papers', label: '试卷列表' },
        { to: '/admin/exam-papers/new', label: '添加试卷' },
        { to: '/admin/grade-appeals', label: '评分申诉' },
        { to: '/admin/self-assessment-applications', label: '考核申请' },
      ],
    },
    {
      id: 'member',
      title: '成员管理',
      adminOnly: true,
      items: [
        { to: '/admin/user-list', label: '成员管理', matchPaths: ['/admin/users', '/admin/user-list', '/admin/add-user'] },
      ],
    },
    {
      id: 'system',
      title: '超级管理员管理',
      superOnly: true,
      adminOnly: true,
      items: [
        { to: '/admin/sys-admin-list', label: '超级管理员管理', matchPaths: ['/admin/sys-backup', '/admin/sys-admin-list', '/admin/add-admin'] },
      ],
    },
  ].filter((group) => group.superOnly ? isSuperAdmin(user) : group.adminOnly ? isAdmin : true);

  function isItemActive(item: NavItem) {
    const score = (candidate: NavItem) => Math.max(-1, ...(candidate.matchPaths || [candidate.to])
      .filter((path) => location.pathname === path || location.pathname.startsWith(`${path}/`))
      .map((path) => path.length));
    const currentScore = score(item);
    return currentScore >= 0 && !navGroups.some((group) => group.items.some((other) => score(other) > currentScore));
  }

  const activeGroupId =
    navGroups.find((group) => group.items.some((item) => isItemActive(item)))?.id || null;
  const [openGroups, setOpenGroups] = useState<Record<string, boolean>>(() => {
    try {
      const saved = window.sessionStorage.getItem(OPEN_GROUPS_KEY);
      if (saved) {
        const restored = JSON.parse(saved) as Record<string, boolean>;
        return activeGroupId ? { ...restored, [activeGroupId]: true } : restored;
      }
    } catch {
      /* ignore */
    }
    return Object.fromEntries(navGroups.map((group) => [group.id, group.id === activeGroupId]));
  });

  useEffect(() => {
    if (!activeGroupId) {
      return;
    }
    setOpenGroups((current) => {
      const next = { ...current, [activeGroupId]: true };
      try {
        window.sessionStorage.setItem(OPEN_GROUPS_KEY, JSON.stringify(next));
      } catch {
        /* ignore */
      }
      return next;
    });
  }, [activeGroupId]);

  function toggleGroup(groupId: string) {
    setOpenGroups((current) => {
      const next = { ...current, [groupId]: !current[groupId] };
      try {
        window.sessionStorage.setItem(OPEN_GROUPS_KEY, JSON.stringify(next));
      } catch {
        /* ignore */
      }
      return next;
    });
  }

  return (
    <div className={`shell${sidebarClosed ? ' is-collapsed' : ''}`}>
      {mobile && mobileOpen && <div className="shell-backdrop" aria-hidden="true" onClick={() => setMobileOpen(false)} />}
      <aside id="shell-navigation" className="shell-sidebar" ref={sidebarRef}
        {...(sidebarClosed ? { inert: '' } : {})} aria-hidden={sidebarClosed || undefined}
        role={mobile && mobileOpen ? 'dialog' : undefined} aria-modal={mobile && mobileOpen ? true : undefined} aria-label="主导航"
        onClick={event => { if (mobile && (event.target as HTMLElement).closest('a')) setMobileOpen(false); }}
        onKeyDown={event => {
          if (!mobile || !mobileOpen) return;
          if (event.key === 'Escape') { event.preventDefault(); setMobileOpen(false); }
          if (event.key !== 'Tab') return;
          const items = Array.from(sidebarRef.current?.querySelectorAll<HTMLElement>('a[href],button:not(:disabled)') || [])
            .filter(element => !element.closest('[inert]') && element.getClientRects().length > 0);
          const first = items[0], last = items[items.length - 1];
          if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
          else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
        }} onScroll={(event) => {
        try { sessionStorage.setItem('appshell-scroll', String(event.currentTarget.scrollTop)); } catch { /* storage unavailable */ }
      }}>
        {mobile && <button className="shell-mobile-close ghost-button" type="button" onClick={() => setMobileOpen(false)}>关闭导航</button>}
        <Link to="/home" className="brand-mark">
          <span className="brand-mark__glow" />
          <span>研发部题库</span>
        </Link>
        <nav className="shell-nav">
          <NavLink to="/home" end>
            工作台
          </NavLink>
          {navGroups.map((group) => {
            const isOpen = openGroups[group.id];
            const isGroupActive = group.id === activeGroupId;
            if (group.id === 'member' || group.id === 'system') {
              const item = group.items[0];
              return <Link key={group.id} to={item.to} className={`shell-nav__direct${isItemActive(item) ? ' active' : ''}`} aria-current={isItemActive(item) ? 'page' : undefined}>{item.label}</Link>;
            }
            return (
              <div
                key={group.id}
                className={`shell-nav__group${isOpen ? ' is-open' : ''}${isGroupActive ? ' is-active' : ''}`}
              >
                <button type="button" className="shell-nav__trigger" aria-expanded={Boolean(isOpen)} aria-controls={`nav-${group.id}`} onClick={() => toggleGroup(group.id)}>
                  <span>{group.title}</span>
                  <span className="shell-nav__chevron" aria-hidden="true">
                    ▾
                  </span>
                </button>
                <div className="shell-nav__items-wrap" id={`nav-${group.id}`} {...(!isOpen ? { inert: '' } : {})}><div className="shell-nav__items">
                  {group.items.map((item) => (
                    <Link key={item.to} to={item.to} className={isItemActive(item) ? 'active' : undefined}>
                      {item.label}
                    </Link>
                  ))}
                </div></div>
              </div>
            );
          })}
        </nav>
      </aside>
      <div className="shell-main" {...(mobile && mobileOpen ? { inert: '' } : {})}>
        <header className="shell-header">
          <div className="header-title-block">
            <button
              type="button"
              ref={toggleRef}
              className="ghost-button shell-collapse-button"
              aria-label={sidebarClosed ? '展开侧边栏' : '收起侧边栏'}
              aria-expanded={!sidebarClosed}
              aria-controls="shell-navigation"
              onClick={() => {
                if (mobile) { setMobileOpen(true); return; }
                setCollapsed((current) => {
                  const next = !current;
                  try {
                    window.sessionStorage.setItem(COLLAPSED_KEY, next ? '1' : '0');
                  } catch {
                    /* ignore */
                  }
                  return next;
                });
              }}
            >
              {sidebarClosed ? '☰' : '‹'}
            </button>
            <div className="header-brand"><img src={seavoLogo} alt="SEAVO" /></div>
          </div>
          <div className="header-actions">
            <div className="header-identity">
              <strong title={user?.profile?.truename?.trim() || user?.trueName?.trim() || displayAccount(user?.username)}>
                {user?.profile?.truename?.trim() || user?.trueName?.trim() || displayAccount(user?.username)}
              </strong>
              <span className="header-identity-divider" aria-hidden="true">/</span>
              <span>{user?.rolesName || '成员'}</span>
            </div>
            <button type="button" className="header-logout" aria-disabled={examNavigation.paperId !== null}
              title={examNavigation.paperId !== null ? '考试进行中，请先交卷' : undefined} onClick={() => void onLogout()}>
              退出登录
            </button>
          </div>
        </header>
        <main className="shell-content">{children}</main>
      </div>
    </div>
  );
}
