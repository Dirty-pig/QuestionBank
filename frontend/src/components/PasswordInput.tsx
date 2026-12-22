import { useId, useState } from 'react';
import type { InputHTMLAttributes } from 'react';

interface PasswordInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type' | 'id'> {
  label: string;
}

export function PasswordInput({ label, ...inputProps }: PasswordInputProps) {
  const id = useId();
  const [visible, setVisible] = useState(false);

  return (
    <div className="auth-password-field">
      <label htmlFor={id}>{label}</label>
      <div className="auth-password-control">
        <input {...inputProps} id={id} type={visible ? 'text' : 'password'} />
        <button
          className="auth-password-toggle"
          type="button"
          aria-controls={id}
          aria-label={`${visible ? '隐藏' : '显示'}${label}`}
          onClick={() => setVisible(current => !current)}
        >
          <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor"
            strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M2 12s3.6-6 10-6 10 6 10 6-3.6 6-10 6-10-6-10-6Z" />
            <circle cx="12" cy="12" r="2.5" />
            {visible ? <path d="m4 4 16 16" /> : null}
          </svg>
        </button>
      </div>
    </div>
  );
}
