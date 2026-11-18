import { Link } from 'react-router-dom';
import { api, enc, type Holding } from '../api';
import { usePoll } from '../hooks';
import { money, pct, rupees, signed, tone } from '../format';
import { useApp } from '../store';
import { Stat } from './Positions';

export function HoldingsPage() {
  const { version, openTicket } = useApp();
  const { data } = usePoll(() => api.get<Holding[]>('/holdings'), 5000, [version]);
  const rows = data ?? [];
  const invested = rows.reduce((a, h) => a + h.invested, 0);
  const current = rows.reduce((a, h) => a + h.current, 0);
  const day = rows.reduce((a, h) => a + h.dayPnl, 0);
  const pnl = current - invested;

  const trade = (h: Holding, side: 'BUY' | 'SELL') =>
    openTicket({
      instrument: { instrumentKey: h.instrumentKey, symbol: h.symbol, type: 'EQ', lotSize: 1, name: h.symbol, segment: 'NSE_EQ', tick: 0.05, expiry: null, strike: null, underlying: null, exchange: 'NSE' },
      side,
      product: 'CNC',
      qty: side === 'SELL' ? h.qty : 1,
    });

  return (
    <div className="page">
      <h1>Holdings</h1>
      <div className="grid g4" style={{ marginBottom: 12 }}>
        <Stat label="Current value" value={rupees(current)} />
        <Stat label="Invested" value={rupees(invested)} />
        <Stat label="Total P&L" value={signed(pnl)} tone={tone(pnl)} sub={invested ? pct((pnl / invested) * 100) : undefined} />
        <Stat label="Day's P&L" value={signed(day)} tone={tone(day)} />
      </div>
      <div className="card">
        {rows.length === 0 ? (
          <div className="empty">
            <b>No holdings yet</b>
            Buy with the Delivery (CNC) product to hold stocks for the long term.
          </div>
        ) : (
          <div className="table-wrap">
            <table className="t">
              <thead>
                <tr>
                  <th>Stock</th>
                  <th className="r">Qty</th>
                  <th className="r">Avg price</th>
                  <th className="r">LTP</th>
                  <th className="r">Invested</th>
                  <th className="r">Current</th>
                  <th className="r">Day P&L</th>
                  <th className="r">Overall P&L</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {rows.map((h) => (
                  <tr key={h.instrumentKey}>
                    <td>
                      <Link to={`/chart/${enc(h.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{h.symbol}</Link>
                      {h.t1Qty > 0 && <span className="tag wait" style={{ marginLeft: 6 }} title="Bought today; settles tomorrow">T1 {h.t1Qty}</span>}
                    </td>
                    <td className="r">{h.qty}</td>
                    <td className="r">{money(h.avgPrice)}</td>
                    <td className="r">{money(h.ltp)}</td>
                    <td className="r">{money(h.invested)}</td>
                    <td className="r">{money(h.current)}</td>
                    <td className={`r ${tone(h.dayPnl)}`}>{signed(h.dayPnl)} <span className="small">({pct(h.dayPct)})</span></td>
                    <td className={`r ${tone(h.pnl)}`} style={{ fontWeight: 700 }}>{signed(h.pnl)} <span className="small">({pct(h.pnlPct)})</span></td>
                    <td className="r">
                      <span className="row" style={{ justifyContent: 'flex-end' }}>
                        <button className="mini buy" onClick={() => trade(h, 'BUY')}>Buy</button>
                        <button className="mini sell" onClick={() => trade(h, 'SELL')}>Sell</button>
                      </span>
                    </td>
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
