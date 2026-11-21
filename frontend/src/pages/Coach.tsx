import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { createChart, type UTCTimestamp } from 'lightweight-charts';
import { api, enc, type CoachBucket, type CoachReport, type CoachTrip } from '../api';
import { usePoll } from '../hooks';
import { date, money, signed, time, tone } from '../format';
import { useApp } from '../store';

function cssVar(name: string) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}

/** Your account value over time, one point per finished trade. */
function EquityChart({ points, theme }: { points: CoachReport['equity']; theme: string }) {
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!box.current || !points.length) return;
    const c = createChart(box.current, {
      autoSize: true,
      layout: { background: { color: 'transparent' }, textColor: cssVar('--muted'), fontSize: 11 },
      grid: { vertLines: { visible: false }, horzLines: { color: cssVar('--border') } },
      rightPriceScale: { borderVisible: false },
      timeScale: { borderVisible: false, timeVisible: true },
      handleScroll: false,
      handleScale: false,
    });
    const up = (points[points.length - 1]?.value ?? 0) >= 0;
    const line = c.addAreaSeries({
      lineColor: up ? cssVar('--up') : cssVar('--down'),
      topColor: up ? cssVar('--up-soft') : cssVar('--down-soft'),
      bottomColor: 'transparent',
      lineWidth: 2,
      priceLineVisible: false,
    });
    // Two trades can close in the same second; the chart needs strictly rising times.
    let last = 0;
    line.setData(points.map((p) => {
      const t = Math.max(p.time + 19800, last + 1);
      last = t;
      return { time: t as UTCTimestamp, value: p.value };
    }));
    c.timeScale().fitContent();
    return () => c.remove();
  }, [points, theme]);
  return <div ref={box} style={{ height: 240 }} />;
}

function Bars({ title, rows }: { title: string; rows: CoachBucket[] }) {
  const max = Math.max(1, ...rows.map((r) => Math.abs(r.net)));
  return (
    <section className="card">
      <div className="card-h"><h2>{title}</h2></div>
      <div className="card-b stack" style={{ gap: 8 }}>
        {rows.length === 0 && <span className="muted small">Not enough trades yet.</span>}
        {rows.map((r) => (
          <div key={r.label} className="coach-bar">
            <span className="coach-bar-l">{r.label}</span>
            <div className="coach-bar-track">
              <i className={r.net >= 0 ? 'pos' : 'neg'} style={{ width: `${(Math.abs(r.net) / max) * 100}%` }} />
            </div>
            <span className={`num small ${tone(r.net)}`} style={{ minWidth: 70, textAlign: 'right' }}>{signed(r.net, 0)}</span>
            <span className="small muted" style={{ minWidth: 70, textAlign: 'right' }}>
              {r.trades} trade{r.trades === 1 ? '' : 's'}{r.wins >= 0 ? ` · ${Math.round((r.wins / r.trades) * 100)}% win` : ''}
            </span>
          </div>
        ))}
      </div>
    </section>
  );
}

function ScoreRing({ score, grade }: { score: number; grade: string }) {
  const deg = Math.round((score / 100) * 360);
  const color = score >= 70 ? 'var(--up)' : score >= 50 ? 'var(--warn)' : 'var(--down)';
  return (
    <div className="score-ring" style={{ background: `conic-gradient(${color} ${deg}deg, var(--raise) 0)` }}>
      <div>
        <b>{grade}</b>
        <span>{score}/100</span>
      </div>
    </div>
  );
}

const hold = (m: number) => (m >= 1440 ? `${Math.round(m / 1440)} d` : m >= 60 ? `${Math.floor(m / 60)} h ${m % 60} m` : `${m} min`);

function TripRow({ t }: { t: CoachTrip }) {
  const [open, setOpen] = useState(false);
  const bad = t.flags.filter((f) => f.severity !== 'good');
  const good = t.flags.filter((f) => f.severity === 'good');
  return (
    <>
      <tr className="clickable" onClick={() => setOpen((o) => !o)}>
        <td>{date(t.exitTime)}<div className="small muted">{time(t.entryTime)} → {time(t.exitTime)}</div></td>
        <td>
          <Link to={`/chart/${enc(t.instrumentKey)}`} onClick={(e) => e.stopPropagation()}><b>{t.symbol}</b></Link>
          <div className="small muted">{t.direction === 'LONG' ? 'Long' : 'Short'} {t.maxQty} · {t.product}</div>
        </td>
        <td className="r num">{money(t.avgEntry)} → {money(t.avgExit)}</td>
        <td className={`r num ${tone(t.net)}`}>{signed(t.net)}</td>
        <td className="r num hide-sm">{t.rMultiple == null ? '–' : `${t.rMultiple > 0 ? '+' : ''}${t.rMultiple}R`}</td>
        <td className="hide-sm small">{hold(t.holdMinutes)}</td>
        <td>
          <span className={`trip-score ${t.score >= 80 ? 'ok' : t.score >= 55 ? 'mid' : 'bad'}`}>{t.score}</span>{' '}
          {bad.slice(0, 2).map((f) => <span key={f.code} className={`chip ${f.severity}`}>{f.title}</span>)}
          {bad.length > 2 && <span className="chip">+{bad.length - 2}</span>}
          {good.slice(0, 1).map((f) => <span key={f.code} className="chip good">✓ {f.title}</span>)}
        </td>
      </tr>
      {open && (
        <tr className="trip-detail">
          <td colSpan={7}>
            {t.flags.length === 0 && <span className="muted">Clean trade: stop-loss used, sensible size, no warning signs.</span>}
            <ul>
              {t.flags.map((f) => (
                <li key={f.code}><span className={`chip ${f.severity}`}>{f.severity === 'good' ? '✓ ' : ''}{f.title}</span> {f.detail}</li>
              ))}
            </ul>
            <span className="small muted">
              Position {t.capitalPct}% of capital · charges {money(t.charges)} · {t.stopUsed ? 'stop-loss in place' : 'no stop-loss'}
            </span>
          </td>
        </tr>
      )}
    </>
  );
}

/**
 * Trade Coach: reviews your practice trades with fixed rules (no AI service, no tips about what to
 * buy) and shows what to improve: stop-losses, position size, revenge trading, over-trading and more.
 */
export function CoachPage() {
  const { theme, version } = useApp();
  const { data: r, error } = usePoll(() => api.get<CoachReport>('/coach'), 60000, [version]);

  if (error) return <div className="page"><div className="note err">{error}</div></div>;
  if (!r) return <div className="page muted">Reviewing your trades…</div>;

  if (r.trades === 0) {
    return (
      <div className="page narrow">
        <h1>Trade Coach</h1>
        <section className="card card-b stack coach-empty">
          <b>Your coach reviews every trade once it's closed.</b>
          <p className="muted" style={{ margin: 0 }}>
            Make a few practice trades (buy and then sell, or the other way round). The coach will check each one for the habits
            that matter most: stop-losses, position size, revenge trading and over-trading. It then gives you a grade and simple
            lessons.
            {r.openPositions > 0 && ` You have ${r.openPositions} open position${r.openPositions > 1 ? 's' : ''}; close one to see its review.`}
          </p>
          <div className="row"><Link to="/markets" className="btn primary">Find something to practise on</Link></div>
        </section>
      </div>
    );
  }

  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 12, flexWrap: 'wrap', gap: 8 }}>
        <h1 style={{ margin: 0, fontSize: 20 }}>Trade Coach</h1>
        <span className="small muted">A review of your last {r.trades} closed trade{r.trades === 1 ? '' : 's'}. Learning feedback only, not investment advice.</span>
      </div>

      <div className="coach-top">
        <section className="card coach-grade">
          <ScoreRing score={r.score} grade={r.grade} />
          <div className="stack" style={{ gap: 10, flex: 1 }}>
            {Object.entries(r.categoryScores).map(([k, v]) => (
              <div key={k}>
                <div className="row small" style={{ justifyContent: 'space-between' }}><span>{k}</span><b>{v}</b></div>
                <div className="meter"><i style={{ width: `${v}%`, background: v >= 70 ? 'var(--up)' : v >= 50 ? 'var(--warn)' : 'var(--down)' }} /></div>
              </div>
            ))}
            <span className="small faint">Risk control and discipline count most: they're what you can control.</span>
          </div>
        </section>
        <div className="grid coach-stats">
          <div className="card stat"><div className="label">Net P&amp;L</div><div className={`value num ${tone(r.net)}`}>{signed(r.net, 0)}</div><div className="small muted">after {money(r.charges, 0)} charges</div></div>
          <div className="card stat"><div className="label">Win rate</div><div className="value">{r.winRate.toFixed(0)}%</div><div className="small muted">{r.wins} won · {r.losses} lost</div></div>
          <div className="card stat"><div className="label">Avg win / avg loss</div><div className="value num"><span className="up">{money(r.avgWin, 0)}</span> / <span className="down">{money(Math.abs(r.avgLoss), 0)}</span></div><div className="small muted">profit factor {r.profitFactor}</div></div>
          <div className="card stat"><div className="label">Stop-loss used</div><div className={`value ${r.stopUsedPct >= 80 ? 'up' : r.stopUsedPct >= 50 ? '' : 'down'}`}>{r.stopUsedPct}%</div><div className="small muted">of trades</div></div>
          <div className="card stat"><div className="label">Biggest drop</div><div className="value num down">{money(r.maxDrawdown, 0)}</div><div className="small muted">from a high point</div></div>
          <div className="card stat"><div className="label">Time in trade</div><div className="value small-value">{hold(r.avgHoldWinMin)} / {hold(r.avgHoldLossMin)}</div><div className="small muted">winners / losers</div></div>
        </div>
      </div>

      <section className="card" style={{ marginTop: 12 }}>
        <div className="card-h"><h2>Your account over time</h2><span className="small muted">running profit or loss after each closed trade</span></div>
        <div className="card-b"><EquityChart points={r.equity} theme={theme} /></div>
      </section>

      <h2 className="section-title">What to work on</h2>
      <div className="lessons">
        {r.lessons.map((l, i) => (
          <section key={l.code} className={`card lesson ${i === 0 ? 'first' : ''}`}>
            <div className="row" style={{ justifyContent: 'space-between' }}>
              <b>{l.title}</b>
              {l.count > 0 && <span className="pill">{l.count} trade{l.count === 1 ? '' : 's'}</span>}
            </div>
            <p className="muted">{l.why}</p>
            <p><span className="small faint">Try this: </span>{l.doNext}</p>
          </section>
        ))}
      </div>

      <h2 className="section-title">Your patterns</h2>
      <div className="grid g2" style={{ alignItems: 'start' }}>
        <Bars title="By time of day (entry)" rows={r.byHour} />
        <Bars title="By day of the week" rows={r.byWeekday} />
        <Bars title="Last 10 trading days" rows={r.daily.slice(-10).reverse().map((d) => ({ label: date(d.date), trades: d.trades, wins: -1, net: d.net }))} />
        <Bars title="By product" rows={r.byProduct} />
        <Bars title="Most traded" rows={r.bySymbol} />
      </div>

      <section className="card" style={{ marginTop: 12 }}>
        <div className="card-h"><h2>Trade by trade</h2><span className="small muted">Tap a trade to see why it got its score</span></div>
        <div className="table-wrap">
          <table className="t coach-trips">
            <thead>
              <tr><th>Closed</th><th>Trade</th><th className="r">Entry → exit</th><th className="r">P&amp;L</th><th className="r hide-sm">R</th><th className="hide-sm">Held</th><th>Coach</th></tr>
            </thead>
            <tbody>{r.recent.map((t, i) => <TripRow key={`${t.instrumentKey}-${t.exitTime}-${i}`} t={t} />)}</tbody>
          </table>
        </div>
      </section>
      <p className="small faint" style={{ marginTop: 10 }}>
        How it works: the coach rebuilds each complete trade from your fills and checks it against common risk rules (stop-loss,
        size, loss limits) and behaviour patterns (revenge trading, over-trading, late entries). It never suggests what to buy or sell.
      </p>
    </div>
  );
}
