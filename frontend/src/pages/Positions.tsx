import { Link } from 'react-router-dom';
import { api, enc, type Position } from '../api';
import { usePoll } from '../hooks';
import { money, PRODUCT_LABEL, rupees, signed, tone } from '../format';
import { useApp } from '../store';

export function PositionsPage() {
  const { version, toast, openTicket } = useApp();
  const { data, refresh } = usePoll(() => api.get<Position[]>('/positions'), 2000, [version]);
  const rows = data ?? [];
  const open = rows.filter((p) => p.netQty !== 0);
  const total = rows.reduce((a, p) => a + p.pnl, 0);
  const realised = rows.reduce((a, p) => a + p.realised, 0);
  const unrealised = rows.reduce((a, p) => a + p.unrealised, 0);
  const charges = rows.reduce((a, p) => a + p.charges, 0);

  const exit = async (p: Position) => {
    if (!window.confirm(`Exit ${Math.abs(p.netQty)} ${p.symbol} at market? Its open stop and target orders will be cancelled first.`)) return;
    try {
      await api.post('/positions/exit', { instrumentKey: p.instrumentKey, product: p.product });
      refresh();
    } catch (e) {
      toast('error', (e as Error).message);
    }
  };

  const exitAll = async () => {
    if (!open.length || !window.confirm(`Exit all ${open.length} open positions at market?`)) return;
    for (const p of open) {
      try {
        await api.post('/positions/exit', { instrumentKey: p.instrumentKey, product: p.product });
      } catch (e) {
        toast('error', `${p.symbol}: ${(e as Error).message}`);
      }
    }
    refresh();
  };

  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 12 }}>
        <h1 style={{ margin: 0 }}>Positions</h1>
        {open.length > 0 && <button className="btn sm danger" style={{ marginLeft: 'auto' }} onClick={exitAll}>Exit all</button>}
      </div>
      <div className="grid g4" style={{ marginBottom: 12 }}>
        <Stat label="Total P&L" value={signed(total)} tone={tone(total)} />
        <Stat label="Realised" value={signed(realised)} tone={tone(realised)} />
        <Stat label="Unrealised" value={signed(unrealised)} tone={tone(unrealised)} />
        <Stat label="Charges today" value={rupees(charges)} />
      </div>
      <div className="card">
        {rows.length === 0 ? (
          <div className="empty">
            <b>No positions today</b>
            Place an order from the watchlist or a chart to see it here.
          </div>
        ) : (
          <div className="table-wrap">
            <table className="t">
              <thead>
                <tr>
                  <th>Instrument</th>
                  <th>Product</th>
                  <th className="r">Net qty</th>
                  <th className="r">Avg</th>
                  <th className="r">LTP</th>
                  <th className="r">Buy / Sell</th>
                  <th className="r">Realised</th>
                  <th className="r">Unrealised</th>
                  <th className="r">P&L</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {rows.map((p) => (
                  <tr key={p.instrumentKey + p.product} style={{ opacity: p.netQty === 0 ? 0.6 : 1 }}>
                    <td>
                      <Link to={`/chart/${enc(p.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{p.symbol}</Link>
                    </td>
                    <td><span className="tag">{PRODUCT_LABEL[p.product]}</span></td>
                    <td className={`r ${tone(p.netQty)}`}>{p.netQty}</td>
                    <td className="r">{money(p.avgPrice)}</td>
                    <td className="r">{money(p.ltp)}</td>
                    <td className="r muted">{p.buyQty} / {p.sellQty}</td>
                    <td className={`r ${tone(p.realised)}`}>{signed(p.realised)}</td>
                    <td className={`r ${tone(p.unrealised)}`}>{signed(p.unrealised)}</td>
                    <td className={`r ${tone(p.pnl)}`} style={{ fontWeight: 700 }}>{signed(p.pnl)}</td>
                    <td className="r">
                      {p.netQty !== 0 && (
                        <span className="row" style={{ justifyContent: 'flex-end' }}>
                          <button className="mini" onClick={() => openTicket({ instrument: { instrumentKey: p.instrumentKey, symbol: p.symbol, type: p.instrumentType, lotSize: p.lotSize, name: p.symbol, segment: '', tick: 0.05, expiry: null, strike: null, underlying: null, exchange: 'NSE' }, side: p.netQty > 0 ? 'BUY' : 'SELL', product: p.product })}>Add</button>
                          <button className="mini sell" onClick={() => exit(p)}>Exit</button>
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
      <p className="small faint">Intraday (MIS) positions are squared off automatically at 15:20. P&L above is before charges.</p>
    </div>
  );
}

export function Stat({ label, value, tone: t = '', sub }: { label: string; value: string; tone?: string; sub?: string }) {
  return (
    <div className="card stat">
      <div className="label">{label}</div>
      <div className={`value num ${t}`}>{value}</div>
      {sub && <div className="small muted">{sub}</div>}
    </div>
  );
}
