import { useEffect, useRef, useState } from 'react';
import { createChart, type IChartApi, type ISeriesApi, type UTCTimestamp } from 'lightweight-charts';
import { Link } from 'react-router-dom';
import { api, enc, type Candle, type MarketOverview, type QuoteView } from '../api';
import { usePoll } from '../hooks';
import { money, pct, tone } from '../format';

/** Live indices and popular stocks, refreshed every few seconds. Works without logging in. */
export function useOverview(ms = 4000) {
  return usePoll(() => api.get<MarketOverview>('/market/overview'), ms);
}

/** A number that flashes green or red for a moment when it changes. */
export function Price({ value, digits = 2 }: { value: number | undefined; digits?: number }) {
  const prev = useRef(value);
  const [flash, setFlash] = useState('');
  useEffect(() => {
    if (value != null && prev.current != null && value !== prev.current) {
      setFlash(value > prev.current ? 'flash-up' : 'flash-down');
      const t = window.setTimeout(() => setFlash(''), 700);
      prev.current = value;
      return () => window.clearTimeout(t);
    }
    prev.current = value;
  }, [value]);
  return <span className={`num ${flash}`}>{money(value, digits)}</span>;
}

export function Change({ q }: { q: QuoteView | undefined }) {
  if (q?.change == null) return <span className="muted">…</span>;
  return (
    <span className={`num ${tone(q.change)}`}>
      {q.change > 0 ? '▲' : q.change < 0 ? '▼' : ''} {pct(q.changePct)}
    </span>
  );
}

const shortName = (s: string) => s.replace('Nifty Fin Service', 'FINNIFTY').replace('Nifty Bank', 'BANKNIFTY').replace('Nifty 50', 'NIFTY 50');

/** A scrolling strip of live prices, like a stock exchange ticker. Pauses on hover. */
export function TickerTape({ quotes }: { quotes: QuoteView[] }) {
  if (!quotes.length) return <div className="tape" />;
  const items = [...quotes, ...quotes]; // twice, so the loop is seamless
  return (
    <div className="tape" aria-label="Live prices">
      <div className="tape-track" style={{ animationDuration: `${Math.max(30, quotes.length * 3)}s` }}>
        {items.map((q, i) => (
          <Link key={`${q.instrumentKey}-${i}`} to={`/chart/${enc(q.instrumentKey)}`} className="tape-item">
            <b>{shortName(q.symbol)}</b> <Price value={q.ltp} /> <Change q={q} />
          </Link>
        ))}
      </div>
    </div>
  );
}

function cssVar(name: string) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}

/** A small read-only candlestick chart that keeps itself up to date. */
export function MiniChart({ instrumentKey, interval = '5m', height = 260, theme }: {
  instrumentKey: string; interval?: string; height?: number; theme?: string;
}) {
  const box = useRef<HTMLDivElement>(null);
  const chart = useRef<IChartApi | null>(null);
  const series = useRef<ISeriesApi<'Candlestick'> | null>(null);
  const [empty, setEmpty] = useState(false);

  useEffect(() => {
    if (!box.current) return;
    const c = createChart(box.current, {
      autoSize: true,
      layout: { background: { color: 'transparent' }, textColor: cssVar('--muted'), fontSize: 10 },
      grid: { vertLines: { visible: false }, horzLines: { color: cssVar('--border') } },
      rightPriceScale: { borderVisible: false },
      timeScale: { borderVisible: false, timeVisible: true, secondsVisible: false },
      handleScroll: false,
      handleScale: false,
      crosshair: { vertLine: { labelVisible: false } },
    });
    series.current = c.addCandlestickSeries({
      upColor: cssVar('--up'), downColor: cssVar('--down'), borderVisible: false,
      wickUpColor: cssVar('--up'), wickDownColor: cssVar('--down'),
    });
    chart.current = c;
    const fit = new ResizeObserver(() => c.timeScale().fitContent());
    fit.observe(box.current);
    return () => {
      fit.disconnect();
      c.remove();
      chart.current = null;
    };
  }, [theme]);

  useEffect(() => {
    let alive = true;
    const load = () =>
      api.get<{ candles: Candle[] }>(`/candles?key=${enc(instrumentKey)}&interval=${interval}`)
        .then((r) => {
          if (!alive || !series.current) return;
          const data = r.candles.slice(-90).map((k) => ({ time: (k.t + 19800) as UTCTimestamp, open: k.o, high: k.h, low: k.l, close: k.c }));
          series.current.setData(data);
          setEmpty(!data.length);
          // Fit after layout: the chart may not have its final width on the first load.
          requestAnimationFrame(() => chart.current?.timeScale().fitContent());
        })
        .catch(() => alive && setEmpty(true));
    load();
    const t = window.setInterval(load, 10000);
    return () => {
      alive = false;
      window.clearInterval(t);
    };
  }, [instrumentKey, interval, theme]);

  return (
    <div className="mini-chart" style={{ height }}>
      <div ref={box} style={{ position: 'absolute', inset: 0 }} />
      {empty && <div className="mini-empty muted small">Chart loads during market hours</div>}
    </div>
  );
}
