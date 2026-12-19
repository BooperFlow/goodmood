import { useEffect, useState } from 'react';

const KEY = 'gm-theme'; // system | light | dark

export const getTheme = () => localStorage.getItem(KEY) || 'system';

export function applyTheme(t) {
  const dark = t === 'dark' || (t === 'system' && matchMedia('(prefers-color-scheme: dark)').matches);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  document.querySelector('meta[name="theme-color"]:not([media])')?.setAttribute('content', dark ? '#1C1A22' : '#FBF7F2');
}

export function setTheme(t) {
  localStorage.setItem(KEY, t);
  applyTheme(t);
  window.dispatchEvent(new Event('gm-theme'));
}

/** Следит за выбранной темой и за системной (для режима «как в системе») */
export function useTheme() {
  const [theme, set] = useState(getTheme);
  useEffect(() => {
    applyTheme(theme);
    const mq = matchMedia('(prefers-color-scheme: dark)');
    const onSys = () => getTheme() === 'system' && applyTheme('system');
    const onSet = () => set(getTheme());
    mq.addEventListener('change', onSys);
    window.addEventListener('gm-theme', onSet);
    return () => { mq.removeEventListener('change', onSys); window.removeEventListener('gm-theme', onSet); };
  }, [theme]);
  return theme;
}
