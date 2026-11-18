import { useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { api, enc, type Instrument, type QuoteView } from '../api';
import { money, pct, tone, expiryLabel } from '../format';
import { useApp, useQuotes } from '../store';
import { SearchBox } from './SearchBox';

export function Watchlist({ onNavigate }: { onNavigate?: () => void }) {
  const { watchlists, reloadWatchlists, openTicket, toast } = useApp();
  const [active, setActive] = useState(0);
  const navigate = useNavigate();
  const location = useLocation();
  const list = watchlists[Math.min(active, watchlists.length - 1)];
  const quotes = useQuotes(list?.keys ?? []);

  const add = async (i: Instrument) => {
    if (!list) return;
    try {
      await api.post(`/watchlists/${list.id}/items`, { instrumentKey: i.instrumentKey });
      await reloadWatchlists();
      toast('success', `${i.symbol} added to ${list.name}`);
    } catch (e) {
      toast('error', (e as Error).message);
    }
  };

  const remove = async (key: string) => {
    if (!list) return;
    await api.del(`/watchlists/${list.id}/items?key=${enc(key)}`);
    await reloadWatchlists();
  };

  const newList = async () => {
    const name = window.prompt('Name for the new watchlist', `Watchlist ${watchlists.length + 1}`);
    if (name === null) return;
    await api.post('/watchlists', { name });
    await reloadWatchlists();
    setActive(watchlists.length);
  };

  const rename = async () => {
    if (!list) return;
    const name = window.prompt('Rename watchlist', list.name);
    if (!name) return;
    await api.patch(`/watchlists/${list.id}`, { name });
    await reloadWatchlists();
  };

  const drop = async () => {
    if (!list || watchlists.length <= 1) return;
    if (!window.confirm(`Delete the watchlist "${list.name}"? The symbols in it are not affected.`)) return;
    await api.del(`/watchlists/${list.id}`);
    setActive(0);
    await reloadWatchlists();
  };

  const go = (key: string) => {
    navigate(`/chart/${enc(key)}`);
    onNavigate?.();
  };

  const m = location.pathname.match(/^\/chart\/(.+)$/);
  const current = m ? decodeURIComponent(m[1]) : '';

  return (
    <>
      <div className="wl-search">
        <SearchBox
          onPick={(i) => go(i.instrumentKey)}
          actions={(i) => (
            <button className="mini" title="Add to watchlist" onClick={() => add(i)}>
              +
            </button>
          )}
        />
      </div>
      <div className="wl-tabs" role="tablist">
        {watchlists.map((w, n) => (
          <button key={w.id} className={n === active ? 'active' : ''} onClick={() => setActive(n)} onDoubleClick={rename} title="Double-click to rename">
            {w.name}
          </button>
        ))}
        <button onClick={newList} title="New watchlist">
          +
        </button>
      </div>
      <div className="wl-list">
        {list && list.keys.length === 0 && (
          <div className="wl-empty">
            This watchlist is empty.
            <br />
            Search above and press + to add symbols.
          </div>
        )}
        {list?.keys.map((k) => (
          <Row key={k} k={k} q={quotes.get(k)} active={k === current} onOpen={() => go(k)} onRemove={() => remove(k)}
            onTrade={(side) => {
              const q = quotes.get(k);
              if (q) openTicket({ instrument: q, side });
            }} />
        ))}
      </div>
      {list && (
        <div className="wl-foot">
          <span>
            {list.keys.length} / 100
          </span>
          <span className="row">
            <button className="mini" onClick={rename}>Rename</button>
            {watchlists.length > 1 && <button className="mini" onClick={drop}>Delete</button>}
          </span>
        </div>
      )}
    </>
  );
}

function Row({ k, q, active, onOpen, onRemove, onTrade }: {
  k: string;
  q?: QuoteView;
  active: boolean;
  onOpen: () => void;
  onRemove: () => void;
  onTrade: (s: 'BUY' | 'SELL') => void;
}) {
  const sub = !q ? '' : q.type === 'EQ' ? q.exchange : q.type === 'INDEX' ? 'INDEX' : `${q.type} · ${expiryLabel(q.expiry)}`;
  const tradable = q && q.type !== 'INDEX';
  return (
    <div className={`wl-row ${active ? 'active' : ''}`} onClick={onOpen} tabIndex={0} onKeyDown={(e) => e.key === 'Enter' && onOpen()}>
      <div className="ellipsis">
        <div className="sym ellipsis">{q?.symbol ?? k.split('|')[1]}</div>
        <div className="sub">{sub}</div>
      </div>
      <div className="px num">
        <div className={tone(q?.change)}>{money(q?.ltp)}</div>
        <div className={`small ${tone(q?.change)}`}>
          {q?.change != null ? `${q.change > 0 ? '+' : ''}${money(q.change)} (${pct(q.changePct)})` : '…'}
        </div>
      </div>
      <div className="wl-actions" onClick={(e) => e.stopPropagation()}>
        {tradable && (
          <>
            <button className="mini buy" onClick={() => onTrade('BUY')} title="Buy">B</button>
            <button className="mini sell" onClick={() => onTrade('SELL')} title="Sell">S</button>
          </>
        )}
        <button className="mini" onClick={onOpen} title="Chart">📈</button>
        <button className="mini" onClick={onRemove} title="Remove">🗑</button>
      </div>
    </div>
  );
}
