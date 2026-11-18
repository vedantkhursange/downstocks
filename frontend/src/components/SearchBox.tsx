import { useEffect, useRef, useState } from 'react';
import { api, enc, type Instrument } from '../api';
import { expiryLabel } from '../format';

interface Props {
  placeholder?: string;
  onPick: (i: Instrument) => void;
  actions?: (i: Instrument) => React.ReactNode;
  autoFocus?: boolean;
}

/** Instrument search with keyboard navigation. Press "/" anywhere to focus it. */
export function SearchBox({ placeholder = 'Search stocks, F&O, indices (press /)', onPick, actions, autoFocus }: Props) {
  const [q, setQ] = useState('');
  const [hits, setHits] = useState<Instrument[]>([]);
  const [hl, setHl] = useState(0);
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const tag = (e.target as HTMLElement)?.tagName;
      if (e.key === '/' && tag !== 'INPUT' && tag !== 'TEXTAREA') {
        e.preventDefault();
        ref.current?.focus();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  useEffect(() => {
    if (!q.trim()) {
      setHits([]);
      return;
    }
    const t = window.setTimeout(() => {
      api.get<Instrument[]>(`/instruments/search?q=${enc(q)}&limit=25`).then((h) => {
        setHits(h);
        setHl(0);
      }).catch(() => setHits([]));
    }, 150);
    return () => window.clearTimeout(t);
  }, [q]);

  const pick = (i: Instrument) => {
    onPick(i);
    setQ('');
    setOpen(false);
    ref.current?.blur();
  };

  return (
    <>
      <input
        ref={ref}
        className="input"
        value={q}
        autoFocus={autoFocus}
        placeholder={placeholder}
        aria-label="Search instruments"
        onChange={(e) => {
          setQ(e.target.value);
          setOpen(true);
        }}
        onFocus={() => setOpen(true)}
        onBlur={() => window.setTimeout(() => setOpen(false), 150)}
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown') setHl((h) => Math.min(h + 1, hits.length - 1));
          else if (e.key === 'ArrowUp') setHl((h) => Math.max(h - 1, 0));
          else if (e.key === 'Enter' && hits[hl]) pick(hits[hl]);
          else if (e.key === 'Escape') {
            setQ('');
            ref.current?.blur();
          }
        }}
      />
      {open && hits.length > 0 && (
        <div className="dropdown" role="listbox">
          {hits.map((i, n) => (
            <div key={i.instrumentKey} className={`opt ${n === hl ? 'hl' : ''}`} onMouseDown={(e) => e.preventDefault()} onClick={() => pick(i)}>
              <div className="ellipsis">
                <div style={{ fontWeight: 600 }}>{i.symbol}</div>
                <div className="small faint ellipsis">
                  {i.type === 'EQ' ? i.name : i.type === 'INDEX' ? 'Index' : `${i.type === 'FUT' ? 'Future' : 'Option'} · lot ${i.lotSize} · ${expiryLabel(i.expiry)}`}
                </div>
              </div>
              <div className="acts" onClick={(e) => e.stopPropagation()}>
                <span className="tag">{i.type === 'EQ' ? i.exchange : i.type}</span>
                {actions?.(i)}
              </div>
            </div>
          ))}
        </div>
      )}
    </>
  );
}
