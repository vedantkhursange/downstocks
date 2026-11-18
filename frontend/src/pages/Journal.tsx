import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, enc, type JournalEntry, type JournalStats } from '../api';
import { usePoll } from '../hooks';
import { date, money, rupees, signed, tone } from '../format';
import { useApp } from '../store';
import { Stat } from './Positions';

interface DayPnl {
  date: string;
  gross: number;
  charges: number;
  net: number;
  cumulative: number;
  trades: number;
}

export function JournalPage() {
  const { version, toast } = useApp();
  const { data, refresh } = usePoll(() => api.get<{ entries: JournalEntry[]; stats: JournalStats }>('/journal'), 10000, [version]);
  const days = usePoll(() => api.get<DayPnl[]>('/reports/pnl'), 0, [version]);
  const [editing, setEditing] = useState<number | null>(null);
  const [notes, setNotes] = useState('');
  const s = data?.stats;
  const progress = s ? Math.min(100, (s.closed / s.target) * 100) : 0;

  const save = async (e: JournalEntry, patch: Partial<JournalEntry>) => {
    try {
      await api.patch(`/journal/${e.id}`, patch);
      refresh();
    } catch (err) {
      toast('error', (err as Error).message);
    }
  };

  return (
    <div className="page">
      <h1>Trade journal</h1>
      <div className="card" style={{ marginBottom: 12 }}>
        <div className="card-b">
          <div className="row" style={{ marginBottom: 8 }}>
            <b>Progress to real money</b>
            <span className="muted small" style={{ marginLeft: 'auto' }}>{s?.closed ?? 0} of {s?.target ?? 30} closed trades</span>
          </div>
          <div className="bar"><div style={{ width: `${progress}%` }} /></div>
          <div className="small muted" style={{ marginTop: 8 }}>
            Checklist: about 30 closed trades, some losses taken calmly at the stop, rules followed on 90%+ of trades, and a
            positive result after charges. {s?.ready ? <b className="up">All met.</b> : 'Keep practising.'}
          </div>
        </div>
      </div>
      <div className="grid g4" style={{ marginBottom: 12 }}>
        <Stat label="Net P&L (after charges)" value={signed(s?.netPnl)} tone={tone(s?.netPnl)} sub={`Charges ${rupees(s?.totalCharges)}`} />
        <Stat label="Win rate" value={`${(s?.winRate ?? 0).toFixed(0)}%`} sub={`${s?.wins ?? 0} wins · ${s?.losses ?? 0} losses`} />
        <Stat label="Average R" value={(s?.avgR ?? 0).toFixed(2)} tone={tone(s?.avgR)} sub="Profit ÷ planned risk" />
        <Stat label="Rules followed" value={`${(s?.rulesFollowedPct ?? 0).toFixed(0)}%`} sub={`${s?.skipped ?? 0} plans skipped`} />
      </div>

      <div className="card" style={{ marginBottom: 12 }}>
        <div className="card-h"><h2>Trades</h2><span className="small muted">Every bracket order opens an entry automatically.</span></div>
        {(data?.entries ?? []).length === 0 ? (
          <div className="empty"><b>No journal entries yet</b>Place an order with a stop-loss and target to start your journal.</div>
        ) : (
          <div className="table-wrap">
            <table className="t">
              <thead>
                <tr>
                  <th>Date</th><th>Stock</th><th>Setup</th><th>Status</th><th className="r">Qty</th><th className="r">Entry</th>
                  <th className="r">Stop</th><th className="r">Target</th><th className="r">Risk</th><th className="r">P&L</th><th className="r">R</th>
                  <th>Rules?</th><th>Notes</th>
                </tr>
              </thead>
              <tbody>
                {data!.entries.map((e) => (
                  <tr key={e.id}>
                    <td className="muted">{date(e.tradeDate)}</td>
                    <td><Link to={`/chart/${enc(e.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{e.symbol}</Link></td>
                    <td title={e.plan ?? ''}>{e.setup}</td>
                    <td><span className={`tag ${e.status === 'CLOSED' ? (e.pnl >= 0 ? 'ok' : 'bad') : e.status === 'OPEN' ? 'info' : 'wait'}`}>{e.status}</span></td>
                    <td className="r">{e.qty}</td>
                    <td className="r">{money(e.entry)}</td>
                    <td className="r">{money(e.stop)}</td>
                    <td className="r">{money(e.target)}</td>
                    <td className="r">{rupees(e.plannedRisk, 0)}</td>
                    <td className={`r ${tone(e.pnl)}`}>{e.status === 'CLOSED' || e.status === 'OPEN' ? signed(e.pnl) : '–'}</td>
                    <td className={`r ${tone(e.rMultiple)}`}>{e.status === 'CLOSED' ? e.rMultiple.toFixed(2) : '–'}</td>
                    <td>
                      <div className="seg">
                        <button className={e.rulesFollowed === true ? 'active' : ''} onClick={() => save(e, { rulesFollowed: true })}>Yes</button>
                        <button className={e.rulesFollowed === false ? 'active' : ''} onClick={() => save(e, { rulesFollowed: false })}>No</button>
                      </div>
                    </td>
                    <td style={{ minWidth: 220 }}>
                      {editing === e.id ? (
                        <div className="row">
                          <input className="input" style={{ height: 28 }} value={notes} onChange={(ev) => setNotes(ev.target.value)} autoFocus
                            onKeyDown={(ev) => { if (ev.key === 'Enter') { save(e, { notes }); setEditing(null); } if (ev.key === 'Escape') setEditing(null); }} />
                          <button className="mini" onClick={() => { save(e, { notes }); setEditing(null); }}>Save</button>
                        </div>
                      ) : (
                        <span className="muted" style={{ cursor: 'pointer' }} onClick={() => { setEditing(e.id); setNotes(e.notes ?? ''); }}>
                          {e.notes || 'Add a note…'}
                        </span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="card">
        <div className="card-h"><h2>P&L by day</h2></div>
        {(days.data ?? []).length === 0 ? (
          <div className="empty"><b>No trading days yet</b></div>
        ) : (
          <div className="table-wrap">
            <table className="t">
              <thead><tr><th>Date</th><th className="r">Fills</th><th className="r">Gross</th><th className="r">Charges</th><th className="r">Net</th><th className="r">Cumulative</th></tr></thead>
              <tbody>
                {[...days.data!].reverse().map((d) => (
                  <tr key={d.date}>
                    <td>{date(d.date)}</td>
                    <td className="r">{d.trades}</td>
                    <td className={`r ${tone(d.gross)}`}>{signed(d.gross)}</td>
                    <td className="r muted">{money(d.charges)}</td>
                    <td className={`r ${tone(d.net)}`} style={{ fontWeight: 700 }}>{signed(d.net)}</td>
                    <td className={`r ${tone(d.cumulative)}`}>{signed(d.cumulative)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
