import '../admin-list.css';

const icons = {
  chevron: <path d="m6 9 6 6 6-6" />,
  review: <><path d="M8 3H5v18h14V7l-4-4H8ZM14 3v5h5" /><path d="m8 14 2 2 5-5" /></>,
  manage: <><path d="M4 5h16v14H4zM4 10h16M9 10v9" /><path d="M13 14h4" /></>,
  ai: <><path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8L12 3Z" /><path d="M19 14v6m-3-3h6" /></>,
  people: <><circle cx="9" cy="8" r="3" /><path d="M3 20v-2a5 5 0 0 1 5-5h2a5 5 0 0 1 5 5v2M17 5a3 3 0 0 1 0 6m4 9v-2a4 4 0 0 0-3-4" /></>,
  copy: <><rect x="8" y="8" width="12" height="12" rx="2" /><path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2" /></>,
  stop: <><circle cx="12" cy="12" r="9" /><rect x="9" y="9" width="6" height="6" rx="1" /></>,
  edit: <><path d="m13 6 5 5M4 20l4.5-1L20 7.5 16.5 4 5 15.5 4 20Z" /></>,
  publish: <path d="m3 10 18-7-7 18-3-8 10-10M11 13l-8-3" />,
  delete: <path d="M4 7h16m-10 4v6m4-6v6M6 7l1 13h10l1-13M9 7V4h6v3" />,
  add: <path d="M12 5v14M5 12h14" />,
  upload: <path d="M12 16V4m-4 4 4-4 4 4M4 15v5h16v-5" />,
  folder: <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z" />,
  filter: <path d="M4 5h16l-6 7v5l-4 2v-7L4 5Z" />,
};

export function ListActionIcon({ name }: { name: keyof typeof icons }) {
  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7"
    strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{icons[name]}</svg>;
}
