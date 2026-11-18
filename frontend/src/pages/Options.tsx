import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { api, enc, type OptionChain, type OptionSide } from '../api';
import { usePoll } from '../hooks';
import { compact, expiryLabel, money, pct, tone } from '../format';
import { useApp } from '../store';

const POPULAR = ['NIFTY', 'BANKNIFTY', 'FINNIFTY', 'RELIANCE', 'HDFCBANK', 'ICICIBANK', 'SBIN', 'INFY', 'TCS'];

export function OptionsPage() {
  const { openTicket } = useApp();
  const [params, setParams] = useSearchParams();
  const underlying = (params.get('u') ?? 'NIFTY').toUpperCase();
  const [expiries, setExpiries] = useState<{ expiry: number; date: string }[]>([]);
  const [expiry, setExpiry] = useState<number | null>(null);
  const [all, setAll] = useState<string[]>([]);
  const [greeks, setGreeks] = useState(true);
  const [strikes, setStrikes] = useState(12);

  useEffect(() => {
    api.get<string[]>('/options/underlyings').then(setAll).catch(() => {});
  }, []);
  useEffect(() => {
    setExpiry(null);
    api.get<{ expiry: number; date: string }[]>(`/options/expiries?underlying=${enc(underlying)}`)
      .then((e) => {
        setExpiries(e);
        setExpiry(e[0]?.expiry ?? null);
      })
      .catch(() => setExpiries([]));
  }, [underlying]);

  const { data: chain, error } = usePoll(
    () => (expiry ? api.get<OptionChain>(`/options/chain?underlying=${enc(underlying)}&expiry=${expiry}&strikes=${strikes}`) : Promise.resolve(null)),
    8000,
    [underlying, expiry, strikes],
  );

  const trade = (s: OptionSide, side: 'BUY' | 'SELL') =>
    openTicket({
      instrument: {
        instrumentKey: s.instrumentKey, symbol: s.symbol, type: s.symbol.endsWith('CE') || s.symbol.includes(' CE ') ? 'CE' : 'PE',
        lotSize: chain?.lotSize ?? 1, name: s.symbol, segment: 'NSE_FO', tick: 0.05, expiry: chain?.expiry ?? null, strike: null,
        underlying, exchange: 'NSE', ltp: s.ltp,
      },
      side,
      product: 'MIS',
      qty: chain?.lotSize ?? 1,
    });

  const cell = (s: OptionSide | null, k: keyof OptionSide, fmt: (v: number) => string = money) => (s ? fmt(s[k] as number) : '–');

  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 12, flexWrap: 'wrap' }}>
        <h1 style={{ margin: 0 }}>Option chain</h1>
        <select className="input" style={{ width: 180 }} value={underlying} onChange={(e) => setParams({ u: e.target.value })} aria-label="Underlying">
          {[...new Set([underlying, ...POPULAR, ...all])].map((u) => <option key={u} value={u}>{u}</option>)}
        </select>
        <select className="input" style={{ width: 150 }} value={expiry ?? ''} onChange={(e) => setExpiry(Number(e.target.value))} aria-label="Expiry">
          {expiries.map((e) => <option key={e.expiry} value={e.expiry}>{expiryLabel(e.expiry)}</option>)}
        </select>
        <select className="input" style={{ width: 120 }} value={strikes} onChange={(e) => setStrikes(Number(e.target.value))} aria-label="Strikes">
          {[6, 12, 20, 30].map((n) => <option key={n} value={n}>±{n} strikes</option>)}
        </select>
        <label className="check"><input type="checkbox" checked={greeks} onChange={(e) => setGreeks(e.target.checked)} /> Greeks</label>
      </div>
      {chain && (
        <div className="grid g4" style={{ marginBottom: 12 }}>
          <div className="card stat"><div className="label">Spot</div><div className="value num">{money(chain.spot)}</div></div>
          <div className="card stat"><div className="label">ATM strike</div><div className="value num">{money(chain.atm, 0)}</div><div className="small muted">Lot size {chain.lotSize}</div></div>
          <div className="card stat"><div className="label">PCR (OI)</div><div className="value num">{chain.pcr.toFixed(2)}</div></div>
          <div className="card stat"><div className="label">Max pain</div><div className="value num">{money(chain.maxPain, 0)}</div></div>
        </div>
      )}
      {error && <div className="note err">{error}</div>}
      <div className="card">
        <div className="table-wrap">
          <table className="t oc">
            <thead>
              <tr>
                <th colSpan={greeks ? 7 : 4} style={{ textAlign: 'center' }} className="up">CALLS</th>
                <th />
                <th colSpan={greeks ? 7 : 4} style={{ textAlign: 'center' }} className="down">PUTS</th>
              </tr>
              <tr>
                {greeks && <><th className="r">Delta</th><th className="r">Theta</th><th className="r">IV</th></>}
                <th className="r">OI</th><th className="r">Volume</th><th className="r">Chg%</th><th className="r">LTP</th>
                <th style={{ textAlign: 'center' }}>Strike</th>
                <th className="r">LTP</th><th className="r">Chg%</th><th className="r">Volume</th><th className="r">OI</th>
                {greeks && <><th className="r">IV</th><th className="r">Theta</th><th className="r">Delta</th></>}
              </tr>
            </thead>
            <tbody>
              {chain?.strikes.map((r) => {
                const callItm = chain.spot > 0 && r.strike < chain.spot;
                const putItm = chain.spot > 0 && r.strike > chain.spot;
                return (
                  <tr key={r.strike} className={r.strike === chain.atm ? 'atm' : ''}>
                    {greeks && <>
                      <td className={`r ${callItm ? 'itm' : ''}`}>{cell(r.call, 'delta', (v) => v.toFixed(2))}</td>
                      <td className={`r ${callItm ? 'itm' : ''}`}>{cell(r.call, 'theta', (v) => v.toFixed(1))}</td>
                      <td className={`r ${callItm ? 'itm' : ''}`}>{cell(r.call, 'iv', (v) => v.toFixed(1))}</td>
                    </>}
                    <td className={`r ${callItm ? 'itm' : ''}`}>{r.call ? compact(r.call.oi) : '–'}</td>
                    <td className={`r ${callItm ? 'itm' : ''}`}>{r.call ? compact(r.call.volume) : '–'}</td>
                    <td className={`r ${callItm ? 'itm' : ''} ${tone(r.call?.changePct)}`}>{r.call ? pct(r.call.changePct) : '–'}</td>
                    <td className={`r ${callItm ? 'itm' : ''}`}>
                      {r.call && (
                        <span className="row" style={{ justifyContent: 'flex-end', gap: 4 }}>
                          <b className="clickable" onClick={() => trade(r.call!, 'BUY')}>{money(r.call.ltp)}</b>
                          <button className="mini buy" onClick={() => trade(r.call!, 'BUY')}>B</button>
                          <button className="mini sell" onClick={() => trade(r.call!, 'SELL')}>S</button>
                        </span>
                      )}
                    </td>
                    <td className="strike">{money(r.strike, 0)}</td>
                    <td className={`r ${putItm ? 'itm' : ''}`}>
                      {r.put && (
                        <span className="row" style={{ gap: 4 }}>
                          <button className="mini buy" onClick={() => trade(r.put!, 'BUY')}>B</button>
                          <button className="mini sell" onClick={() => trade(r.put!, 'SELL')}>S</button>
                          <b className="clickable" onClick={() => trade(r.put!, 'BUY')}>{money(r.put.ltp)}</b>
                        </span>
                      )}
                    </td>
                    <td className={`r ${putItm ? 'itm' : ''} ${tone(r.put?.changePct)}`}>{r.put ? pct(r.put.changePct) : '–'}</td>
                    <td className={`r ${putItm ? 'itm' : ''}`}>{r.put ? compact(r.put.volume) : '–'}</td>
                    <td className={`r ${putItm ? 'itm' : ''}`}>{r.put ? compact(r.put.oi) : '–'}</td>
                    {greeks && <>
                      <td className={`r ${putItm ? 'itm' : ''}`}>{cell(r.put, 'iv', (v) => v.toFixed(1))}</td>
                      <td className={`r ${putItm ? 'itm' : ''}`}>{cell(r.put, 'theta', (v) => v.toFixed(1))}</td>
                      <td className={`r ${putItm ? 'itm' : ''}`}>{cell(r.put, 'delta', (v) => v.toFixed(2))}</td>
                    </>}
                  </tr>
                );
              })}
            </tbody>
          </table>
          {!chain && !error && <div className="empty"><b>Loading option chain…</b>Prices for every strike are fetched live.</div>}
        </div>
      </div>
      {chain && chain.futures.length > 0 && (
        <div className="card" style={{ marginTop: 12 }}>
          <div className="card-h"><h2>Futures</h2></div>
          <div className="table-wrap">
            <table className="t">
              <thead><tr><th>Contract</th><th>Expiry</th><th className="r">Lot</th><th /></tr></thead>
              <tbody>
                {chain.futures.map((f) => (
                  <tr key={f.instrumentKey}>
                    <td style={{ fontWeight: 600 }}>{f.symbol}</td>
                    <td className="muted">{expiryLabel(f.expiry)}</td>
                    <td className="r">{f.lotSize}</td>
                    <td className="r">
                      <span className="row" style={{ justifyContent: 'flex-end' }}>
                        <a className="mini" href={`/chart/${enc(f.instrumentKey)}`}>Chart</a>
                        <button className="mini buy" onClick={() => openTicket({ instrument: { instrumentKey: f.instrumentKey, symbol: f.symbol, type: 'FUT', lotSize: f.lotSize, name: f.symbol, segment: 'NSE_FO', tick: 0.05, expiry: f.expiry, strike: null, underlying, exchange: 'NSE' }, side: 'BUY', product: 'NRML', qty: f.lotSize })}>B</button>
                        <button className="mini sell" onClick={() => openTicket({ instrument: { instrumentKey: f.instrumentKey, symbol: f.symbol, type: 'FUT', lotSize: f.lotSize, name: f.symbol, segment: 'NSE_FO', tick: 0.05, expiry: f.expiry, strike: null, underlying, exchange: 'NSE' }, side: 'SELL', product: 'NRML', qty: f.lotSize })}>S</button>
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
