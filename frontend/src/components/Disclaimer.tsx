import { Link } from 'react-router-dom';

/** Shown on every page: this is practice with virtual money, not advice, and not a broker. */
export function Disclaimer({ compact = false }: { compact?: boolean }) {
  return (
    <footer className={`disclaimer ${compact ? 'compact' : ''}`}>
      <span>
        <b>Paper trading only.</b> Virtual money, simulated orders. Not investment advice. DownStocks is not a broker
        and is not affiliated with NSE, BSE, SEBI or any broker. Prices may be delayed or wrong.
      </span>
      <span className="links">
        <Link to="/terms">Terms</Link>
        <Link to="/privacy">Privacy</Link>
      </span>
    </footer>
  );
}
