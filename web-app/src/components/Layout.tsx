import { NavLink } from 'react-router-dom';
import { Home, Users, CreditCard, Calendar, PiggyBank, BarChart2, Settings } from 'lucide-react';
import { useApp } from '../context/AppContext';
import RadafiqLogo from './RadafiqLogo';
import AnimatedAvatar from './AnimatedAvatar';
import '../styles/ledger.css';

const tabs = [
  ['dashboard', 'Home', Home], ['accounts', 'Accounts', CreditCard],
  ['customers', 'Customers', Users], ['emi', 'EMI', Calendar],
  ['settings', 'Settings', Settings],
] as const;

export default function Layout({ children }: { children: React.ReactNode }) {
  const { profile } = useApp();
  const links = tabs.map(([path, label, Icon]) => (
    <NavLink key={path} to={`/${path}`} className="ledger-link">
      <span><Icon size={20} /></span>{label}
    </NavLink>
  ));
  return (
    <div className="app-layout">
      <aside className="sidebar">
        <div className="nav-logo"><RadafiqLogo size={38} />Radafiq</div>
        <nav aria-label="Main">{links}
          <NavLink className="ledger-link" to="/savings"><span><PiggyBank size={20} /></span>Savings</NavLink>
          <NavLink className="ledger-link" to="/analytics"><span><BarChart2 size={20} /></span>Analytics</NavLink>
        </nav>
        {profile && <NavLink to="/settings" className="ledger-profile">
          <AnimatedAvatar name={profile.displayName} photoUrl={profile.photoUrl} />
          <strong>{profile.displayName}</strong>
        </NavLink>}
      </aside>
      <main className="main-content"><div className="radafiq-bg">{children}</div></main>
      <nav className="bottom-nav" aria-label="Mobile">{links}</nav>
    </div>
  );
}
