import { useEffect, useId, useRef, useState } from 'react';
import type { SelectHTMLAttributes } from 'react';
import '../admin-list.css';

const icons = {
  search: <><circle cx="11" cy="11" r="6.5" /><path d="m16 16 4 4" /></>,
  refresh: <><path d="M20 4v5h-5M4 20v-5h5" /><path d="M5 9a7.5 7.5 0 0 1 12.6-3L20 9M4 15l2.4 3A7.5 7.5 0 0 0 19 15" /></>,
  more: <><circle cx="5" cy="12" r="1" /><circle cx="12" cy="12" r="1" /><circle cx="19" cy="12" r="1" /></>,
  down: <path d="m6 9 6 6 6-6" />,
  plus: <path d="M12 5v14M5 12h14" />,
  folder: <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z" />,
  upload: <path d="M12 16V4m-4 4 4-4 4 4M4 16v4h16v-4" />,
};

export function ListIcon({ name }: { name: keyof typeof icons }) {
  return <svg className="list-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {icons[name]}
  </svg>;
}

export function ListSearch({ value, onSearch, placeholder, maxLength }: {
  value: string;
  onSearch: (value: string) => void;
  placeholder: string;
  maxLength?: number;
}) {
  const [text, setText] = useState(value);
  const [composing, setComposing] = useState(false);
  const query = text.trim();

  useEffect(() => setText(value), [value]);
  useEffect(() => {
    if (composing || query === value) return;
    const timer = window.setTimeout(() => onSearch(query), 300);
    return () => window.clearTimeout(timer);
  }, [composing, onSearch, query, value]);

  return <label className="list-search">
    <ListIcon name="search" />
    <input type="search" aria-label={placeholder} placeholder={placeholder} value={text} maxLength={maxLength}
      onChange={event => setText(event.target.value)}
      onCompositionStart={() => setComposing(true)}
      onCompositionEnd={event => {
        setText(event.currentTarget.value);
        setComposing(false);
      }}
      onKeyDown={event => {
        if (event.key === 'Enter' && !composing && !event.nativeEvent.isComposing && query !== value) {
          onSearch(query);
        }
      }}
    />
  </label>;
}

export function ListFilter({ label, children, ...props }: SelectHTMLAttributes<HTMLSelectElement> & { label: string }) {
  return <label className="list-filter">
    <select aria-label={label} {...props}>{children}</select>
    <ListIcon name="down" />
  </label>;
}

export function ListRefresh({ loading, onClick }: { loading: boolean; onClick: () => void }) {
  const label = loading ? '正在刷新列表' : '刷新列表';
  return <button type="button" className="list-icon-button list-refresh" aria-label={label}
    title={label} disabled={loading} onClick={onClick}>
    <ListIcon name="refresh" />
  </button>;
}

export function ListPager({ page, totalPages, total, unit, disabled, onPage }: {
  page: number;
  totalPages: number;
  total: number;
  unit: string;
  disabled: boolean;
  onPage: (page: number) => void;
}) {
  return <footer className="list-footer">
    <span>共 {total} {unit}</span>
    <nav className="list-pagination" aria-label="列表分页">
      <button className="list-action" disabled={disabled || page <= 1} onClick={() => onPage(page - 1)}>上一页</button>
      <span>第 {page} / {Math.max(1, totalPages)} 页</span>
      <button className="list-action" disabled={disabled || page >= totalPages} onClick={() => onPage(page + 1)}>下一页</button>
    </nav>
  </footer>;
}

type ListAction = {
  label: string;
  run: () => void;
  danger?: boolean;
};

export function ListMoreActions({ title, actions, disabled }: {
  title: string;
  actions: ListAction[];
  disabled: boolean;
}) {
  const id = useId();
  const panel = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);

  function close() {
    const menu = panel.current;
    if (menu?.matches(':popover-open')) menu.hidePopover();
  }

  useEffect(() => {
    const menu = panel.current;
    if (!menu) return;
    function sync() { setOpen(menu?.matches(':popover-open') ?? false); }
    menu.addEventListener('toggle', sync);
    return () => menu.removeEventListener('toggle', sync);
  }, []);

  useEffect(() => {
    if (!open) return;
    window.addEventListener('resize', close);
    document.addEventListener('scroll', close, true);
    return () => {
      window.removeEventListener('resize', close);
      document.removeEventListener('scroll', close, true);
    };
  }, [open]);

  return <>
    <button type="button" className="list-icon-button" aria-label={`${title}的更多操作`} aria-expanded={open}
      aria-controls={id} title="更多操作" ref={trigger} disabled={disabled} onClick={event => {
        const menu = panel.current;
        if (!menu) return;
        if (menu.matches(':popover-open')) {
          close();
          return;
        }
        const button = event.currentTarget.getBoundingClientRect();
        menu.showPopover();
        const { width, height } = menu.getBoundingClientRect();
        const availableBelow = window.innerHeight - button.bottom;
        menu.style.left = `${Math.max(8, button.right - width)}px`;
        menu.style.top = `${availableBelow >= height + 8 || availableBelow >= button.top
          ? Math.min(button.bottom + 6, Math.max(8, window.innerHeight - height - 8))
          : Math.max(8, button.top - height - 6)}px`;
        menu.querySelector('button')?.focus({ preventScroll: true });
      }}>
      <ListIcon name="more" />
    </button>
    <div id={id} ref={panel} className="list-more" role="group" aria-label="更多操作" {...{ popover: "auto" }}
      onKeyDown={event => {
        if (event.key !== 'Escape') return;
        event.preventDefault();
        close();
        trigger.current?.focus({ preventScroll: true });
      }}
      onBlur={event => {
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget) &&
          event.relatedTarget !== trigger.current) close();
      }}>
      {actions.map(action => <button type="button" key={action.label} className={action.danger ? 'is-danger' : undefined}
        onClick={() => {
          close();
          trigger.current?.focus({ preventScroll: true });
          action.run();
        }}>{action.label}</button>)}
    </div>
  </>;
}
