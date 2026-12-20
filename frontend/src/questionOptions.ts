import type { MouseEvent } from 'react';

export function selectQuestionOption(event: MouseEvent<HTMLElement>) {
  const target = event.target;
  if (event.defaultPrevented || !(target instanceof Element) ||
      target.closest('input, label, a, button, select, textarea, summary')) return;

  const row = target.closest('.question-list-item');
  if (!row || !event.currentTarget.contains(row)) return;

  const input = row.querySelector<HTMLInputElement>('.question-input:is([type="radio"], [type="checkbox"])');
  if (!input || input.matches(':disabled')) return;

  input.focus({ preventScroll: true });
  input.click();
}
