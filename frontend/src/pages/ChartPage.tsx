import { useEffect, useMemo, useRef, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import {
  createChart, CrosshairMode, LineStyle, type IChartApi, type IPriceLine, type ISeriesApi, type SeriesMarker, type Time, type UTCTimestamp,
} from 'lightweight-charts';
import { api, enc, type Candle, type Instrument, type Order, type Position, type Trade } from '../api';
import { compact, expiryLabel, money, pct, tone } from '../format';
import { useApp, useQuote } from '../store';
import { Drawings, type PositionPlan } from '../components/Drawings';

const INTERVALS = ['1m', '3m', '5m', '15m', '30m', '1h', '1D', '1W'] as const;
const IST = 19800; // the chart shows UTC, so shift times to display Indian time

function cssVar(name: string) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}

export function ChartPage() {
  const key = decodeURIComponent(useParams().key ?? '');
  const navigate = useNavigate();
  const { openTicket, watchlists, reloadWatchlists, toast, version, theme, guest } = useApp();
  const q = useQuote(key);
  const [ins, setIns] = useState<Instrument | null>(null);
  const [interval, setIntervalName] = useState<(typeof INTERVALS)[number]>(() => {
    try {
      return (localStorage.getItem('downstocks.interval') as (typeof INTERVALS)[number]) || '5m';
    } catch {
      return '5m';
    }
  });
  const [candles, setCandles] = useState<Candle[]>([]);
  const [loading, setLoading] = useState(true);
  const [showVwap, setShowVwap] = useState(true);
  const [showEma, setShowEma] = useState(false);
  const [orders, setOrders] = useState<Order[]>([]);
  const [trades, setTrades] = useState<Trade[]>([]);
  const [positions, setPositions] = useState<Position[]>([]);
  const [hover, setHover] = useState<Candle | null>(null);

  const box = useRef<HTMLDivElement>(null);
  const chart = useRef<IChartApi | null>(null);
  const candleSeries = useRef<ISeriesApi<'Candlestick'> | null>(null);
  const volSeries = useRef<ISeriesApi<'Histogram'> | null>(null);
  const vwapSeries = useRef<ISeriesApi<'Line'> | null>(null);
  const emaSeries = useRef<ISeriesApi<'Line'> | null>(null);
  const priceLines = useRef<IPriceLine[]>([]);
  const fitted = useRef(false);
  useEffect(() => {
    try {
      localStorage.setItem('downstocks.interval', interval);
    } catch {
      /* ignore */
    }
  }, [interval]);

  useEffect(() => {
    api.get<Instrument>(`/instruments/${enc(key)}`).then(setIns).catch(() => setIns(null));
  }, [key]);
  useEffect(() => {
    if (ins) document.title = `${ins.symbol} Live Chart – Paper Trade ${ins.symbol} | DownStocks`;
  }, [ins]);

  // Orders, fills and positions for markers and lines.
  useEffect(() => {
    if (guest) return;
    api.get<Order[]>('/orders').then((o) => setOrders(o.filter((x) => x.instrumentKey === key))).catch(() => {});
    api.get<Trade[]>('/trades?date=all').then((t) => setTrades(t.filter((x) => x.instrumentKey === key))).catch(() => {});
    api.get<Position[]>('/positions').then((p) => setPositions(p.filter((x) => x.instrumentKey === key))).catch(() => {});
  }, [key, version, guest]);

  // Create the chart once per page.
  useEffect(() => {
    if (!box.current) return;
    const c = createChart(box.current, {
      autoSize: true,
      layout: { background: { color: cssVar('--panel') }, textColor: cssVar('--muted'), fontSize: 11 },
      grid: { vertLines: { color: cssVar('--border') }, horzLines: { color: cssVar('--border') } },
      rightPriceScale: { borderColor: cssVar('--border') },
      timeScale: { borderColor: cssVar('--border'), timeVisible: true, secondsVisible: false, rightOffset: 6 },
      crosshair: { mode: CrosshairMode.Normal },
    });
    chart.current = c;
    priceLines.current = []; // lines belonged to the previous chart
    candleSeries.current = c.addCandlestickSeries({
      upColor: cssVar('--up'), downColor: cssVar('--down'), borderVisible: false,
      wickUpColor: cssVar('--up'), wickDownColor: cssVar('--down'),
    });
    volSeries.current = c.addHistogramSeries({ priceScaleId: 'vol', priceFormat: { type: 'volume' }, lastValueVisible: false, priceLineVisible: false });
    c.priceScale('vol').applyOptions({ scaleMargins: { top: 0.8, bottom: 0 } });
    vwapSeries.current = c.addLineSeries({ color: '#38bdf8', lineWidth: 1, priceLineVisible: false, lastValueVisible: false, crosshairMarkerVisible: false });
    emaSeries.current = c.addLineSeries({ color: '#f59e0b', lineWidth: 1, priceLineVisible: false, lastValueVisible: false, crosshairMarkerVisible: false });
    c.subscribeCrosshairMove((p) => {
      const d = p.seriesData.get(candleSeries.current!) as { open: number; high: number; low: number; close: number; time: number } | undefined;
      setHover(d ? { t: d.time, o: d.open, h: d.high, l: d.low, c: d.close, v: 0, oi: 0 } : null);
    });
    return () => {
      c.remove();
      chart.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, theme]);

  // Load candles, then keep them fresh.
  useEffect(() => {
    let alive = true;
    fitted.current = false;
    setLoading(true);
    const load = () =>
      api.get<{ candles: Candle[] }>(`/candles?key=${enc(key)}&interval=${interval}`)
        .then((r) => alive && setCandles(r.candles))
        .catch(() => alive && setCandles([]))
        .finally(() => alive && setLoading(false));
    load();
    const intraday = !['1D', '1W'].includes(interval);
    const t = window.setInterval(load, intraday ? 5000 : 60000);
    return () => {
      alive = false;
      window.clearInterval(t);
    };
  }, [key, interval, theme]);

  const vwap = useMemo(() => {
    if (['1D', '1W'].includes(interval)) return [];
    const out: { time: UTCTimestamp; value: number }[] = [];
    let day = '', pv = 0, vv = 0;
    for (const c of candles) {
      const d = new Date((c.t + IST) * 1000).toISOString().slice(0, 10);
      if (d !== day) {
        day = d;
        pv = 0;
        vv = 0;
      }
      pv += ((c.h + c.l + c.c) / 3) * c.v;
      vv += c.v;
      if (vv > 0) out.push({ time: (c.t + IST) as UTCTimestamp, value: Math.round((pv / vv) * 100) / 100 });
    }
    return out;
  }, [candles, interval]);

  const ema = useMemo(() => {
    const out: { time: UTCTimestamp; value: number }[] = [];
    const k = 2 / 21;
    let e = 0;
    candles.forEach((c, i) => {
      e = i === 0 ? c.c : c.c * k + e * (1 - k);
      if (i >= 19) out.push({ time: (c.t + IST) as UTCTimestamp, value: Math.round(e * 100) / 100 });
    });
    return out;
  }, [candles]);

  // Push data into the series.
  useEffect(() => {
    if (!candleSeries.current || !volSeries.current) return;
    const up = cssVar('--up'), down = cssVar('--down');
    candleSeries.current.setData(candles.map((c) => ({ time: (c.t + IST) as UTCTimestamp, open: c.o, high: c.h, low: c.l, close: c.c })));
    volSeries.current.setData(candles.map((c) => ({
      time: (c.t + IST) as UTCTimestamp, value: c.v, color: (c.c >= c.o ? up : down) + '66',
    })));
    vwapSeries.current?.setData(showVwap ? vwap : []);
    emaSeries.current?.setData(showEma ? ema : []);
    if (!fitted.current && candles.length) {
      fitted.current = true;
      const n = candles.length;
      const bars = ['1D', '1W'].includes(interval) ? 120 : interval === '1m' ? 180 : 100;
      chart.current?.timeScale().setVisibleLogicalRange({ from: Math.max(0, n - bars), to: n + 5 });
    }
  }, [candles, vwap, ema, showVwap, showEma, interval]);

  // Keep the last candle in step with the live price between candle refreshes.
  useEffect(() => {
    if (!q?.ltp || !candles.length || !candleSeries.current) return;
    const last = candles[candles.length - 1];
    candleSeries.current.update({
      time: (last.t + IST) as UTCTimestamp, open: last.o, high: Math.max(last.h, q.ltp), low: Math.min(last.l, q.ltp), close: q.ltp,
    });
  }, [q?.ltp, candles]);

  // Trade markers.
  useEffect(() => {
    if (!candleSeries.current || !candles.length) return;
    const times = candles.map((c) => c.t);
    const barTime = (iso: string) => {
      const t = Math.floor(new Date(iso).getTime() / 1000);
      let best = times[0];
      for (const x of times) if (x <= t) best = x;
      return best;
    };
    const markers: SeriesMarker<Time>[] = trades
      .filter((t) => new Date(t.time).getTime() / 1000 >= times[0])
      .map((t) => ({
        time: (barTime(t.time) + IST) as UTCTimestamp,
        position: t.side === 'BUY' ? 'belowBar' : 'aboveBar',
        color: t.side === 'BUY' ? cssVar('--up') : cssVar('--down'),
        shape: t.side === 'BUY' ? 'arrowUp' : 'arrowDown',
        text: `${t.side === 'BUY' ? 'B' : 'S'} ${t.qty} @ ${money(t.price)}`,
      }));
    markers.sort((a, b) => (a.time as number) - (b.time as number));
    candleSeries.current.setMarkers(markers);
  }, [trades, candles, theme]);

  // Price lines: working orders, position average and the user's own levels.
  useEffect(() => {
    const s = candleSeries.current;
    if (!s) return;
    priceLines.current.forEach((l) => s.removePriceLine(l));
    priceLines.current = [];
    const add = (price: number, color: string, title: string, style = LineStyle.Dashed) => {
      if (price > 0) priceLines.current.push(s.createPriceLine({ price, color, lineWidth: 1, lineStyle: style, axisLabelVisible: true, title }));
    };
    for (const o of orders) {
      if (o.status !== 'OPEN' && o.status !== 'TRIGGER_PENDING') continue;
      const label = o.tag === 'STOP' ? 'STOP' : o.tag === 'TARGET' ? 'TARGET' : `${o.side} ${o.orderType}`;
      const color = o.tag === 'STOP' ? cssVar('--down') : o.tag === 'TARGET' ? '#3b82f6' : cssVar('--warn');
      add(o.orderType === 'SL' || o.orderType === 'SLM' ? o.triggerPrice : o.price, color, `${label} ${o.qty}`);
    }
    for (const p of positions) {
      if (p.netQty !== 0) add(p.avgPrice, cssVar('--accent'), `AVG ${p.netQty > 0 ? 'LONG' : 'SHORT'} ${Math.abs(p.netQty)}`, LineStyle.Solid);
    }
  }, [orders, positions, candles.length, theme]);

  const inList = watchlists.some((w) => w.keys.includes(key));
  const addToList = async () => {
    const w = watchlists[0];
    if (!w) return;
    try {
      await api.post(`/watchlists/${w.id}/items`, { instrumentKey: key });
      await reloadWatchlists();
      toast('success', `Added to ${w.name}`);
    } catch (e) {
      toast('error', (e as Error).message);
    }
  };

  const tradable = !!ins && ins.type !== 'INDEX';
  const tradePlan = (p: PositionPlan) => {
    if (!ins) return;
    const tick = ins.tick || 0.05;
    const round = (n: number) => Math.round(Math.round(n / tick) * tick * 100) / 100;
    const ltp = q?.ltp ?? 0;
    const risk = Math.abs(p.entry - p.stop);
    const lot = ins.lotSize || 1;
    const raw = risk > 0 ? Math.floor(500 / risk) : lot;
    const qty = lot > 1 ? Math.max(1, Math.floor(raw / lot)) * lot : Math.max(1, raw);
    // Entry beyond the current price needs a stop order (a breakout); otherwise a limit order waits for a pullback.
    const breakout = p.side === 'BUY' ? p.entry > ltp : p.entry < ltp;
    openTicket({
      instrument: { ...ins, ...(q ?? {}) },
      side: p.side,
      product: 'MIS',
      orderType: breakout ? 'SL' : 'LIMIT',
      triggerPrice: breakout ? round(p.entry) : undefined,
      price: breakout ? round(p.entry + (p.side === 'BUY' ? 1 : -1) * risk * 0.3) : round(p.entry),
      qty,
      stopLoss: round(p.stop),
      target: round(p.target),
      setup: 'Chart plan',
      plan: `${p.side === 'BUY' ? 'Long' : 'Short'} from ${p.entry}, stop ${p.stop}, target ${p.target} (drawn on the chart).`,
    });
  };
  const shown = hover ?? (candles.length ? candles[candles.length - 1] : null);
  const vol = candles.length ? candles[candles.length - 1].v : 0;

  return (
    <div className="chart-page">
      <div>
        <div className="chart-head">
          <div className="grow ellipsis">
            <div className="row" style={{ gap: 10, flexWrap: 'wrap' }}>
              <span className="title">{ins?.symbol ?? '…'}</span>
              <span className="tag">{ins?.type === 'EQ' ? ins.exchange : ins?.type}</span>
              {ins?.expiry && <span className="small muted">exp {expiryLabel(ins.expiry)} · lot {ins.lotSize}</span>}
              <span className={`num ${tone(q?.change)}`} style={{ fontSize: 16, fontWeight: 700 }}>{money(q?.ltp)}</span>
              <span className={`small num ${tone(q?.change)}`}>{q?.change != null ? `${q.change > 0 ? '+' : ''}${money(q.change)} (${pct(q.changePct)})` : ''}</span>
            </div>
            <div className="small muted ellipsis">{ins?.name}</div>
          </div>
          {!inList && !guest && <button className="btn sm" onClick={addToList}>+ Watchlist</button>}
          {ins?.type === 'EQ' && <button className="btn sm hide-sm" onClick={() => navigate(`/options?u=${enc(ins.symbol)}`)}>Option chain</button>}
          {tradable && (
            <>
              <button className="btn buy" onClick={() => openTicket({ instrument: { ...ins!, ...(q ?? {}) }, side: 'BUY' })}>Buy</button>
              <button className="btn sell" onClick={() => openTicket({ instrument: { ...ins!, ...(q ?? {}) }, side: 'SELL' })}>Sell</button>
            </>
          )}
        </div>
        <div className="chart-tools">
          <div className="seg">
            {INTERVALS.map((i) => (
              <button key={i} className={interval === i ? 'active' : ''} onClick={() => setIntervalName(i)}>{i}</button>
            ))}
          </div>
          <label className="check"><input type="checkbox" checked={showVwap} onChange={(e) => setShowVwap(e.target.checked)} /> VWAP</label>
          <label className="check"><input type="checkbox" checked={showEma} onChange={(e) => setShowEma(e.target.checked)} /> EMA 20</label>
          <span className="small muted hide-sm" style={{ marginLeft: 'auto' }}>
            O {money(shown?.o)} H {money(shown?.h)} L {money(shown?.l)} C {money(shown?.c)} · Vol {compact(vol)}
          </span>
        </div>
      </div>
      <div className="chart-box">
        <div className="legend">
          {showVwap && <span style={{ color: '#38bdf8' }}>● VWAP</span>}
          {showEma && <span style={{ color: '#f59e0b' }}>● EMA 20</span>}
          {loading && <span>Loading…</span>}
          {!loading && !candles.length && <span>No candles for this interval yet.</span>}
        </div>
        <div ref={box} className="chart-plot" />
        <Drawings key={key} chart={chart} series={candleSeries} candles={candles} interval={interval} storageKey={key} offset={IST} serverSync={!guest}
          onTrade={tradable ? tradePlan : undefined} />
      </div>
    </div>
  );
}
