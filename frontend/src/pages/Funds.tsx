import { useState } from 'react';
import { api, type Funds, type FundTxn } from '../api';
import { usePoll } from '../hooks';
import { date, rupees, signed, time, tone } from '../format';
import { useApp } from '../store';
import { Stat } from './Positions';

export function FundsPage() {
  const { version, toast, refreshFunds } = useApp();
  const { data, refresh } = usePoll(() => api.get<{ summary: Funds; history: FundTxn[] }>('/funds'), 5000, [version]);
  const [amount, setAmount] = useState('50000');
  const [busy, setBusy] = useState(false);
  const f = data?.summary;

  const move = async (kind: 'add' | 'withdraw') => {
    const n = parseFloat(amount.replace(/,/g, ''));
    if (!(n > 0)) return toast('error', 'Enter an amount');
    setBusy(true);
    try {
      await api.post(`/funds/${kind}`, { amount: n });
      refresh();
      refreshFunds();
    } catch (e) {
      toast('error', (e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page">
      <h1>Funds</h1>
      <div className="grid g4" style={{ marginBottom: 12 }}>
        <Stat label="Available to trade" value={rupees(f?.available)} tone={tone(f?.available)} />
        <Stat label="Used margin" value={rupees(f?.usedMargin)} sub={f?.blockedForOrders ? `+ ${rupees(f.blockedForOrders)} for open orders` : undefined} />
        <Stat label="Cash balance" value={rupees(f?.cash)} />
        <Stat label="Holdings value" value={rupees(f?.holdingsValue)} />
      </div>
      <div className="grid g2" style={{ alignItems: 'start' }}>
        <div className="card">
          <div className="card-h"><h2>Add or withdraw virtual money</h2></div>
          <div className="card-b" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <div className="row" style={{ flexWrap: 'wrap' }}>
              {[10000, 50000, 100000, 500000].map((v) => (
                <button key={v} className="btn sm" onClick={() => setAmount(String(v))}>{rupees(v, 0)}</button>
              ))}
            </div>
            <input className="input num" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} aria-label="Amount" />
            <div className="row">
              <button className="btn primary" disabled={busy} onClick={() => move('add')}>Add funds</button>
              <button className="btn" disabled={busy} onClick={() => move('withdraw')}>Withdraw</button>
            </div>
            <div className="note">This is virtual money for practice. Nothing is charged to any bank account.</div>
          </div>
        </div>
        <div className="card">
          <div className="card-h"><h2>Today</h2></div>
          <div className="card-b">
            <table className="t">
              <tbody>
                <tr><td>Realised P&L</td><td className={`r ${tone(f?.realisedToday)}`}>{signed(f?.realisedToday)}</td></tr>
                <tr><td>Unrealised P&L</td><td className={`r ${tone(f?.unrealised)}`}>{signed(f?.unrealised)}</td></tr>
                <tr><td>Charges</td><td className="r">{rupees(f?.chargesToday)}</td></tr>
                <tr><td>Total money added</td><td className="r">{rupees(f?.totalAdded)}</td></tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
      <div className="card" style={{ marginTop: 12 }}>
        <div className="card-h"><h2>History</h2></div>
        <div className="table-wrap">
          <table className="t">
            <thead>
              <tr><th>Date</th><th>Type</th><th>Note</th><th className="r">Amount</th><th className="r">Balance after</th></tr>
            </thead>
            <tbody>
              {(data?.history ?? []).map((t) => (
                <tr key={t.id}>
                  <td className="muted">{date(t.time)} {time(t.time)}</td>
                  <td><span className={`tag ${t.amount >= 0 ? 'ok' : 'bad'}`}>{t.kind}</span></td>
                  <td>{t.note}</td>
                  <td className={`r ${tone(t.amount)}`}>{signed(t.amount)}</td>
                  <td className="r">{rupees(t.balanceAfter)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
