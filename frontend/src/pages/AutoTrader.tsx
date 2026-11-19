import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, enc, type Flag } from '../api';
import { usePoll } from '../hooks';
import { money } from '../format';
import { useApp } from '../store';

interface Settings {
  enabled: boolean;
  riskPerTrade: number;
  maxTradesPerDay: number;
  earliest: string;
  cutoff: string;
  minRelVolume: number;
  minTurnoverCr: number;
}

interface BotState {
  settings: Settings;
  session: string;
  tradesToday: number;
  watching: { symbol: string; key: string; flag: Flag; foundAt: string; state: string; note: string }[];
  log: { time: string; text: string }[];
}

export function AutoTraderPage() {
  const { toast } = useApp();
  const { data, refresh } = usePoll(() => api.get<BotState>('/bot'), 5000);
  const [form, setForm] = useState<Settings | null>(null);
  useEffect(() => {
    if (data && !form) setForm(data.settings);
  }, [data, form]);

  const save = async (s: Settings) => {
    try {
      const r = await api.put<BotState>('/bot', s);
      setForm(r.settings);
      refresh();
      toast('success', r.settings.enabled ? 'Auto-trader is ON' : 'Auto-trader settings saved');
    } catch (e) {
      toast('error', (e as Error).message);
    }
  };

  const f = form;
  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 12, flexWrap: 'wrap' }}>
        <h1 style={{ margin: 0 }}>Auto-trader</h1>
        <span className={`tag ${data?.settings.enabled ? 'ok' : ''}`}>{data?.settings.enabled ? 'ON' : 'OFF'}</span>
        {f && (
          <button className={`btn ${f.enabled ? '' : 'primary'}`} style={{ marginLeft: 'auto' }} onClick={() => save({ ...f, enabled: !f.enabled })}>
            {f.enabled ? 'Switch off' : 'Switch on'}
          </button>
        )}
      </div>
      <div className="note" style={{ marginBottom: 12 }}>
        Paper trades the <b>flag breakout</b> with your practice rules: waits for a 5-minute candle to <b>close</b> above the box on 2× the
        quiet volume, buys at market only below the no-chase level, places a stop below the box and a 1.5R target (one cancels the
        other), sizes the trade to the risk below, and squares off at 15:20. Every trade lands in the journal.
      </div>
      <div className="grid g2" style={{ alignItems: 'start' }}>
        <div className="card">
          <div className="card-h"><h2>Settings</h2></div>
          {f && (
            <div className="card-b grid g2">
              <div className="field"><label>Risk per trade (₹)</label>
                <input className="input num" value={f.riskPerTrade} onChange={(e) => setForm({ ...f, riskPerTrade: Number(e.target.value) || 0 })} /></div>
              <div className="field"><label>Max trades per day</label>
                <input className="input num" value={f.maxTradesPerDay} onChange={(e) => setForm({ ...f, maxTradesPerDay: Number(e.target.value) || 0 })} /></div>
              <div className="field"><label>Earliest entry</label>
                <input className="input" type="time" value={f.earliest} onChange={(e) => setForm({ ...f, earliest: e.target.value })} /></div>
              <div className="field"><label>No entries after</label>
                <input className="input" type="time" value={f.cutoff} onChange={(e) => setForm({ ...f, cutoff: e.target.value })} /></div>
              <div className="field"><label>Min relative volume</label>
                <input className="input num" value={f.minRelVolume} onChange={(e) => setForm({ ...f, minRelVolume: Number(e.target.value) || 0 })} /></div>
              <div className="field"><label>Min turnover (₹ Cr)</label>
                <input className="input num" value={f.minTurnoverCr} onChange={(e) => setForm({ ...f, minTurnoverCr: Number(e.target.value) || 0 })} /></div>
              <div><button className="btn" onClick={() => save(f)}>Save settings</button></div>
              <div className="small muted" style={{ alignSelf: 'center' }}>Trades today: {data?.tradesToday ?? 0}</div>
            </div>
          )}
        </div>
        <div className="card">
          <div className="card-h"><h2>Watching</h2><span className="small muted">flags found by the scanner</span></div>
          {(data?.watching ?? []).length === 0 ? (
            <div className="empty"><b>Nothing on watch</b>{data?.settings.enabled ? 'Scans every 5 minutes from the earliest entry time.' : 'Switch it on to start scanning.'}</div>
          ) : (
            <div className="table-wrap">
              <table className="t">
                <thead><tr><th>Stock</th><th className="r">Box</th><th className="r">Breakout</th><th>State</th><th>Note</th></tr></thead>
                <tbody>
                  {data!.watching.map((w) => (
                    <tr key={w.symbol}>
                      <td><Link to={`/chart/${enc(w.key)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{w.symbol}</Link> <span className="small faint">{w.foundAt}</span></td>
                      <td className="r">{money(w.flag.boxLow)}–{money(w.flag.boxHigh)}</td>
                      <td className="r">{money(w.flag.breakout)}</td>
                      <td><span className={`tag ${w.state === 'TRADED' ? 'ok' : w.state === 'WATCHING' ? 'info' : 'wait'}`}>{w.state}</span></td>
                      <td className="small muted">{w.note}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
      <div className="card" style={{ marginTop: 12 }}>
        <div className="card-h"><h2>Decision log</h2></div>
        {(data?.log ?? []).length === 0 ? (
          <div className="empty"><b>No decisions yet</b></div>
        ) : (
          <div style={{ maxHeight: 420, overflow: 'auto' }}>
            <table className="t">
              <tbody>
                {data!.log.map((l, i) => (
                  <tr key={i}><td className="muted num" style={{ width: 80 }}>{l.time}</td><td style={{ whiteSpace: 'normal' }}>{l.text}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
