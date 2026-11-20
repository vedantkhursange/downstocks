import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { enc, type QuoteView } from '../api';
import { Change, Price, useOverview } from '../components/Live';
import { SearchBox } from '../components/SearchBox';
import { compact, money, tone } from '../format';
import { useApp } from '../store';

type Sort = 'popular' | 'gainers' | 'losers';

/** Where the day's price sits between its low and high. */
function DayRange({ q }: { q: QuoteView }) {
  if (q.low == null || q.high == null || q.ltp == null || q.high <= q.low) return <span className="muted">–</span>;
  const at = ((q.ltp - q.low) / (q.high - q.low)) * 100;
  return (
    <div className="range" title={`Low ${money(q.low)} · High ${money(q.high)}`}>
      <span className="num small muted">{money(q.low, 0)}</span>
      <div className="range-bar"><i style={{ left: `${Math.min(100, Math.max(0, at))}%` }} /></div>
      <span className="num small muted">{money(q.high, 0)}</span>
    </div>
  );
}

/** Live markets for everyone. Buying and selling needs an account. */
export function MarketsPage() {
  const navigate = useNavigate();
  const { openTicket, guest } = useApp();
  const { data } = useOverview(3000);
  const [sort, setSort] = useState<Sort>('popular');
  const stocks = useMemo(() => {
    const list = [...(data?.stocks ?? [])];
    if (sort === 'gainers') list.sort((a, b) => (b.changePct ?? -99) - (a.changePct ?? -99));
    if (sort === 'losers') list.sort((a, b) => (a.changePct ?? 99) - (b.changePct ?? 99));
    return list;
  }, [data, sort]);

  return (
    <div className="page">
      <div className="row" style={{ gap: 12, flexWrap: 'wrap', marginBottom: 12 }}>
        <h1 style={{ margin: 0, fontSize: 20 }}>Markets</h1>
        <span className="pill"><span className="dot live-dot" /> Live prices</span>
        <div style={{ flex: '1 1 280px', maxWidth: 420, marginLeft: 'auto' }}>
          <SearchBox placeholder="Search any NSE stock, index, future or option" onPick={(i) => navigate(`/chart/${enc(i.instrumentKey)}`)} />
        </div>
      </div>

      <div className="grid g5 idx-grid" style={{ marginBottom: 12 }}>
        {(data?.indices ?? []).map((i) => (
          <Link key={i.instrumentKey} to={`/chart/${enc(i.instrumentKey)}`} className="card stat" style={{ color: 'inherit' }}>
            <div className="label">{i.symbol}</div>
            <div className="value"><Price value={i.ltp} /></div>
            <div className="small"><Change q={i} /></div>
          </Link>
        ))}
      </div>

      <section className="card">
        <div className="card-h">
          <h2>Popular stocks</h2>
          <div className="seg" style={{ marginLeft: 'auto' }}>
            {(['popular', 'gainers', 'losers'] as Sort[]).map((s) => (
              <button key={s} className={sort === s ? 'active' : ''} onClick={() => setSort(s)}>
                {s === 'popular' ? 'Popular' : s === 'gainers' ? 'Top gainers' : 'Top losers'}
              </button>
            ))}
          </div>
        </div>
        <div className="table-wrap">
          <table className="t markets">
            <thead>
              <tr><th>Stock</th><th className="r">Price</th><th className="r">Change</th><th className="hide-sm">Day range</th><th className="r hide-sm">Volume</th><th /></tr>
            </thead>
            <tbody>
              {stocks.map((q) => (
                <tr key={q.instrumentKey} className="clickable" onClick={() => navigate(`/chart/${enc(q.instrumentKey)}`)}>
                  <td><b>{q.symbol}</b><div className="small muted ellipsis" style={{ maxWidth: 220 }}>{q.name}</div></td>
                  <td className="r"><Price value={q.ltp} /></td>
                  <td className={`r num ${tone(q.change)}`}>
                    {q.change != null ? `${q.change > 0 ? '+' : ''}${money(q.change)}` : ''}
                    <div className="small"><Change q={q} /></div>
                  </td>
                  <td className="hide-sm" style={{ minWidth: 180 }}><DayRange q={q} /></td>
                  <td className="r num hide-sm">{compact(q.volume)}</td>
                  <td className="r" onClick={(e) => e.stopPropagation()} style={{ whiteSpace: 'nowrap' }}>
                    <button className="mini buy" onClick={() => openTicket({ instrument: q, side: 'BUY' })}>B</button>{' '}
                    <button className="mini sell" onClick={() => openTicket({ instrument: q, side: 'SELL' })}>S</button>
                  </td>
                </tr>
              ))}
              {!stocks.length && <tr><td colSpan={6} className="muted">Loading live prices…</td></tr>}
            </tbody>
          </table>
        </div>
      </section>
      {guest && (
        <p className="small muted" style={{ textAlign: 'center', marginTop: 14 }}>
          Click any stock for its live chart. <Link to="/signup">Sign up free</Link> to practise buying and selling with ₹1,00,000 of virtual money.
        </p>
      )}
    </div>
  );
}
