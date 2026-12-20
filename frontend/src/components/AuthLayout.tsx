import type { ReactNode } from 'react';
import seavoLogo from '../assets/seavo-logo.svg';

interface AuthLayoutProps {
  title: string;
  children: ReactNode;
}

export function AuthLayout({ title, children }: AuthLayoutProps) {
  return (
    <main className="auth-page">
      <div className="auth-card">
        <header className="auth-brand">
          <img className="auth-logo" src={seavoLogo} alt="SEAVO®" width="526" height="192" />
          <h1 id="auth-title">{title}</h1>
        </header>
        {children}
      </div>
    </main>
  );
}
