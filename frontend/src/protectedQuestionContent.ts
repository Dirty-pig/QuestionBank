import type { HTMLAttributes, SyntheticEvent } from 'react';

const prevent = (event: SyntheticEvent) => event.preventDefault();

export const protectedQuestionContent: HTMLAttributes<HTMLElement> = {
  onCopyCapture: prevent,
  onCutCapture: prevent,
  onContextMenuCapture: prevent,
  onDragStartCapture: prevent,
  onKeyDownCapture: event => {
    if (!event.ctrlKey && !event.metaKey) return;
    const key = event.key.toLowerCase();
    if (key === 'c' || key === 'x' || (event.ctrlKey && key === 'insert')) event.preventDefault();
  },
};
