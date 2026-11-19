import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, enc, type ScanResult, type ScanRow } from '../api';
import { usePoll } from '../hooks';
import { money, pct, time, tone } from '../format';
import { useApp } from '../store';

type Sort = 'relVolume' | 'changePct' | 'turnoverCr' | 'vsVwapPct';

export function ScannerPage() {
  const { openTicket } = useApp();
  const [refreshing, setRefreshing] = useState(false);
  const [onlyFlags, setOnlyFlags] = useState(false);
  const [sort, setSort] = useState<Sort>('relVolume');
  const { data, error, refresh } = usePoll(() => api.get<ScanResult>('/scan'), 60000);

  const rescan = async () => {
    setRefreshing(true);
    try {
      await api.get('/scan?refresh=true');
      refresh();
    } finally {
      setRefreshing(false);
    }
  };

  const rows = [...(data?.rows ?? [])]
    .filter((r) => !onlyFlags || r.flag)
    .sort((a, b) => (sort === 'changePct' ? Math.abs(b.changePct) - Math.abs(a.changePct) : (b[sort] as number) - (a[sort] as number)));

  const plan = (r: ScanRow) => {
    if (!r.instrumentKey || !r.flag) return;
    const f = r.flag;
    openTicket({
      instrument: { instrumentKey: r.instrumentKey, symbol: r.symbol, type: 'EQ', lotSize: 1, name: r.symbol, segment: 'NSE_EQ', tick: 0.05, expiry: null, strike: null, underlying: null, exchange: 'NSE', ltp: r.last },
      side: 'BUY',
      product: 'MIS',
      orderType: 'SL',
      triggerPrice: f.entry,
      price: Math.round((f.entry + (f.entry - f.stop) * 0.3) * 20) / 20,
      qty: f.qtyFor500,
      stopLoss: f.stop,
      target: f.target,
      setup: 'Flag breakout',
      plan: `Box ${money(f.boxLow)}–${money(f.boxHigh)} since ${f.boxStart} (${f.boxBars} bars). Push ${f.pushPct}% on ${f.volumeRatio}x volume. Stop-entry above ${money(f.breakout)}; stop ${money(f.stop)}, target ${money(f.target)}.`,
    });
  };

  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 12, flexWrap: 'wrap' }}>
        <h1 style={{ margin: 0 }}>Intraday scanner</h1>
        <span className="small muted">
          {data ? `${data.count} stocks · scanned ${time(data.scannedAt)}` : 'Scanning about 140 liquid NSE stocks…'}
        </span>
        <span className="row" style={{ marginLeft: 'auto' }}>
          <label className="check"><input type="checkbox" checked={onlyFlags} onChange={(e) => setOnlyFlags(e.target.checked)} /> Only flag setups</label>
          <button className="btn sm" onClick={rescan} disabled={refreshing}>{refreshing ? 'Scanning…' : 'Scan now'}</button>
        </span>
      </div>
      <div className="note" style={{ marginBottom: 12 }}>
        <b>Flag setup</b> = a push of 0.6%+ on heavier volume, then a quiet box (range ≤ 0.8%) above VWAP. "Plan" fills an order
        ticket with a stop-entry above the box, a stop below it and a 1.5R target, sized for ₹500 risk. You still decide whether to place it.
      </div>
      {error && <div className="note err">{error}</div>}
      <div className="card">
        <div className="table-wrap">
          <table className="t">
            <thead>
              <tr>
                <th>Stock</th>
                <th className="r">LTP</th>
                <th className="r" style={{ cursor: 'pointer' }} onClick={() => setSort('changePct')}>Change {sort === 'changePct' && '↓'}</th>
                <th className="r" style={{ cursor: 'pointer' }} onClick={() => setSort('relVolume')}>Rel. vol {sort === 'relVolume' && '↓'}</th>
                <th className="r" style={{ cursor: 'pointer' }} onClick={() => setSort('turnoverCr')}>₹ Cr {sort === 'turnoverCr' && '↓'}</th>
                <th className="r" style={{ cursor: 'pointer' }} onClick={() => setSort('vsVwapPct')}>vs VWAP {sort === 'vsVwapPct' && '↓'}</th>
                <th className="r">Trend</th>
                <th className="r">Day high / low</th>
                <th className="r">Range pos</th>
                <th>Setup</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.symbol}>
                  <td>{r.instrumentKey ? <Link to={`/chart/${enc(r.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{r.symbol}</Link> : r.symbol}</td>
                  <td className="r">{money(r.last)}</td>
                  <td className={`r ${tone(r.changePct)}`}>{pct(r.changePct)}</td>
                  <td className={`r ${r.relVolume >= 2 ? 'up' : ''}`}>{r.relVolume.toFixed(2)}x</td>
                  <td className="r">{r.turnoverCr}</td>
                  <td className={`r ${tone(r.vsVwapPct)}`}>{pct(r.vsVwapPct)}</td>
                  <td className="r muted">{r.trendBars}/12</td>
                  <td className="r muted">{money(r.dayHigh)} / {money(r.dayLow)}</td>
                  <td className="r">{(r.rangePos * 100).toFixed(0)}%</td>
                  <td>
                    {r.flag ? (
                      <span className="row">
                        <span className="tag info" title={`Box ${r.flag.boxLow}–${r.flag.boxHigh} since ${r.flag.boxStart}`}>
                          Flag {money(r.flag.boxLow)}–{money(r.flag.breakout)}
                        </span>
                        <button className="mini buy" onClick={() => plan(r)}>Plan</button>
                      </span>
                    ) : <span className="faint">–</span>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {!rows.length && <div className="empty"><b>{data ? 'Nothing matches' : 'Scanning…'}</b>{onlyFlags ? 'No flag setups right now.' : ''}</div>}
        </div>
      </div>
    </div>
  );
}
