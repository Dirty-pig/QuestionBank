import './ExamScoreToggle.css';

export function ExamScoreToggle({ checked, onChange, passText }: {
  checked: boolean; onChange: (checked: boolean) => void; passText?: string;
}) {
  return <label className="exam-score-toggle">
    <input type="checkbox" role="switch" checked={checked} onChange={event => onChange(event.target.checked)} />
    <span className="exam-score-toggle-track" aria-hidden="true" />
    <span>赋分制（折算至 100 分）{passText && <small>{passText}</small>}</span>
  </label>;
}
