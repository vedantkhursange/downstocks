import { Link } from 'react-router-dom';
import { Disclaimer } from '../components/Disclaimer';
import { Logo } from '../components/Logo';

const FEATURES = [
  ['Real Indian market prices', 'NSE stocks, indices, futures and options, with the charges and margins a real broker would apply.'],
  ['Every order type', 'Market, limit, stop-loss and bracket orders with a target and stop that cancel each other.'],
  ['Intraday, delivery and F&O', 'MIS square-off at 15:20, delivery holdings, carry-forward futures and an option chain with Greeks.'],
  ['Charts and drawing tools', 'Candles from 1 minute to 1 day, trend lines, boxes, Fibonacci and position planners.'],
  ['A trading journal', 'Write the plan before the trade, see how it went, and track whether you followed your rules.'],
  ['₹1,00,000 virtual money', 'Make mistakes for free. Reset any time. Nothing you do here touches real money.'],
];

export function Landing() {
  return (
    <div className="public">
      <header className="public-top">
        <Link to="/" className="brand">
          <Logo />
          <span className="word">DownStocks</span>
          <small>PAPER</small>
        </Link>
        <div className="row">
          <Link to="/login" className="btn ghost">Log in</Link>
          <Link to="/signup" className="btn primary">Sign up free</Link>
        </div>
      </header>

      <main className="hero">
        <h1>Learn to trade Indian markets without risking a rupee.</h1>
        <p className="lead muted">
          DownStocks is a free practice platform. You get virtual money and real market prices, and you place orders
          the way you would with a broker. Learn how orders, margins, charges and stop-losses actually work before you
          ever trade for real.
        </p>
        <div className="row" style={{ justifyContent: 'center', marginTop: 18 }}>
          <Link to="/signup" className="btn primary lg">Start practising</Link>
          <Link to="/login" className="btn lg">I have an account</Link>
        </div>
        <p className="small faint" style={{ marginTop: 10 }}>Sign up with your email. No bank details, no KYC, no payment.</p>
      </main>

      <section className="features">
        {FEATURES.map(([title, text]) => (
          <div key={title} className="card feature">
            <b>{title}</b>
            <p className="muted">{text}</p>
          </div>
        ))}
      </section>

      <section className="card honest">
        <h2>What DownStocks is not</h2>
        <ul className="muted">
          <li>It is not a broker. Orders are simulated and never reach an exchange.</li>
          <li>It does not give tips or tell you what to buy. Every decision here is yours to practise.</li>
          <li>Paper profits don't guarantee real ones. Real trading also involves emotions, slippage and risk of loss.</li>
        </ul>
      </section>

      <Disclaimer />
    </div>
  );
}
