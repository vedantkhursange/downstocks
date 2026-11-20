import { Link, useLocation } from 'react-router-dom';
import { money } from '../format';
import { useApp, useQuote } from '../store';

/** For visitors: "Buy" and "Sell" open this instead of an order ticket. */
export function SignupGate() {
  const { ticket, closeTicket } = useApp();
  const location = useLocation();
  const q = useQuote(ticket?.instrument.instrumentKey);
  if (!ticket) return null;
  const sym = ticket.instrument.symbol;
  const ltp = q?.ltp ?? ('ltp' in ticket.instrument ? ticket.instrument.ltp : undefined);
  const state = { from: location.pathname + location.search };
  return (
    <div className="ticket-wrap" onClick={closeTicket}>
      <div className="ticket gate" onClick={(e) => e.stopPropagation()} role="dialog" aria-label="Sign up to trade">
        <div className={`ticket-h ${ticket.side === 'BUY' ? 'buy' : 'sell'}`}>
          <div>
            <div className="sym">{ticket.side === 'BUY' ? 'Buy' : 'Sell'} {sym}</div>
            <div className="sub">Live price {money(ltp)}</div>
          </div>
        </div>
        <div className="ticket-b">
          <h3 style={{ margin: 0 }}>Practise this trade for free</h3>
          <p className="muted" style={{ margin: 0 }}>
            Create a free account to place this order with <b>₹1,00,000 of virtual money</b>. You'll see your
            profit or loss live, with real charges and margins, and nothing touches real money.
          </p>
          <ul className="muted small gate-list">
            <li>Sign up with just your email. No bank details or KYC.</li>
            <li>Market, limit, stop-loss and bracket orders.</li>
            <li>A journal that shows what worked and what didn't.</li>
          </ul>
        </div>
        <div className="ticket-f">
          <button className="btn ghost" onClick={closeTicket}>Not now</button>
          <Link to="/login" state={state} className="btn" style={{ marginLeft: 'auto' }}>Log in</Link>
          <Link to="/signup" state={state} className="btn primary">Sign up free</Link>
        </div>
      </div>
    </div>
  );
}
