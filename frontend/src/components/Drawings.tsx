import { useCallback, useEffect, useMemo, useRef, useState, type PointerEvent as RPointerEvent, type ReactNode, type RefObject } from 'react';
import type { IChartApi, ISeriesApi, Logical } from 'lightweight-charts';
import { api, enc, type Candle } from '../api';

/**
 * Drawing tools for the chart: trend lines, rays, horizontal and vertical lines, channels, boxes,
 * Fibonacci retracements, long/short position planners, a measure tool, arrows and text.
 *
 * Drawings are anchored to (time, price), so they stay in place when you pan, zoom or switch
 * interval, and they are saved per instrument in the browser.
 */

export type Kind =
  | 'trend' | 'ray' | 'extended' | 'arrow' | 'hline' | 'hray' | 'vline'
  | 'channel' | 'rect' | 'fib' | 'long' | 'short' | 'measure' | 'text';
type Tool = 'cursor' | Kind;
export interface Pt { t: number; p: number }
export interface Drawing { id: string; kind: Kind; pts: Pt[]; color: string; text?: string }
export interface PositionPlan { side: 'BUY' | 'SELL'; entry: number; stop: number; target: number }

const NEED: Record<Kind, number> = {
  trend: 2, ray: 2, extended: 2, arrow: 2, hline: 1, hray: 1, vline: 1, channel: 3, rect: 2, fib: 2, long: 1, short: 1, measure: 2, text: 1,
};
const COLORS = ['#a78bfa', '#38bdf8', '#22c55e', '#f87171', '#f59e0b', 'var(--text)', '#64748b'];
const DEFAULT_COLOR: Partial<Record<Kind, string>> = { rect: '#38bdf8', fib: '#f59e0b', measure: '#38bdf8', text: 'var(--text)', channel: '#38bdf8' };
const FIB = [0, 0.236, 0.382, 0.5, 0.618, 0.786, 1];
const INTERVAL_SEC: Record<string, number> = { '1m': 60, '3m': 180, '5m': 300, '15m': 900, '30m': 1800, '1h': 3600, '1D': 86400, '1W': 604800 };
const UP = 'rgba(34,197,94,', DOWN = 'rgba(248,113,113,';

const I = (d: ReactNode) => <svg viewBox="0 0 20 20" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round">{d}</svg>;
const dot = (x: number, y: number) => <circle cx={x} cy={y} r="1.8" fill="currentColor" />;
const TOOLS: { id: Tool; label: string; key?: string; icon: ReactNode }[] = [
  { id: 'cursor', label: 'Cursor (Esc)', icon: I(<path d="M5 3l10 6-4.5 1.2L13 16l-2 1-2.5-5.6L5 14z" fill="currentColor" stroke="none" />) },
  { id: 'trend', label: 'Trend line', key: 't', icon: I(<><path d="M4 16L16 4" />{dot(4, 16)}{dot(16, 4)}</>) },
  { id: 'ray', label: 'Ray', icon: I(<><path d="M4 15L19 3" />{dot(4, 15)}{dot(10, 10.2)}</>) },
  { id: 'extended', label: 'Extended line', icon: I(<><path d="M1 18L19 2" />{dot(7, 12.7)}{dot(13, 7.3)}</>) },
  { id: 'hline', label: 'Horizontal line', key: 'h', icon: I(<><path d="M1 10h18" />{dot(10, 10)}</>) },
  { id: 'hray', label: 'Horizontal ray', icon: I(<><path d="M5 10h14" />{dot(5, 10)}</>) },
  { id: 'vline', label: 'Vertical line', key: 'v', icon: I(<><path d="M10 1v18" />{dot(10, 10)}</>) },
  { id: 'channel', label: 'Parallel channel', icon: I(<><path d="M2 13L14 3M6 18L18 8" /></>) },
  { id: 'rect', label: 'Rectangle (box)', key: 'r', icon: I(<rect x="3" y="5" width="14" height="10" rx="1" />) },
  { id: 'fib', label: 'Fib retracement', key: 'f', icon: I(<><path d="M2 4h16M2 8h16M2 11.5h16M2 16h16" strokeWidth="1.3" /></>) },
  { id: 'long', label: 'Long position (plan a buy)', icon: I(<><rect x="3" y="3" width="14" height="7" fill="rgba(34,197,94,.35)" stroke="none" /><rect x="3" y="10" width="14" height="6" fill="rgba(248,113,113,.35)" stroke="none" /><path d="M3 10h14" /></>) },
  { id: 'short', label: 'Short position (plan a sell)', icon: I(<><rect x="3" y="4" width="14" height="6" fill="rgba(248,113,113,.35)" stroke="none" /><rect x="3" y="10" width="14" height="7" fill="rgba(34,197,94,.35)" stroke="none" /><path d="M3 10h14" /></>) },
  { id: 'measure', label: 'Measure (price and time range)', key: 'm', icon: I(<><path d="M3 17L17 3M3 17h5M3 17v-5M17 3h-5M17 3v5" /></>) },
  { id: 'arrow', label: 'Arrow', icon: I(<><path d="M4 16L16 4M9 4h7v7" /></>) },
  { id: 'text', label: 'Text note', icon: I(<><path d="M4 4h12M10 4v13" strokeWidth="2" /></>) },
];

function storageName(key: string) {
  return `downstocks.drawings.${key}`;
}

function load(key: string): Drawing[] {
  try {
    const raw = localStorage.getItem(storageName(key));
    if (raw) return JSON.parse(raw);
    // Older builds saved flat levels under a different name: bring them across as horizontal lines.
    const old = JSON.parse(localStorage.getItem(`downstocks.lines.${key}`) ?? '[]') as { id: string; price: number; color: string }[];
    return old.map((l) => ({ id: l.id, kind: 'hline' as const, pts: [{ t: 0, p: l.price }], color: l.color }));
  } catch {
    return [];
  }
}

const r2 = (n: number) => Math.round(n * 100) / 100;
const fmt = (n: number) => n.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const newId = () => Math.random().toString(36).slice(2, 10);

interface Props {
  chart: RefObject<IChartApi | null>;
  series: RefObject<ISeriesApi<'Candlestick'> | null>;
  candles: Candle[];
  interval: string;
  storageKey: string;
  offset: number; // seconds added to candle times for display
  onTrade?: (plan: PositionPlan) => void;
}

type Drag =
  | { mode: 'move'; id: string; start: { l: number; p: number }; orig: Drawing }
  | { mode: 'handle'; id: string; idx: number; orig: Drawing };

export function Drawings({ chart, series, candles, interval, storageKey, offset, onTrade }: Props) {
  const svg = useRef<SVGSVGElement>(null);
  const [drawings, setDrawings] = useState<Drawing[]>(() => load(storageKey));
  const [tool, setTool] = useState<Tool>('cursor');
  const [selected, setSelected] = useState<string | null>(null);
  const [draft, setDraft] = useState<Drawing | null>(null);
  const [hoverPt, setHoverPt] = useState<{ x: number; y: number } | null>(null);
  const [magnet, setMagnet] = useState(() => localStorage.getItem('downstocks.magnet') !== 'off');
  const [hidden, setHidden] = useState(false);
  const [drag, setDrag] = useState<Drag | null>(null);
  const [, setTick] = useState(0);
  const history = useRef<Drawing[][]>([]);
  const downAt = useRef<{ x: number; y: number } | null>(null);

  const times = useMemo(() => candles.map((c) => c.t + offset), [candles, offset]);
  const barSec = INTERVAL_SEC[interval] ?? 300;

  // Drawings live in the server database (with your orders and trades); the browser keeps a copy so the
  // chart shows them instantly. Nothing is saved back until the server copy has been read, so an old
  // browser copy can never overwrite newer drawings.
  const synced = useRef(false);
  const drawingsRef = useRef(drawings);
  drawingsRef.current = drawings;
  const lastSaved = useRef<string>('');
  const [syncError, setSyncError] = useState(false);
  useEffect(() => {
    let alive = true;
    api.get<{ saved: boolean; json?: string }>(`/drawings?key=${enc(storageKey)}`)
      .then((r) => {
        if (!alive) return;
        if (r.saved && r.json) {
          lastSaved.current = r.json;
          setDrawings(JSON.parse(r.json) as Drawing[]);
        } else if (drawingsRef.current.length) {
          // First time on the server: upload what this browser had.
          lastSaved.current = JSON.stringify(drawingsRef.current);
          api.put(`/drawings?key=${enc(storageKey)}`, drawingsRef.current).catch(() => setSyncError(true));
        }
        synced.current = true;
      })
      .catch(() => alive && setSyncError(true));
    return () => {
      alive = false;
    };
  }, [storageKey]);

  useEffect(() => {
    const json = JSON.stringify(drawings);
    try {
      localStorage.setItem(storageName(storageKey), json);
    } catch {
      /* storage full or blocked */
    }
    if (!synced.current || drag) return; // save once a drag ends, not on every mouse move
    if (json === lastSaved.current) return;
    const h = window.setTimeout(() => {
      api.put(`/drawings?key=${enc(storageKey)}`, drawings)
        .then(() => { lastSaved.current = json; setSyncError(false); })
        .catch(() => setSyncError(true));
    }, 400);
    return () => window.clearTimeout(h);
  }, [drawings, storageKey, drag]);
  useEffect(() => localStorage.setItem('downstocks.magnet', magnet ? 'on' : 'off'), [magnet]);

  // ---- time <-> bar index (fractional, extrapolated past both ends)
  const timeToLogical = useCallback((t: number) => {
    const n = times.length;
    if (!n) return 0;
    if (t <= times[0]) return (t - times[0]) / barSec;
    if (t >= times[n - 1]) return n - 1 + (t - times[n - 1]) / barSec;
    let lo = 0, hi = n - 1;
    while (hi - lo > 1) {
      const mid = (lo + hi) >> 1;
      if (times[mid] <= t) lo = mid; else hi = mid;
    }
    return lo + (t - times[lo]) / (times[hi] - times[lo]);
  }, [times, barSec]);

  const logicalToTime = useCallback((l: number) => {
    const n = times.length;
    if (!n) return 0;
    if (l <= 0) return times[0] + l * barSec;
    if (l >= n - 1) return times[n - 1] + (l - (n - 1)) * barSec;
    const i = Math.floor(l);
    return times[i] + (l - i) * (times[i + 1] - times[i]);
  }, [times, barSec]);

  // ---- viewport: where bar 0 sits and how wide a bar is, plus the plot area
  const viewport = () => {
    const c = chart.current, el = svg.current;
    if (!c || !el || !series.current) return null;
    const ts = c.timeScale();
    const x0 = ts.logicalToCoordinate(0 as Logical), x1 = ts.logicalToCoordinate(1 as Logical);
    if (x0 == null || x1 == null) return null;
    const w = el.clientWidth, h = el.clientHeight;
    return { x0, sp: x1 - x0 || 1, w, h, plotW: w - c.priceScale('right').width(), plotH: h - ts.height() };
  };

  // Redraw whenever the chart pans, zooms, rescales or resizes.
  useEffect(() => {
    let raf = 0, last = '';
    const loop = () => {
      const vp = viewport(), s = series.current;
      const sig = vp && s ? `${vp.x0.toFixed(1)}|${vp.sp.toFixed(4)}|${vp.w}|${vp.h}|${vp.plotW}|${vp.plotH}|${s.priceToCoordinate(1000)?.toFixed(2)}|${s.priceToCoordinate(2000)?.toFixed(2)}` : '';
      if (sig !== last) {
        last = sig;
        setTick((t) => t + 1);
      }
      raf = requestAnimationFrame(loop);
    };
    raf = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(raf);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const vp = viewport();
  const s = series.current;
  const X = (t: number) => (vp ? vp.x0 + timeToLogical(t) * vp.sp : NaN);
  const Y = (p: number) => s?.priceToCoordinate(p) ?? NaN;

  const local = (e: { clientX: number; clientY: number }) => {
    const r = svg.current!.getBoundingClientRect();
    return { x: e.clientX - r.left, y: e.clientY - r.top };
  };

  /** Screen point to anchor. Snaps to whole bars, and with the magnet on, to the nearest open/high/low/close. */
  const toPt = (x: number, y: number, snap = magnet): Pt | null => {
    if (!vp || !s) return null;
    const l = Math.round((x - vp.x0) / vp.sp);
    let p: number | null = s.coordinateToPrice(y);
    if (p == null) return null;
    const c = candles[l];
    if (snap && c) {
      let best = p, dist = 28;
      for (const v of [c.o, c.h, c.l, c.c]) {
        const d = Math.abs(Y(v) - y);
        if (d < dist) { dist = d; best = v; }
      }
      p = best;
    }
    return { t: logicalToTime(l), p: r2(p) };
  };

  const remember = () => {
    history.current.push(drawings);
    if (history.current.length > 60) history.current.shift();
  };
  const undo = () => {
    const prev = history.current.pop();
    if (prev) { setDrawings(prev); setSelected(null); }
  };
  const remove = (id: string) => {
    remember();
    setDrawings((ds) => ds.filter((d) => d.id !== id));
    setSelected(null);
  };
  const update = (id: string, patch: Partial<Drawing>) => {
    remember();
    setDrawings((ds) => ds.map((d) => (d.id === id ? { ...d, ...patch } : d)));
  };

  const finish = (d: Drawing) => {
    remember();
    setDrawings((ds) => [...ds, d]);
    setSelected(d.id);
    setDraft(null);
    setTool('cursor');
  };

  /** Default stop and target for a position plan: stop about one average bar range away, target at 1.5R. */
  const positionDefaults = (kind: 'long' | 'short', at: Pt): Pt[] => {
    const recent = candles.slice(-14);
    const atr = recent.length ? recent.reduce((a, c) => a + (c.h - c.l), 0) / recent.length : at.p * 0.005;
    const risk = Math.max(atr * 1.5, at.p * 0.002);
    const dir = kind === 'long' ? 1 : -1;
    const end = logicalToTime(timeToLogical(at.t) + 20);
    return [at, { t: end, p: r2(at.p + dir * risk * 1.5) }, { t: at.t, p: r2(at.p - dir * risk) }];
  };

  // ---- creating
  const onDown = (e: RPointerEvent<SVGSVGElement>) => {
    if (tool === 'cursor' || e.button !== 0) return;
    const { x, y } = local(e);
    const pt = toPt(x, y);
    if (!pt) return;
    downAt.current = { x, y };
    if (!draft) {
      const kind = tool;
      const base = { id: newId(), kind, color: DEFAULT_COLOR[kind] ?? '#a78bfa' };
      if (NEED[kind] === 1) {
        if (kind === 'long' || kind === 'short') return finish({ ...base, pts: positionDefaults(kind, pt) });
        if (kind === 'text') {
          const text = window.prompt('Note text', '');
          if (!text) return setTool('cursor');
          return finish({ ...base, pts: [pt], text });
        }
        return finish({ ...base, pts: [pt] });
      }
      setDraft({ ...base, pts: [pt, pt] });
      svg.current?.setPointerCapture(e.pointerId);
      return;
    }
    const pts = [...draft.pts.slice(0, -1), pt];
    if (pts.length < NEED[draft.kind]) setDraft({ ...draft, pts: [...pts, pt] });
    else finish({ ...draft, pts });
  };

  const onMove = (e: RPointerEvent<SVGSVGElement>) => {
    const { x, y } = local(e);
    if (tool !== 'cursor') setHoverPt({ x, y });
    if (!draft) return;
    const pt = toPt(x, y);
    if (pt) setDraft({ ...draft, pts: [...draft.pts.slice(0, -1), pt] });
  };

  const onUp = (e: RPointerEvent<SVGSVGElement>) => {
    if (!draft || !downAt.current) return;
    const { x, y } = local(e);
    const moved = Math.hypot(x - downAt.current.x, y - downAt.current.y) > 6;
    downAt.current = null;
    if (!moved || draft.pts.length !== 2) return; // a click: wait for the next click
    if (NEED[draft.kind] === 2) finish(draft);
    else setDraft({ ...draft, pts: [...draft.pts, draft.pts[1]] });
  };

  // ---- editing: drag a drawing or one of its handles
  const startMove = (d: Drawing) => (e: RPointerEvent) => {
    if (tool !== 'cursor' || e.button !== 0 || !vp || !s) return;
    e.stopPropagation();
    e.preventDefault();
    setSelected(d.id);
    const { x, y } = local(e);
    remember();
    setDrag({ mode: 'move', id: d.id, start: { l: (x - vp.x0) / vp.sp, p: s.coordinateToPrice(y) ?? 0 }, orig: d });
  };
  const startHandle = (d: Drawing, idx: number) => (e: RPointerEvent) => {
    if (tool !== 'cursor' || e.button !== 0) return;
    e.stopPropagation();
    e.preventDefault();
    remember();
    setDrag({ mode: 'handle', id: d.id, idx, orig: d });
  };

  useEffect(() => {
    if (!drag) return;
    const move = (e: PointerEvent) => {
      const v = viewport(), sr = series.current;
      if (!v || !sr) return;
      const { x, y } = local(e);
      let next: Drawing;
      if (drag.mode === 'move') {
        const dl = Math.round((x - v.x0) / v.sp - drag.start.l);
        const dp = (sr.coordinateToPrice(y) ?? drag.start.p) - drag.start.p;
        next = { ...drag.orig, pts: drag.orig.pts.map((p) => ({ t: logicalToTime(timeToLogical(p.t) + dl), p: r2(p.p + dp) })) };
      } else {
        const pt = toPt(x, y);
        if (!pt) return;
        next = applyHandle(drag.orig, drag.idx, pt);
      }
      setDrawings((ds) => ds.map((d) => (d.id === drag.id ? next : d)));
    };
    const up = () => setDrag(null);
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
    return () => {
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [drag, timeToLogical, logicalToTime, magnet, candles]);

  // Clicking empty chart space clears the selection.
  useEffect(() => {
    const host = svg.current?.parentElement;
    if (!host) return;
    const down = (e: PointerEvent) => {
      const t = e.target as Element;
      if (!t.closest('[data-drawing]') && !t.closest('.draw-bar') && !t.closest('.draw-edit')) setSelected(null);
    };
    host.addEventListener('pointerdown', down);
    return () => host.removeEventListener('pointerdown', down);
  }, []);

  // Keyboard: Esc, Delete, Ctrl/Cmd+Z and a few tool shortcuts (Alt + letter).
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const el = e.target as HTMLElement;
      if (el.closest('input, textarea, select, [contenteditable]') || document.querySelector('.ticket-wrap')) return;
      if (e.key === 'Escape') {
        setDraft(null);
        setTool('cursor');
        setSelected(null);
      } else if ((e.key === 'Delete' || e.key === 'Backspace') && selected) {
        e.preventDefault();
        remove(selected);
      } else if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'z') {
        e.preventDefault();
        undo();
      } else if (e.altKey && !e.metaKey && !e.ctrlKey) {
        const t = TOOLS.find((x) => x.key && e.code === `Key${x.key.toUpperCase()}`);
        if (t) {
          e.preventDefault();
          setDraft(null);
          setTool(t.id);
        }
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  });

  const pick = (t: Tool) => {
    setDraft(null);
    setHoverPt(null);
    setSelected(null);
    setTool((cur) => (cur === t && t !== 'cursor' ? 'cursor' : t));
  };

  const sel = drawings.find((d) => d.id === selected) ?? null;
  const clipId = `clip-${storageKey.replace(/[^a-z0-9]/gi, '')}`;

  return (
    <>
      <div className="draw-bar" role="toolbar" aria-label="Drawing tools">
        {TOOLS.map((t) => (
          <button key={t.id} className={tool === t.id ? 'active' : ''} title={t.key ? `${t.label} (Alt+${t.key.toUpperCase()})` : t.label}
            aria-label={t.label} aria-pressed={tool === t.id} onClick={() => pick(t.id)}>
            {t.icon}
          </button>
        ))}
        <span className="sep" />
        <button className={magnet ? 'active' : ''} title={`Magnet: snap to open/high/low/close (${magnet ? 'on' : 'off'})`} aria-label="Magnet" aria-pressed={magnet} onClick={() => setMagnet((m) => !m)}>
          {I(<path d="M5 3v7a5 5 0 0010 0V3M5 6h3M12 6h3" />)}
        </button>
        <button className={hidden ? 'active' : ''} title={hidden ? 'Show drawings' : 'Hide drawings'} aria-label="Hide drawings" aria-pressed={hidden} onClick={() => setHidden((h) => !h)}>
          {hidden ? I(<><path d="M2 10s3-5 8-5 8 5 8 5-3 5-8 5-8-5-8-5z" /><path d="M3 17L17 3" /></>) : I(<><path d="M2 10s3-5 8-5 8 5 8 5-3 5-8 5-8-5-8-5z" /><circle cx="10" cy="10" r="2.2" /></>)}
        </button>
        <button title="Undo (Ctrl/Cmd+Z)" aria-label="Undo" onClick={undo} disabled={!history.current.length}>
          {I(<path d="M7 5L3 9l4 4M3 9h9a5 5 0 010 10h-2" />)}
        </button>
        <button title="Remove all drawings on this chart" aria-label="Remove all drawings" disabled={!drawings.length}
          onClick={() => { remember(); setDrawings([]); setSelected(null); }}>
          {I(<path d="M4 6h12M8 6V4h4v2M6 6l1 11h6l1-11" />)}
        </button>
      </div>

      {tool !== 'cursor' && (
        <div className="chart-hint">
          {TOOLS.find((t) => t.id === tool)?.label}: {hintFor(tool, draft)} · Esc to cancel
        </div>
      )}

      {syncError && tool === 'cursor' && (
        <div className="chart-hint">Drawings couldn't be saved to the server; kept in this browser for now</div>
      )}

      {sel && !drag && (
        <div className="draw-edit">
          {COLORS.map((c) => (
            <button key={c} className={`swatch ${sel.color === c ? 'on' : ''}`} style={{ background: c }} aria-label={`Colour ${c}`} onClick={() => update(sel.id, { color: c })} />
          ))}
          {sel.kind === 'text' && (
            <button className="btn sm" onClick={() => { const t = window.prompt('Note text', sel.text ?? ''); if (t) update(sel.id, { text: t }); }}>Edit text</button>
          )}
          {(sel.kind === 'long' || sel.kind === 'short') && onTrade && (
            <button className={`btn sm ${sel.kind === 'long' ? 'buy' : 'sell'}`}
              onClick={() => onTrade({ side: sel.kind === 'long' ? 'BUY' : 'SELL', entry: sel.pts[0].p, target: sel.pts[1].p, stop: sel.pts[2].p })}>
              {sel.kind === 'long' ? 'Buy' : 'Sell'} with this plan
            </button>
          )}
          <button className="btn sm ghost" onClick={() => remove(sel.id)} title="Delete (Del)">Delete</button>
        </div>
      )}

      <svg ref={svg} className={`draw-layer ${tool !== 'cursor' ? 'drawing' : ''}`} onPointerDown={onDown} onPointerMove={onMove} onPointerUp={onUp}
        onPointerLeave={() => setHoverPt(null)}>
        {vp && s && (
          <>
            <defs>
              <clipPath id={clipId}><rect x="0" y="0" width={Math.max(0, vp.plotW)} height={Math.max(0, vp.plotH)} /></clipPath>
            </defs>
            {!hidden && [...drawings, ...(draft ? [draft] : [])].map((d) => {
              const isSel = d.id === selected || d === draft;
              return (
                <Shape key={d.id} d={d} X={X} Y={Y} vp={vp} clipId={clipId} selected={isSel} interactive={tool === 'cursor' && d !== draft}
                  onBody={startMove(d)} onHandle={(i) => startHandle(d, i)} timeLabel={(t) => timeLabel(t, interval)}
                  bars={(a, b) => Math.round(Math.abs(timeToLogical(b) - timeToLogical(a)))} />
              );
            })}
            {tool !== 'cursor' && hoverPt && hoverPt.x < vp.plotW && hoverPt.y < vp.plotH && (
              <g pointerEvents="none">
                <path d={`M0 ${hoverPt.y}H${vp.plotW}M${hoverPt.x} 0V${vp.plotH}`} stroke="var(--muted)" strokeDasharray="3 4" strokeWidth="1" />
                <AxisLabel x={vp.plotW} y={hoverPt.y} w={vp.w - vp.plotW} text={fmt(s.coordinateToPrice(hoverPt.y) ?? 0)} color="var(--muted)" />
              </g>
            )}
          </>
        )}
      </svg>
    </>
  );
}

function hintFor(tool: Tool, draft: Drawing | null) {
  if (tool === 'long' || tool === 'short') return 'click where you would enter';
  if (tool === 'text') return 'click where the note goes';
  if (NEED[tool as Kind] === 1) return 'click to place';
  if (!draft) return 'click (or press and drag) the first point';
  if (tool === 'channel' && draft.pts.length === 3) return 'click to set the channel width';
  return 'click the second point';
}

function timeLabel(t: number, interval: string) {
  const iso = new Date(t * 1000).toISOString();
  return ['1D', '1W'].includes(interval) ? iso.slice(0, 10) : `${iso.slice(5, 10)} ${iso.slice(11, 16)}`;
}

function applyHandle(d: Drawing, idx: number, pt: Pt): Drawing {
  const pts = d.pts.map((p) => ({ ...p }));
  if (d.kind === 'long' || d.kind === 'short') {
    // 0 entry (moves the left edge too), 1 target price, 2 stop price, 3 right edge
    if (idx === 0) { pts[0] = pt; pts[2].t = pt.t; }
    else if (idx === 1) pts[1].p = pt.p;
    else if (idx === 2) pts[2].p = pt.p;
    else pts[1].t = pt.t;
  } else if (d.kind === 'rect' || d.kind === 'measure') {
    // corners: 0 and 1 are the anchors, 2 and 3 the other two corners
    if (idx < 2) pts[idx] = pt;
    else if (idx === 2) { pts[0].p = pt.p; pts[1].t = pt.t; }
    else { pts[0].t = pt.t; pts[1].p = pt.p; }
  } else {
    pts[idx] = pt;
  }
  return { ...d, pts };
}

interface ShapeProps {
  d: Drawing;
  X: (t: number) => number;
  Y: (p: number) => number;
  vp: { w: number; h: number; plotW: number; plotH: number };
  clipId: string;
  selected: boolean;
  interactive: boolean;
  onBody: (e: RPointerEvent) => void;
  onHandle: (i: number) => (e: RPointerEvent) => void;
  timeLabel: (t: number) => string;
  bars: (a: number, b: number) => number;
}

/** Extend the segment a→b past b (and past a when both) far enough to leave the plot. */
function extend(ax: number, ay: number, bx: number, by: number, back: boolean) {
  const len = Math.hypot(bx - ax, by - ay) || 1, k = 6000 / len;
  return {
    x1: back ? ax - (bx - ax) * k : ax, y1: back ? ay - (by - ay) * k : ay,
    x2: bx + (bx - ax) * k, y2: by + (by - ay) * k,
  };
}

function Shape({ d, X, Y, vp, clipId, selected, interactive, onBody, onHandle, timeLabel, bars }: ShapeProps) {
  const c = d.color;
  const pe = interactive ? undefined : 'none';
  const body = { onPointerDown: onBody, style: { cursor: interactive ? 'move' : undefined } };
  const hit = (props: Record<string, unknown>) => (
    <line {...props} stroke="transparent" strokeWidth={14} pointerEvents={interactive ? 'stroke' : 'none'} {...body} />
  );
  const handles: [number, number][] = [];
  const els: ReactNode[] = [];
  const labels: ReactNode[] = [];
  const [a, b, e3] = d.pts;
  const ax = X(a.t), ay = Y(a.p);
  const sw = selected ? 2 : 1.5;

  switch (d.kind) {
    case 'trend': case 'ray': case 'extended': case 'arrow': {
      const bx = X(b.t), by = Y(b.p);
      const seg = d.kind === 'trend' || d.kind === 'arrow' ? { x1: ax, y1: ay, x2: bx, y2: by } : extend(ax, ay, bx, by, d.kind === 'extended');
      els.push(<line key="l" {...seg} stroke={c} strokeWidth={sw} />, <g key="h">{hit(seg)}</g>);
      if (d.kind === 'arrow') {
        const ang = Math.atan2(by - ay, bx - ax), s = 11;
        const p1 = `${bx - s * Math.cos(ang - 0.45)},${by - s * Math.sin(ang - 0.45)}`;
        const p2 = `${bx - s * Math.cos(ang + 0.45)},${by - s * Math.sin(ang + 0.45)}`;
        els.push(<polygon key="a" points={`${bx},${by} ${p1} ${p2}`} fill={c} />);
      }
      handles.push([ax, ay], [bx, by]);
      break;
    }
    case 'hline': case 'hray': {
      const x1 = d.kind === 'hline' ? 0 : ax;
      const seg = { x1, y1: ay, x2: vp.plotW, y2: ay };
      els.push(<line key="l" {...seg} stroke={c} strokeWidth={sw} strokeDasharray={d.kind === 'hline' ? '6 4' : undefined} />, <g key="h">{hit(seg)}</g>);
      labels.push(<AxisLabel key="p" x={vp.plotW} y={ay} w={vp.w - vp.plotW} text={fmt(a.p)} color={c} />);
      handles.push([d.kind === 'hline' ? Math.min(vp.plotW - 30, Math.max(30, vp.plotW / 2)) : ax, ay]);
      break;
    }
    case 'vline': {
      const seg = { x1: ax, y1: 0, x2: ax, y2: vp.plotH };
      els.push(<line key="l" {...seg} stroke={c} strokeWidth={sw} />, <g key="h">{hit(seg)}</g>);
      labels.push(<TimeLabel key="t" x={ax} y={vp.plotH} text={timeLabel(a.t)} color={c} />);
      handles.push([ax, vp.plotH / 2]);
      break;
    }
    case 'channel': {
      const bx = X(b.t), by = Y(b.p);
      const off = e3 ? Y(e3.p) - (ay + ((by - ay) * (X(e3.t) - ax)) / (bx - ax || 1)) : 0;
      const s1 = { x1: ax, y1: ay, x2: bx, y2: by }, s2 = { x1: ax, y1: ay + off, x2: bx, y2: by + off };
      els.push(
        <polygon key="f" points={`${ax},${ay} ${bx},${by} ${bx},${by + off} ${ax},${ay + off}`} fill={c} fillOpacity={0.08} pointerEvents={interactive ? 'all' : 'none'} {...body} />,
        <line key="l1" {...s1} stroke={c} strokeWidth={sw} />, <line key="l2" {...s2} stroke={c} strokeWidth={sw} />,
        <line key="m" x1={ax} y1={ay + off / 2} x2={bx} y2={by + off / 2} stroke={c} strokeWidth={1} strokeDasharray="4 4" opacity={0.6} />,
        <g key="h1">{hit(s1)}</g>, <g key="h2">{hit(s2)}</g>,
      );
      handles.push([ax, ay], [bx, by]);
      if (e3) handles.push([(ax + bx) / 2, (ay + by) / 2 + off]);
      break;
    }
    case 'rect': case 'measure': {
      const bx = X(b.t), by = Y(b.p);
      const x = Math.min(ax, bx), y = Math.min(ay, by), w = Math.abs(bx - ax), h = Math.abs(by - ay);
      const upMove = b.p >= a.p;
      const fill = d.kind === 'measure' ? (upMove ? `${UP}.16)` : `${DOWN}.16)`) : c;
      els.push(<rect key="r" x={x} y={y} width={w} height={h} fill={fill} fillOpacity={d.kind === 'rect' ? 0.12 : 1}
        stroke={d.kind === 'measure' ? (upMove ? `${UP}.8)` : `${DOWN}.8)`) : c} strokeWidth={sw} pointerEvents={interactive ? 'all' : 'none'} {...body} />);
      if (d.kind === 'measure') {
        const diff = b.p - a.p, pctv = a.p ? (diff / a.p) * 100 : 0;
        els.push(<line key="v" x1={bx} y1={ay} x2={bx} y2={by} stroke={upMove ? `${UP}.9)` : `${DOWN}.9)`} markerEnd="" strokeWidth={1} />);
        labels.push(<Tag maxX={vp.plotW} key="m" x={(ax + bx) / 2} y={upMove ? y - 14 : y + h + 14}
          text={`${diff >= 0 ? '+' : ''}${fmt(diff)} (${diff >= 0 ? '+' : ''}${pctv.toFixed(2)}%) · ${bars(a.t, b.t)} bars`} bg={upMove ? '#16a34a' : '#dc2626'} />);
      }
      handles.push([ax, ay], [bx, by], [bx, ay], [ax, by]);
      break;
    }
    case 'fib': {
      const bx = X(b.t), by = Y(b.p);
      const x1 = Math.min(ax, bx);
      els.push(<line key="d" x1={ax} y1={ay} x2={bx} y2={by} stroke={c} strokeWidth={1} strokeDasharray="4 4" opacity={0.7} />);
      FIB.forEach((lv, i) => {
        const price = b.p - (b.p - a.p) * lv, yy = Y(price);
        const seg = { x1, y1: yy, x2: vp.plotW, y2: yy };
        if (i < FIB.length - 1) {
          const y2 = Y(b.p - (b.p - a.p) * FIB[i + 1]);
          els.push(<rect key={`f${i}`} x={x1} y={Math.min(yy, y2)} width={Math.max(0, vp.plotW - x1)} height={Math.abs(y2 - yy)} fill={c} fillOpacity={i % 2 ? 0.05 : 0.09} pointerEvents="none" />);
        }
        els.push(<line key={`l${i}`} {...seg} stroke={c} strokeWidth={lv === 0.5 || lv === 0.618 ? sw : 1} opacity={lv === 0 || lv === 1 ? 1 : 0.85} />, <g key={`h${i}`}>{hit(seg)}</g>);
        labels.push(<text key={`t${i}`} x={x1 + 4} y={yy - 3} fill={c} fontSize={10.5} pointerEvents="none" style={{ paintOrder: 'stroke', stroke: 'var(--panel)', strokeWidth: 3 }}>{`${lv} (${fmt(price)})`}</text>);
      });
      handles.push([ax, ay], [bx, by]);
      break;
    }
    case 'long': case 'short': {
      const entry = a.p, target = b.p, stop = e3.p;
      const x2 = X(b.t), yT = Y(target), yS = Y(stop);
      const x = Math.min(ax, x2), w = Math.abs(x2 - ax);
      const risk = Math.abs(entry - stop), reward = Math.abs(target - entry);
      const qty = risk > 0 ? Math.floor(500 / risk) : 0;
      els.push(
        <rect key="t" x={x} y={Math.min(ay, yT)} width={w} height={Math.abs(yT - ay)} fill={`${UP}.2)`} stroke={`${UP}.6)`} strokeWidth={1} pointerEvents={interactive ? 'all' : 'none'} {...body} />,
        <rect key="s" x={x} y={Math.min(ay, yS)} width={w} height={Math.abs(yS - ay)} fill={`${DOWN}.2)`} stroke={`${DOWN}.6)`} strokeWidth={1} pointerEvents={interactive ? 'all' : 'none'} {...body} />,
        <line key="e" x1={x} y1={ay} x2={x + w} y2={ay} stroke="var(--muted)" strokeWidth={1.5} />,
      );
      const cx = x + w / 2;
      const targetUp = yT < ay;
      labels.push(
        <Tag maxX={vp.plotW} key="lt" x={cx} y={targetUp ? Math.min(yT, ay) - 12 : Math.max(yT, ay) + 12} bg="#16a34a"
          text={`Target ${fmt(target)} (${((reward / entry) * 100).toFixed(2)}%) · ₹${fmt(reward * qty)}`} />,
        <Tag maxX={vp.plotW} key="ls" x={cx} y={targetUp ? Math.max(yS, ay) + 12 : Math.min(yS, ay) - 12} bg="#dc2626"
          text={`Stop ${fmt(stop)} (${((risk / entry) * 100).toFixed(2)}%) · ₹${fmt(risk * qty)}`} />,
        <Tag maxX={vp.plotW} key="le" x={cx} y={ay} bg="#334155"
          text={`${d.kind === 'long' ? 'Long' : 'Short'} @ ${fmt(entry)} · R:R ${risk ? (reward / risk).toFixed(2) : '–'} · Qty ${qty} for ₹500 risk`} />,
      );
      handles.push([ax, ay], [ax, yT], [ax, yS], [x2, ay]);
      break;
    }
    case 'text': {
      const text = d.text ?? '';
      const w = text.length * 7.4 + 12;
      els.push(
        <rect key="b" x={ax - 4} y={ay - 16} width={w} height={22} rx={4} fill="var(--panel)" fillOpacity={0.7} stroke={selected ? c : 'transparent'} pointerEvents={interactive ? 'all' : 'none'} {...body} />,
        <text key="t" x={ax + 2} y={ay} fill={c} fontSize={13} fontWeight={600} pointerEvents="none">{text}</text>,
      );
      break;
    }
  }

  return (
    <g data-drawing={d.id} pointerEvents={pe}>
      <g clipPath={`url(#${clipId})`}>{els}</g>
      {labels}
      {selected && handles.map(([hx, hy], i) => (
        <circle key={i} cx={hx} cy={hy} r={5.5} fill="var(--panel)" stroke={c} strokeWidth={2}
          pointerEvents={interactive ? 'all' : 'none'} style={{ cursor: 'grab' }} onPointerDown={onHandle(i)} />
      ))}
    </g>
  );
}

function AxisLabel({ x, y, w, text, color }: { x: number; y: number; w: number; text: string; color: string }) {
  return (
    <g pointerEvents="none">
      <rect x={x} y={y - 9} width={Math.max(w, 56)} height={18} fill={color} rx={2} />
      <text x={x + 5} y={y + 4} fontSize={11} fill="var(--panel)" fontWeight={600}>{text}</text>
    </g>
  );
}

function TimeLabel({ x, y, text, color }: { x: number; y: number; text: string; color: string }) {
  const w = text.length * 6.6 + 10;
  return (
    <g pointerEvents="none">
      <rect x={x - w / 2} y={y + 2} width={w} height={18} fill={color} rx={2} />
      <text x={x} y={y + 15} fontSize={11} fill="var(--panel)" fontWeight={600} textAnchor="middle">{text}</text>
    </g>
  );
}

function Tag({ x: cx, y, text, bg, maxX }: { x: number; y: number; text: string; bg: string; maxX?: number }) {
  const w = text.length * 6.1 + 14;
  // Keep the label inside the plot so it never covers the price axis.
  const x = maxX ? Math.max(w / 2 + 2, Math.min(cx, maxX - w / 2 - 2)) : cx;
  return (
    <g pointerEvents="none">
      <rect x={x - w / 2} y={y - 9} width={w} height={18} rx={4} fill={bg} />
      <text x={x} y={y + 4} fontSize={11} fill="#fff" textAnchor="middle" fontWeight={600}>{text}</text>
    </g>
  );
}
