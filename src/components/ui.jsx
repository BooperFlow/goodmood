import { createContext, useContext, useEffect } from 'react';

export const AppCtx = createContext(null);
export const useApp = () => useContext(AppCtx);

export function Sheet({ title, onClose, children, footer }) {
  useEffect(() => {
    const onKey = (e) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    document.body.classList.add('no-scroll');
    return () => {
      window.removeEventListener('keydown', onKey);
      document.body.classList.remove('no-scroll');
    };
  }, [onClose]);
  return (
    <div className="sheet-backdrop" onClick={onClose}>
      <div className="sheet" role="dialog" aria-label={title} onClick={(e) => e.stopPropagation()}>
        <div className="sheet-head">
          <h2>{title}</h2>
          <button className="icon-btn" onClick={onClose} aria-label="Закрыть">✕</button>
        </div>
        <div className="sheet-body">{children}</div>
        {footer && <div className="sheet-foot">{footer}</div>}
      </div>
    </div>
  );
}

export function Chip({ active, onClick, children, tone }) {
  return (
    <button type="button" className={`chip ${active ? 'active' : ''} ${tone ?? ''}`} onClick={onClick}>
      {children}
    </button>
  );
}

export function Segmented({ value, onChange, options }) {
  return (
    <div className="segmented" role="tablist">
      {options.map((o) => (
        <button
          key={o.k}
          type="button"
          role="tab"
          aria-selected={value === o.k}
          className={value === o.k ? 'active' : ''}
          onClick={() => onChange(o.k)}
        >
          {o.label}
        </button>
      ))}
    </div>
  );
}

export function PersonDot({ color, size = 10 }) {
  return <span className="person-dot" style={{ background: color, width: size, height: size }} />;
}

export function Empty({ children }) {
  return <p className="empty">{children}</p>;
}

export function Toasts({ items }) {
  return (
    <div className="toasts" aria-live="polite">
      {items.map((t) => (
        <div key={t.id} className={`toast ${t.tone ?? ''}`}>{t.text}</div>
      ))}
    </div>
  );
}
