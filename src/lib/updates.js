import { useCallback, useEffect, useRef, useState } from 'react';

/**
 * Автообновление PWA.
 * — При каждом открытии/возврате в приложение и каждые 30 минут проверяем,
 *   нет ли новой версии сервис-воркера (каждая сборка меняет sw.js).
 * — Новая версия скачивается в фоне. Если приложение свёрнуто, она
 *   применяется сама; если открыто, показываем кнопку «Обновить»,
 *   чтобы не перезагрузить экран посреди записи.
 */
export function useAutoUpdate() {
  const [waiting, setWaiting] = useState(null);
  const reloading = useRef(false);

  useEffect(() => {
    if (!('serviceWorker' in navigator) || !import.meta.env.PROD) return;
    let reg;
    let interval;

    const track = (r) => {
      if (r.waiting && navigator.serviceWorker.controller) setWaiting(r.waiting);
      r.addEventListener('updatefound', () => {
        const sw = r.installing;
        sw?.addEventListener('statechange', () => {
          if (sw.state === 'installed' && navigator.serviceWorker.controller) setWaiting(sw);
        });
      });
    };

    const onControllerChange = () => {
      if (reloading.current) return;
      reloading.current = true;
      window.location.reload();
    };
    navigator.serviceWorker.addEventListener('controllerchange', onControllerChange);

    navigator.serviceWorker
      .register(import.meta.env.BASE_URL + 'sw.js', { scope: import.meta.env.BASE_URL, updateViaCache: 'none' })
      .then((r) => {
        reg = r;
        track(r);
        interval = setInterval(() => r.update().catch(() => {}), 30 * 60 * 1000);
      })
      .catch((e) => console.warn('SW registration failed', e));

    const onVisibility = () => {
      if (!reg) return;
      if (document.visibilityState === 'visible') reg.update().catch(() => {});
      else if (reg.waiting) reg.waiting.postMessage({ type: 'SKIP_WAITING' }); // свёрнуто — обновляемся тихо
    };
    document.addEventListener('visibilitychange', onVisibility);

    return () => {
      clearInterval(interval);
      document.removeEventListener('visibilitychange', onVisibility);
      navigator.serviceWorker.removeEventListener('controllerchange', onControllerChange);
    };
  }, []);

  const apply = useCallback(() => waiting?.postMessage({ type: 'SKIP_WAITING' }), [waiting]);
  return { updateReady: Boolean(waiting), applyUpdate: apply };
}
