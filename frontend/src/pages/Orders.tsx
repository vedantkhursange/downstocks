import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, enc, type Order, type Trade } from '../api';
import { usePoll } from '../hooks';
import { date, money, PRODUCT_LABEL, STATUS_LABEL, time, TYPE_LABEL } from '../format';
import { useApp } from '../store';

type Tab = 'open' | 'executed' | 'trades' | 'history';

export function OrdersPage() {
  const { version, toast } = useApp();
  const [tab, setTab] = useState<Tab>('open');
  const today = usePoll(() => api.get<Order[]>('/orders'), 2000, [version]);
  const history = usePoll(() => (tab === 'history' ? api.get<Order[]>('/orders?date=all') : Promise.resolve([] as Order[])), 0, [tab, version]);
  const trades = usePoll(() => (tab === 'trades' ? api.get<Trade[]>('/trades') : Promise.resolve([] as Trade[])), 0, [tab, version]);
  const all = today.data ?? [];
  const open = all.filter((o) => o.status === 'OPEN' || o.status === 'TRIGGER_PENDING');
  const done = all.filter((o) => !(o.status === 'OPEN' || o.status === 'TRIGGER_PENDING'));

  const cancel = async (o: Order) => {
    try {
      await api.del(`/orders/${o.id}`);
      today.refresh();
    } catch (e) {
      toast('error', (e as Error).message);
    }
  };

  const modify = async (o: Order) => {
    const isStop = o.orderType === 'SL' || o.orderType === 'SLM';
    const field = isStop ? 'trigger price' : 'price';
    const current = isStop ? o.triggerPrice : o.price;
    if (o.orderType === 'MARKET') return toast('info', 'Market orders cannot be modified');
    const v = window.prompt(`New ${field} for ${o.side} ${o.qty} ${o.symbol}`, String(current));
    if (v === null) return;
    const n = parseFloat(v);
    if (!(n > 0)) return toast('error', 'Enter a valid price');
    try {
      await api.patch(`/orders/${o.id}`, isStop ? { triggerPrice: n, ...(o.orderType === 'SL' ? { price: n } : {}) } : { price: n });
      today.refresh();
      toast('success', `Order modified: ${field} ${money(n)}`);
    } catch (e) {
      toast('error', (e as Error).message);
    }
  };

  const cancelAll = async () => {
    if (!open.length || !window.confirm(`Cancel all ${open.length} open orders?`)) return;
    for (const o of open) await api.del(`/orders/${o.id}`).catch(() => {});
    today.refresh();
  };

  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 4 }}>
        <h1 style={{ margin: 0 }}>Orders</h1>
        {tab === 'open' && open.length > 1 && <button className="btn sm danger" style={{ marginLeft: 'auto' }} onClick={cancelAll}>Cancel all</button>}
      </div>
      <div className="tabs">
        <button className={tab === 'open' ? 'active' : ''} onClick={() => setTab('open')}>Open ({open.length})</button>
        <button className={tab === 'executed' ? 'active' : ''} onClick={() => setTab('executed')}>Closed today ({done.length})</button>
        <button className={tab === 'trades' ? 'active' : ''} onClick={() => setTab('trades')}>Trade book</button>
        <button className={tab === 'history' ? 'active' : ''} onClick={() => setTab('history')}>History</button>
      </div>
      <div className="card">
        {tab === 'open' && <OrderTable rows={open} onCancel={cancel} onModify={modify} empty="You have no open orders" />}
        {tab === 'executed' && <OrderTable rows={done} empty="No closed orders today" />}
        {tab === 'history' && <OrderTable rows={history.data ?? []} withDate empty="No orders yet" />}
        {tab === 'trades' && <TradeTable rows={trades.data ?? []} />}
      </div>
    </div>
  );
}

function statusTag(o: Order) {
  const cls = o.status === 'COMPLETE' ? 'ok' : o.status === 'CANCELLED' || o.status === 'REJECTED' ? 'bad' : 'wait';
  return <span className={`tag ${cls}`} title={o.message ?? ''}>{STATUS_LABEL[o.status]}</span>;
}

function OrderTable({ rows, onCancel, onModify, withDate, empty }: {
  rows: Order[];
  onCancel?: (o: Order) => void;
  onModify?: (o: Order) => void;
  withDate?: boolean;
  empty: string;
}) {
  if (!rows.length) return <div className="empty"><b>{empty}</b>Orders you place appear here.</div>;
  return (
    <div className="table-wrap">
      <table className="t">
        <thead>
          <tr>
            <th>Time</th>
            <th>Side</th>
            <th>Instrument</th>
            <th>Product</th>
            <th>Type</th>
            <th className="r">Qty</th>
            <th className="r">Price</th>
            <th className="r">Trigger</th>
            <th className="r">Avg</th>
            <th>Status</th>
            <th>Note</th>
            {onCancel && <th />}
          </tr>
        </thead>
        <tbody>
          {rows.map((o) => (
            <tr key={o.id}>
              <td className="muted">{withDate ? `${date(o.createdAt)} ` : ''}{time(o.createdAt)}</td>
              <td><span className={`tag ${o.side === 'BUY' ? 'buy' : 'sell'}`}>{o.side}</span></td>
              <td>
                <Link to={`/chart/${enc(o.instrumentKey)}`} style={{ color: 'var(--text)', fontWeight: 600 }}>{o.symbol}</Link>
                {o.tag !== 'MANUAL' && <span className="tag info" style={{ marginLeft: 6 }}>{o.tag}</span>}
                {o.amo && <span className="tag wait" style={{ marginLeft: 6 }}>AMO</span>}
              </td>
              <td className="muted">{PRODUCT_LABEL[o.product]}</td>
              <td className="muted">{TYPE_LABEL[o.orderType]}</td>
              <td className="r">{o.filledQty}/{o.qty}</td>
              <td className="r">{o.price ? money(o.price) : '–'}</td>
              <td className="r">{o.triggerPrice ? money(o.triggerPrice) : '–'}</td>
              <td className="r">{o.avgPrice ? money(o.avgPrice) : '–'}</td>
              <td>{statusTag(o)}</td>
              <td className="small muted">{o.message ?? (o.stopLoss || o.target ? `SL ${money(o.stopLoss)} · TGT ${money(o.target)}` : '')}</td>
              {onCancel && (
                <td className="r">
                  <span className="row" style={{ justifyContent: 'flex-end' }}>
                    {onModify && o.orderType !== 'MARKET' && <button className="mini" onClick={() => onModify(o)}>Modify</button>}
                    <button className="mini sell" onClick={() => onCancel(o)}>Cancel</button>
                  </span>
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function TradeTable({ rows }: { rows: Trade[] }) {
  if (!rows.length) return <div className="empty"><b>No trades today</b>Executed fills appear here.</div>;
  return (
    <div className="table-wrap">
      <table className="t">
        <thead>
          <tr>
            <th>Time</th>
            <th>Side</th>
            <th>Instrument</th>
            <th>Product</th>
            <th className="r">Qty</th>
            <th className="r">Price</th>
            <th className="r">Value</th>
            <th className="r">Charges</th>
            <th className="r">Realised</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((t) => (
            <tr key={t.id}>
              <td className="muted">{time(t.time)}</td>
              <td><span className={`tag ${t.side === 'BUY' ? 'buy' : 'sell'}`}>{t.side}</span></td>
              <td style={{ fontWeight: 600 }}>{t.symbol}</td>
              <td className="muted">{PRODUCT_LABEL[t.product]}</td>
              <td className="r">{t.qty}</td>
              <td className="r">{money(t.price)}</td>
              <td className="r">{money(t.qty * t.price)}</td>
              <td className="r muted">{money(t.charges)}</td>
              <td className={`r ${t.realisedPnl > 0 ? 'up' : t.realisedPnl < 0 ? 'down' : ''}`}>{t.realisedPnl ? money(t.realisedPnl) : '–'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
