import { Link } from 'react-router-dom';
import { api, enc, type CoachReport, type JournalStats, type Position, type ScanResult } from '../api';
import { usePoll } from '../hooks';
import { money, pct, rupees, signed, tone } from '../format';
import { useApp } from '../store';
import { Stat } from './Positions';

export function Dashboard() {
  const { status, funds, version } = useApp();
  const positions = usePoll(() => api.get<Position[]>('/positions'), 3000, [version]);
  const scan = usePoll(() => api.get<ScanResult>('/scan'), 60000);
  const journal = usePoll(() => api.get<{ stats: JournalStats }>('/journal'), 30000, [version]);
  const coach = usePoll(() => api.get<CoachReport>('/coach'), 120000, [version]);
  const c = coach.data;
  const rows = positions.data ?? [];
  const dayPnl = rows.reduce((a, p) => a + p.pnl, 0);
  const open = rows.filter((p) => p.netQty !== 0);
  const scanRows = scan.data?.rows ?? [];
  const gainers = [...scanRows].sort((a, b) => b.changePct - a.changePct).slice(0, 6);
  const losers = [...scanRows].sort((a, b) => a.changePct - b.changePct).slice(0, 6);
  const flags = scanRows.filter((r) => r.flag).slice(0, 6);
  const stats = journal.data?.stats;

  return (
    <div className="page">
      <div className="grid g4" style={{ marginBottom: 12 }}>
        {status?.indices.map((i) => (
          <Link key={i.instrumentKey} to={`/chart/${enc(i.instrumentKey)}`} className="card stat" style={{ color: 'inherit' }}>
            <div className="label">{i.symbol}</div>
            <div className="value num">{money(i.ltp)}</div>
            <div className={`small num ${tone(i.change)}`}>{i.change != null ? `${i.change > 0 ? '+' : ''}${money(i.change)} (${pct(i.changePct)})` : '…'}</div>
          </Link>
        ))}
      </div>
      <div className="grid g4" style={{ marginBottom: 12 }}>
        <Stat label="Today's P&L" value={signed(dayPnl)} tone={tone(dayPnl)} sub={`${open.length} open position${open.length === 1 ? '' : 's'}`} />
        <Stat label="Available funds" value={rupees(funds?.available)} sub={`Used margin ${rupees(funds?.usedMargin, 0)}`} />
        <Stat label="Holdings value" value={rupees(funds?.holdingsValue)} />
        <Stat label="Journal" value={`${stats?.closed ?? 0} / ${stats?.target ?? 30}`} sub={`Win rate ${(stats?.winRate ?? 0).toFixed(0)}% · avg R ${(stats?.avgR ?? 0).toFixed(2)}`} />
      </div>

      <Link to="/coach" className="card coach-teaser" style={{ color: 'inherit' }}>
        <span className="coach-badge">{c && c.trades > 0 ? c.grade : '🎯'}</span>
        <div className="grow">
          <b>Trade Coach</b>{c && c.trades > 0 && <span className="small muted"> · score {c.score}/100 from {c.trades} trades</span>}
          <div className="small muted">
            {c && c.trades > 0 ? `Next lesson: ${c.lessons[0]?.title ?? 'keep it up'}` : 'Close a few practice trades and the coach will review each one: stop-losses, size, revenge trading and more.'}
          </div>
        </div>
        <span className="small" style={{ color: 'var(--accent)' }}>Open →</span>
      </Link>

      <div className="grid g2" style={{ alignItems: 'start' }}>
        <div className="card">
          <div className="card-h"><h2>Open positions</h2><Link to="/positions" className="small" style={{ marginLeft: 'auto' }}>All positions →</Link></div>
          {open.length === 0 ? (
            <div className="empty"><b>No open positions</b>Pick a stock from your watchlist to start.</div>
          ) : (
            <table className="t">
              <tbody>
                {open.map((p) => (
                  <tr key={p.instrumentKey + p.product}>
                    <td><Link to={`/chart/${enc(p.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{p.symbol}</Link> <span className="tag">{p.product}</span></td>
                    <td className={`r ${tone(p.netQty)}`}>{p.netQty} @ {money(p.avgPrice)}</td>
                    <td className="r">{money(p.ltp)}</td>
                    <td className={`r ${tone(p.pnl)}`} style={{ fontWeight: 700 }}>{signed(p.pnl)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
        <div className="card">
          <div className="card-h"><h2>Flag setups now</h2><Link to="/scanner" className="small" style={{ marginLeft: 'auto' }}>Scanner →</Link></div>
          {flags.length === 0 ? (
            <div className="empty"><b>{scan.data ? 'No clean flags right now' : 'Scanning…'}</b>{scan.data ? 'No setup is a fine result. Check again in a while.' : ''}</div>
          ) : (
            <table className="t">
              <tbody>
                {flags.map((r) => (
                  <tr key={r.symbol}>
                    <td>{r.instrumentKey ? <Link to={`/chart/${enc(r.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{r.symbol}</Link> : r.symbol}</td>
                    <td className={`r ${tone(r.changePct)}`}>{pct(r.changePct)}</td>
                    <td className="r muted">box {money(r.flag!.boxLow)}–{money(r.flag!.breakout)}</td>
                    <td className="r">{r.relVolume.toFixed(1)}x vol</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
        <Movers title="Top gainers" rows={gainers} />
        <Movers title="Top losers" rows={losers} />
      </div>
    </div>
  );
}

function Movers({ title, rows }: { title: string; rows: ScanResult['rows'] }) {
  return (
    <div className="card">
      <div className="card-h"><h2>{title}</h2><span className="small muted">from the scanner list</span></div>
      {rows.length === 0 ? (
        <div className="empty"><b>Loading…</b></div>
      ) : (
        <table className="t">
          <tbody>
            {rows.map((r) => (
              <tr key={r.symbol}>
                <td>{r.instrumentKey ? <Link to={`/chart/${enc(r.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{r.symbol}</Link> : r.symbol}</td>
                <td className="r">{money(r.last)}</td>
                <td className={`r ${tone(r.changePct)}`}>{pct(r.changePct)}</td>
                <td className="r muted">{r.relVolume.toFixed(1)}x</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}
