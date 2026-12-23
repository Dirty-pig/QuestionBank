import { useCallback, useEffect, useRef, useState } from 'react';

const isFullscreen = () => document.fullscreenElement === document.documentElement;
const isVisible = () => document.visibilityState === 'visible';

export function useExamFullscreen() {
  const [started, setStarted] = useState(false);
  const [ready, setReady] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  const allowed = useRef(false);
  const ownsFullscreen = useRef(false);
  const requesting = useRef(false);
  const mounted = useRef(false);

  const pause = useCallback(() => {
    allowed.current = false;
    setReady(false);
  }, []);

  const exit = useCallback(() => {
    if (ownsFullscreen.current && isFullscreen()) void document.exitFullscreen().catch(() => {});
    ownsFullscreen.current = false;
  }, []);

  useEffect(() => {
    mounted.current = true;
    const check = () => { if (!isFullscreen() || !isVisible()) pause(); };
    document.addEventListener('fullscreenchange', check);
    document.addEventListener('visibilitychange', check);
    return () => {
      mounted.current = false;
      allowed.current = false;
      document.removeEventListener('fullscreenchange', check);
      document.removeEventListener('visibilitychange', check);
      exit();
    };
  }, [exit, pause]);

  const enter = async () => {
    if (requesting.current) return;
    if (typeof document.documentElement.requestFullscreen !== 'function' || document.fullscreenEnabled === false) {
      setError(window.self !== window.top
        ? '当前嵌入页面未获全屏权限，请在外层 iframe 和 WebView 中允许全屏后重试。'
        : '当前浏览器无法开启网页全屏，请使用支持全屏的桌面浏览器。');
      return;
    }
    requesting.current = true;
    setPending(true);
    setError('');
    try {
      if (!isFullscreen()) {
        await document.documentElement.requestFullscreen();
        ownsFullscreen.current = isFullscreen();
      }
      if (!mounted.current) { exit(); return; }
      if (!isFullscreen() || !isVisible()) throw new Error('Fullscreen not active');
      allowed.current = true;
      setReady(true);
      setStarted(true);
    } catch {
      if (mounted.current) setError('未能进入全屏，请在当前考试页重试。');
    } finally {
      requesting.current = false;
      if (mounted.current) setPending(false);
    }
  };

  const canInteract = () => allowed.current && isFullscreen() && isVisible();
  return { started, ready, pending, error, enter, exit, canInteract };
}
