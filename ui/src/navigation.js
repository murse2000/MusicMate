import { useLayoutEffect, useRef, useState } from 'react';

// Only for this WebView session. Do not write searches or song names to disk.
const views = new Map();
const positions = new Map();
const backHandlers = new Map();
let saveCurrent = null;

export function useViewState(key, initial) {
  const [value, setValue] = useState(() => views.has(key) ? views.get(key) : initial);
  useLayoutEffect(() => { views.set(key, value); }, [key, value]);
  return [value, setValue];
}

export function rememberPage() {
  saveCurrent?.();
}

export function resetPage(key) {
  positions.delete(key);
}

export function usePagePosition(key, active = true) {
  useLayoutEffect(() => {
    if (!active || !key) return;
    const top = positions.get(key) || 0;
    let observer, timer;
    let restoring = true;
    const remember = () => {
      if (!restoring) positions.set(key, Math.max(0, window.scrollY));
    };
    const stop = () => {
      restoring = false;
      observer?.disconnect();
      clearTimeout(timer);
    };
    const restore = () => {
      if (!restoring) return;
      window.scrollTo(0, top);
      if (Math.abs(window.scrollY - top) < 2) stop();
    };
    saveCurrent = remember;
    // Chart rows, settings panels and saved mixes arrive asynchronously.
    if (top > 0) {
      observer = new ResizeObserver(restore);
      observer.observe(document.body);
      timer = setTimeout(stop, 5500);
    }
    restore();
    const inputs = ['pointerdown', 'wheel', 'keydown'];
    for (const name of inputs) window.addEventListener(name, stop, { passive: true });
    window.addEventListener('scroll', remember, { passive: true });
    return () => {
      stop();
      window.removeEventListener('scroll', remember);
      for (const name of inputs) window.removeEventListener(name, stop);
      if (saveCurrent === remember) saveCurrent = null;
    };
  }, [active, key]);
}

export function useBack(handler, enabled = true, priority = 0) {
  const latest = useRef(handler);
  useLayoutEffect(() => { latest.current = handler; });
  useLayoutEffect(() => {
    if (!enabled) return;
    backHandlers.set(latest, priority);
    return () => backHandlers.delete(latest);
  }, [enabled, priority]);
}

export function closeCurrentView() {
  for (const [handler] of [...backHandlers].reverse().sort((a, b) => b[1] - a[1])) {
    if (handler.current() !== false) return true;
  }
  return false;
}
