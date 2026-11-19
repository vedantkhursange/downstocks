import { useEffect, useMemo, useState } from 'react';
import { api, type Order, type OrderPreview, type OrderType, type Product, type Side } from '../api';
import { expiryLabel, money, pct, rupees, tone } from '../format';
import { useApp, useQuote } from '../store';

/** Buy/sell panel: product, order type, quantity, price, trigger, and optional stop + target (bracket). */
export function OrderTicket() {
  const { ticket, closeTicket, status, toast, refreshFunds } = useApp();
  if (!ticket) return null;
  return <TicketForm key={`${ticket.instrument.instrumentKey}-${ticket.side}-${ticket.price ?? ''}`} onClose={closeTicket}
    status={status?.session ?? 'CLOSED'} toast={toast} refreshFunds={refreshFunds} />;
}

function TicketForm({ onClose, status, toast, refreshFunds }: {
  onClose: () => void;
  status: string;
  toast: (l: 'info' | 'success' | 'warn' | 'error', t: string) => void;
  refreshFunds: () => void;
}) {
  const { ticket } = useApp();
  const t = ticket!;
  const ins = t.instrument;
  const q = useQuote(ins.instrumentKey);
  const fo = ins.type === 'FUT' || ins.type === 'CE' || ins.type === 'PE';
  const lot = ins.lotSize || 1;
  const [side, setSide] = useState<Side>(t.side);
  const [product, setProduct] = useState<Product>(t.product ?? 'MIS');
  const [orderType, setOrderType] = useState<OrderType>(t.orderType ?? (t.price ? 'LIMIT' : 'MARKET'));
  const [qtyText, setQtyText] = useState(String(fo ? Math.max(1, Math.round((t.qty ?? lot) / lot)) : t.qty ?? 1));
  const [price, setPrice] = useState(t.price ? String(t.price) : '');
  const [trigger, setTrigger] = useState(t.triggerPrice ? String(t.triggerPrice) : '');
  const [bracket, setBracket] = useState(!!(t.stopLoss || t.target));
  const [stop, setStop] = useState(t.stopLoss ? String(t.stopLoss) : '');
  const [target, setTarget] = useState(t.target ? String(t.target) : '');
  const [riskBudget, setRiskBudget] = useState('500');
  const [setup, setSetup] = useState(t.setup ?? '');
  const [plan, setPlan] = useState(t.plan ?? '');
  const marketOpen = status === 'OPEN' || status === 'PRACTICE';
  const [amo, setAmo] = useState(!marketOpen);
  const [preview, setPreview] = useState<OrderPreview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const units = Math.max(0, parseInt(qtyText || '0', 10) || 0);
  const qty = fo ? units * lot : units;
  const ltp = q?.ltp ?? (ins as { ltp?: number }).ltp ?? 0;
  const needsPrice = orderType === 'LIMIT' || orderType === 'SL';
  const needsTrigger = orderType === 'SL' || orderType === 'SLM';
  // A stop order fills near its trigger, a limit order at its price, a market order at the last price.
  const entryRef = needsTrigger ? parseFloat(trigger) || ltp : needsPrice ? parseFloat(price) || 0 : ltp;
  const stopN = parseFloat(stop) || 0;
  const targetN = parseFloat(target) || 0;
  const riskPer = bracket && stopN > 0 && entryRef > 0 ? Math.abs(entryRef - stopN) : 0;
  const rewardPer = bracket && targetN > 0 && entryRef > 0 ? Math.abs(targetN - entryRef) : 0;

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  useEffect(() => {
    if (qty <= 0) return;
    const h = window.setTimeout(() => {
      api.post<OrderPreview>('/orders/preview', { instrumentKey: ins.instrumentKey, side, product, qty, price: entryRef })
        .then(setPreview).catch(() => setPreview(null));
    }, 250);
    return () => window.clearTimeout(h);
  }, [ins.instrumentKey, side, product, qty, entryRef]);

  const products: Product[] = useMemo(() => (fo ? ['MIS', 'NRML'] : ['MIS', 'CNC']), [fo]);

  const sizeByRisk = () => {
    const budget = parseFloat(riskBudget) || 0;
    if (!riskPer || !budget) return;
    const raw = Math.floor(budget / riskPer);
    setQtyText(String(fo ? Math.max(1, Math.floor(raw / lot)) : Math.max(1, raw)));
  };

  const submit = async () => {
    setError(null);
    if (qty <= 0) return setError('Enter a quantity');
    setBusy(true);
    try {
      const o = await api.post<Order>('/orders', {
        instrumentKey: ins.instrumentKey,
        side,
        product,
        orderType,
        qty,
        price: needsPrice ? parseFloat(price) || 0 : 0,
        triggerPrice: needsTrigger ? parseFloat(trigger) || 0 : 0,
        amo: !marketOpen && amo,
        stopLoss: bracket ? stopN : 0,
        target: bracket ? targetN : 0,
        setup: bracket ? setup || 'Bracket order' : null,
        plan: bracket ? plan : null,
      });
      toast(o.status === 'COMPLETE' ? 'success' : 'info',
        o.status === 'COMPLETE' ? `Executed: ${o.side} ${o.qty} ${o.symbol} @ ${money(o.avgPrice)}` : `Order placed: ${o.side} ${o.qty} ${o.symbol}`);
      refreshFunds();
      onClose();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const sub = ins.type === 'EQ' ? `${ins.exchange} · ${ins.name}` : ins.type === 'INDEX' ? 'Index' : `${ins.type} · lot ${lot} · exp ${expiryLabel(ins.expiry)}`;

  return (
    <div className="ticket-wrap" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="ticket" role="dialog" aria-label={`${side} ${ins.symbol}`}>
        <div className={`ticket-h ${side === 'BUY' ? 'buy' : 'sell'}`}>
          <div className="grow ellipsis">
            <div className="sym ellipsis">{ins.symbol}</div>
            <div className="sub ellipsis">
              {sub} · LTP {money(ltp)} <span>({pct(q?.changePct)})</span>
            </div>
          </div>
          <div className="switch">
            <button className={side === 'BUY' ? 'active' : ''} onClick={() => setSide('BUY')}>Buy</button>
            <button className={side === 'SELL' ? 'active' : ''} onClick={() => setSide('SELL')}>Sell</button>
          </div>
          <button className="icon-btn" style={{ background: 'transparent', color: '#fff', borderColor: 'rgba(255,255,255,.35)' }} onClick={onClose} aria-label="Close">
            ✕
          </button>
        </div>

        <div className="ticket-b">
          <div className="row" style={{ flexWrap: 'wrap', gap: 10 }}>
            <div className="seg" role="radiogroup" aria-label="Product">
              {products.map((p) => (
                <button key={p} className={product === p ? 'active' : ''} onClick={() => setProduct(p)}>
                  {p === 'MIS' ? 'Intraday' : p === 'CNC' ? 'Delivery' : 'Carry forward'} <span className="faint">{p}</span>
                </button>
              ))}
            </div>
          </div>
          <div className="seg" role="radiogroup" aria-label="Order type">
            {(['MARKET', 'LIMIT', 'SL', 'SLM'] as OrderType[]).map((o) => (
              <button key={o} className={orderType === o ? 'active' : ''} onClick={() => setOrderType(o)}>
                {o === 'SLM' ? 'SL-M' : o === 'MARKET' ? 'Market' : o === 'LIMIT' ? 'Limit' : 'SL'}
              </button>
            ))}
          </div>

          <div className="grid g3" style={{ gridTemplateColumns: 'repeat(3, minmax(0,1fr))' }}>
            <div className="field">
              <label>{fo ? `Lots (×${lot})` : 'Qty'}</label>
              <input className="input num" inputMode="numeric" value={qtyText} onChange={(e) => setQtyText(e.target.value.replace(/\D/g, ''))} />
            </div>
            <div className="field">
              <label>Price</label>
              <input className="input num" inputMode="decimal" disabled={!needsPrice} placeholder={needsPrice ? '' : 'Market'}
                value={needsPrice ? price : ''} onChange={(e) => setPrice(e.target.value)} />
            </div>
            <div className="field">
              <label>Trigger</label>
              <input className="input num" inputMode="decimal" disabled={!needsTrigger} value={needsTrigger ? trigger : ''}
                onChange={(e) => setTrigger(e.target.value)} />
            </div>
          </div>
          {fo && <div className="small muted">Quantity: {qty} ({units} lot{units === 1 ? '' : 's'})</div>}

          <label className="check">
            <input type="checkbox" checked={bracket} onChange={(e) => setBracket(e.target.checked)} />
            Add stop-loss and target (they cancel each other when one fills)
          </label>
          {bracket && (
            <div className="bracket">
              <div className="grid g2" style={{ gridTemplateColumns: 'repeat(2, minmax(0,1fr))' }}>
                <div className="field">
                  <label>Stop-loss (SL-M trigger)</label>
                  <input className="input num" inputMode="decimal" value={stop} onChange={(e) => setStop(e.target.value)} />
                </div>
                <div className="field">
                  <label>Target (limit)</label>
                  <input className="input num" inputMode="decimal" value={target} onChange={(e) => setTarget(e.target.value)} />
                </div>
              </div>
              <div className="row" style={{ flexWrap: 'wrap' }}>
                <span className="small muted">Risk / share {money(riskPer)} · Reward / share {money(rewardPer)}</span>
                <span className={`small ${rewardPer >= riskPer * 1.5 ? 'up' : 'down'}`} style={{ marginLeft: 'auto' }}>
                  R:R {riskPer ? (rewardPer / riskPer).toFixed(2) : '–'}
                </span>
              </div>
              <div className="row small">
                <span className="muted">Total risk</span>
                <b className="down num">{rupees(riskPer * qty)}</b>
                <span className="muted" style={{ marginLeft: 12 }}>Reward</span>
                <b className="up num">{rupees(rewardPer * qty)}</b>
              </div>
              <div className="row">
                <span className="small muted">Size by risk ₹</span>
                <input className="input num" style={{ width: 90, height: 28 }} value={riskBudget} onChange={(e) => setRiskBudget(e.target.value)} />
                <button className="btn sm" onClick={sizeByRisk} disabled={!riskPer}>Set qty</button>
              </div>
              <input className="input" placeholder="Setup, e.g. Flag breakout" value={setup} onChange={(e) => setSetup(e.target.value)} />
              <textarea className="input" rows={2} placeholder="Plan: why this trade, what cancels it" value={plan} onChange={(e) => setPlan(e.target.value)} />
            </div>
          )}

          {!marketOpen && (
            <label className="check note warn">
              <input type="checkbox" checked={amo} onChange={(e) => setAmo(e.target.checked)} />
              Market is closed. Place as an after-market order (AMO) for the next session.
            </label>
          )}
          {product === 'MIS' && <div className="note">Intraday positions are squared off automatically at 15:20.</div>}
          {error && <div className="note err">{error}</div>}
        </div>

        <div className="ticket-f">
          <div className="grow small">
            <div>
              Margin <b className="num">{rupees(preview?.margin)}</b> <span className="faint">({preview?.leverage})</span>
            </div>
            <div className="muted">
              Charges ≈ {rupees(preview?.chargesTotal)} · Available <span className={tone(preview?.available)}>{rupees(preview?.available)}</span>
            </div>
          </div>
          <button className="btn ghost" onClick={onClose}>Cancel</button>
          <button className={`btn ${side === 'BUY' ? 'buy' : 'sell'}`} onClick={submit} disabled={busy || qty <= 0}>
            {busy ? 'Placing…' : side === 'BUY' ? 'Buy' : 'Sell'}
          </button>
        </div>
      </div>
    </div>
  );
}
