import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowLeft, Download } from 'lucide-react';
import { useApp } from '../context/AppContext';
import { listenActivity } from '../services/firebaseRepository';
import { BackupRecord } from '../types/models';
import { formatDate, formatMoney } from '../utils/format';
import { downloadReport } from '../utils/statementGenerator';

function describe({ fields }: BackupRecord) {
  const text = (value: unknown) => typeof value === 'string' ? value : '';
  const action = text(fields.action).toLowerCase().replace(/_/g, ' ');
  const title = action.charAt(0).toUpperCase() + action.slice(1);
  const names = fields.fromCustomerName
    ? [text(fields.fromCustomerName), text(fields.toCustomerName)].join(' → ')
    : text(fields.customerName);
  const time = fields.editedAt ?? fields.occurredAt;
  const timestamp = time && typeof time === 'object' && 'seconds' in time && typeof time.seconds === 'number'
    ? new Date(time.seconds * 1000).toLocaleString('en-GB', {
        dateStyle: 'medium', timeStyle: 'medium', hour12: false,
      }) : 'Time unavailable';
  const changes = Array.isArray(fields.changes) ? fields.changes.flatMap(change =>
    change && typeof change.field === 'string'
      ? [change.field + ' · ' + text(change.oldValue) + ' → ' + text(change.newValue)] : []) : [];
  const amount = typeof fields.amountSettled === 'number' ? formatMoney(fields.amountSettled) + ' settled'
    : typeof fields.amount === 'number' ? formatMoney(fields.amount) : '';
  const details = [timestamp, names, [text(fields.transactionName), amount].filter(Boolean).join(' · '),
    formatDate(text(fields.paymentDate)), ...changes].filter(Boolean);
  return { title, details };
}

export default function ActivityPage() {
  const { user, customers, settings, cards } = useApp();
  const navigate = useNavigate();
  const [snapshot, setSnapshot] = useState<{ owner: string; entries: BackupRecord[] }>();
  const entries = snapshot && snapshot.owner === user?.uid ? snapshot.entries : [];
  const [status, setStatus] = useState('Loading activity…');
  const [notice, setNotice] = useState('');
  const uid = user?.uid;
  useEffect(() => {
    setSnapshot(undefined);
    setNotice('');
    if (!uid) return;
    return listenActivity(uid, records => {
      setSnapshot({ owner: uid, entries: records });
      setStatus(records.length ? '' : 'No activity yet.');
    }, () => {
      setSnapshot(undefined);
      setStatus('Unable to load activity. Please reopen the log.');
    });
  }, [uid]);

  function open({ fields }: BackupRecord) {
    const ids = Array.isArray(fields.transactionIds) && fields.transactionIds.length
      ? fields.transactionIds : [fields.transactionId].filter(Boolean);
    if (fields.accountWasStored && !cards.some(card => card.stored && card.id === fields.accountId)) {
      return setNotice('This account has been deleted.');
    }
    if (ids.length) {
      for (const id of ids) {
        const owner = customers.find(c => c.transactions.some(t => t.id === id));
        if (owner) return navigate('/customers/' + encodeURIComponent(owner.id) + '?entry=' + encodeURIComponent(id));
      }
      return setNotice(customers.some(c => c.id === fields.customerId)
        ? 'This transaction is no longer available.' : 'This customer account has been deleted.');
    }
    const owner = customers.find(c => c.id === fields.customerId);
    if (owner) return navigate('/customers/' + encodeURIComponent(owner.id));
    setNotice(fields.customerId || fields.action === 'CUSTOMER_DELETED'
      ? 'This customer account has been deleted.' : 'No linked transaction for this entry.');
  }

  return <div className="page-content">
    <Link className="btn btn-ghost" to="/settings"><ArrowLeft size={18}/>Settings</Link>
    <div className="ledger-heading">
      <h2>Activity log</h2>
      <button className="btn btn-outline" disabled={!entries.length}
        onClick={() => downloadReport([{ title: 'Activity log', heading: true }, ...entries.map(describe)],
          settings.themeMode === 'DARK', 'activity-log').catch(() => setNotice('PDF export failed. Please retry.'))}>
        <Download size={16}/>Export PDF
      </button>
    </div>
    {status && <p role="status">{status}</p>}
    {notice && <button className="btn btn-outline" role="alert" onClick={() => setNotice('')}>{notice} ×</button>}
    {entries.map(entry => {
      const { title, details } = describe(entry);
      return <button key={entry.id} className="activity-entry" onClick={() => open(entry)}>
        <strong>{title}</strong>
        <time>{details[0]}</time>
        {details.slice(1).map((item, index) => <span key={index}>{item}</span>)}
      </button>;
    })}
  </div>;
}
