import { Link } from 'react-router-dom';
import { Disclaimer } from '../components/Disclaimer';
import { Logo } from '../components/Logo';

// Plain-language drafts. Have a lawyer review them before the public launch.

function LegalShell({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div className="public">
      <header className="public-top">
        <Link to="/" className="brand">
          <Logo />
          <span className="word">DownStocks</span>
        </Link>
      </header>
      <article className="card legal">
        <h1>{title}</h1>
        <p className="small faint">Last updated 19 November 2026</p>
        {children}
      </article>
      <Disclaimer />
    </div>
  );
}

export function Terms() {
  return (
    <LegalShell title="Terms of Use">
      <h2>1. What DownStocks is</h2>
      <p>
        DownStocks is a free educational website for practising trading with <b>virtual money</b>. Orders you place are
        simulated. They are never sent to any stock exchange or broker, and no real money, shares or contracts change hands.
      </p>
      <h2>2. Not investment advice</h2>
      <p>
        Nothing on DownStocks is investment, financial, tax or legal advice, or a recommendation to buy or sell anything.
        DownStocks is not registered with SEBI as an investment adviser or research analyst, and is not a broker. Tools such as
        the scanner show data that matches filters you choose; they are not tips. Results in paper trading do not predict
        results with real money.
      </p>
      <h2>3. No affiliation</h2>
      <p>DownStocks is independent and is not affiliated with or endorsed by NSE, BSE, SEBI or any broker.</p>
      <h2>4. Market data</h2>
      <p>
        Prices may be delayed, incomplete or wrong, and features may be unavailable at times. Don't use DownStocks prices to make
        real trading decisions.
      </p>
      <h2>5. Your account</h2>
      <ul>
        <li>You must be 18 or older, or use DownStocks with a parent's or guardian's permission.</li>
        <li>Keep your login to yourself. One account per person.</li>
        <li>Don't misuse the service: no automated scraping, no attempts to break in or overload it, no harassment.</li>
        <li>We may suspend accounts that break these terms. You can delete your account any time from your profile.</li>
      </ul>
      <h2>6. No warranty</h2>
      <p>
        DownStocks is provided free and "as is". To the extent the law allows, we aren't liable for any loss arising from
        using it, including decisions you make elsewhere based on it.
      </p>
      <h2>7. Changes</h2>
      <p>We may update these terms. If the changes are important we'll show a notice when you log in.</p>
      <h2>8. Contact</h2>
      <p>Questions: write to the contact address shown on this site.</p>
    </LegalShell>
  );
}

export function Privacy() {
  return (
    <LegalShell title="Privacy Policy">
      <p>
        We collect as little as possible. This policy follows India's Digital Personal Data Protection Act, 2023.
      </p>
      <h2>What we collect</h2>
      <ul>
        <li><b>Your email address</b>, to send login codes and identify your account. If you sign in with Google or Facebook, we receive your name and email from them, nothing else.</li>
        <li><b>Your name</b>, as you type it.</li>
        <li><b>A password hash</b>, if you set a password. We never store the password itself.</li>
        <li><b>Your practice activity</b>: virtual orders, trades, funds, watchlists, journal notes and chart drawings.</li>
        <li><b>Basic security logs</b>: login times, IP address and browser type, to protect accounts from abuse.</li>
      </ul>
      <p>We never ask for PAN, Aadhaar, bank or card details. Please don't put them in journal notes.</p>
      <h2>Why</h2>
      <p>Only to run your practice account, keep it secure, and understand overall usage (for example, how many people sign up).</p>
      <h2>Who we share it with</h2>
      <p>
        We don't sell your data or show ads. We use service providers only to run the site: hosting, sign-in (Google Firebase), and email delivery of
        login codes. They process data on our behalf.
      </p>
      <h2>Cookies</h2>
      <p>One essential cookie keeps you logged in. We don't use advertising or tracking cookies.</p>
      <h2>How long we keep it</h2>
      <p>While your account exists. Login codes are deleted within a day. Security logs are kept for up to a year.</p>
      <h2>Your rights</h2>
      <p>
        You can see and correct your details in your profile, and <b>delete your account</b> there. Deleting removes your
        details and all your practice data permanently. For anything else, contact us at the address shown on this site.
      </p>
    </LegalShell>
  );
}
