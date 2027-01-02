import React, { useState, useMemo, useRef } from 'react';
import ReactDOM from 'react-dom';
import { useLocation, useNavigate } from 'react-router-dom';
import { motion } from 'framer-motion';
import { Search, Plus, RefreshCw, Trash2, RotateCcw, Check, Users } from 'lucide-react';
import { useApp } from '../context/AppContext';
import { formatMoney } from '../utils/format';
import { CustomerSummary } from '../types/models';
import AnimatedAvatar from '../components/AnimatedAvatar';
import AnimatedMoney from '../components/AnimatedMoney';

const containerVariants = {
  hidden: { opacity: 0 },
  visible: {
    opacity: 1,
    transition: { staggerChildren: 0.06, delayChildren: 0.08 },
  },
};

const itemVariants = {
  hidden: { opacity: 0, y: 14 },
  visible: { opacity: 1, y: 0, transition: { duration: 0.35, ease: 'easeOut' as const } },
};

const CustomerRow = React.memo(function CustomerRow({ customer, onClick, index }: { customer: CustomerSummary; onClick: () => void; index: number }) {
  const txnCount = customer.transactions.length;
  return (
    <motion.div
      className="flow-card customer-card"
      style={{
        cursor: 'pointer',
        marginBottom: '0.75rem',
        position: 'relative',
        overflow: 'hidden',
      }}
      initial={{ opacity: 0, y: 14 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ delay: Math.min(index, 6) * 0.025, duration: 0.35, ease: 'easeOut' }}
      onClick={onClick}
      whileHover={{ scale: 1.008, y: -2, transition: { duration: 0.2 } }}
    >
      <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
        <AnimatedAvatar name={customer.name} size={44} />
        <div style={{ flex: 1, minWidth: 0 }}>
          <div className="truncate font-semibold" style={{ fontSize: '1rem' }}>{customer.name}</div>
          <div className="text-muted text-sm">
            <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
              {txnCount} transaction{txnCount !== 1 ? 's' : ''}

            </span>
          </div>
          {customer.savingsBalance > 0 && (
            <div style={{ color: 'var(--primary)', fontSize: '0.75rem', fontWeight: 600, marginTop: 2 }}>
              Savings <AnimatedMoney value={customer.savingsBalance} />
            </div>
          )}
        </div>
        <div style={{ textAlign: 'right', flexShrink: 0 }}>
          <div style={{ fontWeight: 700, fontSize: '1.05rem', color: customer.balance > 0 ? 'var(--warning)' : 'var(--primary)' }}>
            <AnimatedMoney value={customer.balance} />
          </div>
          <div className="text-muted text-xs">{customer.balance > 0 ? 'Due' : customer.balance < 0 ? 'Credit' : 'Settled'}</div>
        </div>
      </div>
    </motion.div>
  );
});

const DeletedCustomerRow = React.memo(function DeletedCustomerRow({ customer, onRestore, onDelete, index }: {
  customer: CustomerSummary;
  onRestore: () => void;
  onDelete: () => void;
  index: number;
}) {
  return (
    <motion.div
      className="flow-card hover-lift customer-card"
      style={{ '--card-accent': 'var(--red)', marginBottom: '0.75rem' } as React.CSSProperties}
      initial={{ opacity: 0, x: -12 }}
      animate={{ opacity: 1, x: 0 }}
      transition={{ delay: Math.min(index, 6) * 0.025, duration: 0.3, ease: 'easeOut' }}
      whileHover={{ y: -2 }}
    >
      <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
        <div className="avatar" style={{ background: 'color-mix(in srgb, var(--red) 15%, transparent)', color: 'var(--red)', transition: 'all 0.3s ease' }}>
          {customer.name.slice(0, 2).toUpperCase()}
        </div>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div className="truncate font-semibold">{customer.name}</div>
          <div className="text-muted text-sm">{customer.transactions.length} transaction(s)</div>
        </div>
        <div style={{ display: 'flex', gap: 8 }}>
          <button className="btn btn-sm btn-outline btn-ripple" onClick={onRestore} title="Restore">
            <RotateCcw size={14} />
          </button>
          <button className="btn btn-sm btn-danger btn-ripple" onClick={onDelete} title="Delete forever">
            <Trash2 size={14} />
          </button>
        </div>
      </div>
    </motion.div>
  );
});

export default function CustomersPage() {
  const { customers, deletedCustomers, addCustomer, restoreCustomer, permanentlyDeleteCustomer, syncStatus, triggerSync } = useApp();
  const navigate = useNavigate();
  const listRef = useRef<HTMLDivElement>(null);
  const [search, setSearch] = useState('');
  const [showRecycleBin, setShowRecycleBin] = useState(false);
  const location = useLocation();
  const [showAddModal, setShowAddModal] = useState(location.state?.add === true);
  React.useEffect(() => {
    if (location.state?.add) navigate('/customers', { replace: true, state: null });
  }, [location.state, navigate]);
  const [newName, setNewName] = useState('');
  const [adding, setAdding] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState<CustomerSummary | null>(null);
  const letterRefs = useRef<Record<string, HTMLDivElement | null>>({});

  const activeList = showRecycleBin ? deletedCustomers : customers;

  const sorted = useMemo(() =>
    [...activeList].sort((a, b) => a.name.localeCompare(b.name)),
    [activeList]
  );

  const filtered = useMemo(() =>
    search ? sorted.filter(c => c.name.toLowerCase().includes(search.toLowerCase())) : sorted,
    [sorted, search]
  );

  const letters = useMemo(() => {
    if (search) return [];
    const seen = new Set<string>();
    return filtered.map(c => {
      const l = c.name[0]?.toUpperCase() ?? '#';
      const bucket = /[A-Z]/.test(l) ? l : '#';
      if (!seen.has(bucket)) { seen.add(bucket); return bucket; }
      return null;
    }).filter(Boolean) as string[];
  }, [filtered, search]);

  const handleAdd = async () => {
    if (!newName.trim()) return;
    setAdding(true);
    try {
      const id = await addCustomer(newName);
      setShowAddModal(false);
      setNewName('');
      navigate(`/customers/${id}`);
    } finally {
      setAdding(false);
    }
  };

  const scrollToLetter = (letter: string) => {
    letterRefs.current[letter]?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };

  // Group by letter
  const grouped = useMemo(() => {
    if (search) return [{ letter: '', items: filtered }];
    const map = new Map<string, CustomerSummary[]>();
    filtered.forEach(c => {
      const l = c.name[0]?.toUpperCase() ?? '#';
      const bucket = /[A-Z]/.test(l) ? l : '#';
      if (!map.has(bucket)) map.set(bucket, []);
      map.get(bucket)!.push(c);
    });
    return Array.from(map.entries()).map(([letter, items]) => ({ letter, items }));
  }, [filtered, search]);

  return (
    <motion.div
      className="page-content"
      style={{ position: 'relative' }}
      variants={containerVariants}
      initial="hidden"
      animate="visible"
    >
      <h2>Customers</h2>
      <p className="text-muted">{customers.length} active {customers.length === 1 ? 'ledger' : 'ledgers'}</p>
      <div className="customer-toolbar">
        <button className="ledger-action" onClick={() => setShowAddModal(true)}>
          <Plus size={18} /> Add customer
        </button>
        <button className="btn btn-outline" aria-label="Refresh" onClick={triggerSync}>
          <RefreshCw size={19} className={syncStatus.state === 'SYNCING' ? 'rotating' : ''} />
        </button>
      </div>
      {syncStatus.message && <p role="status" className={syncStatus.state === 'ERROR' ? 'text-error' : 'text-muted'}>{syncStatus.message}</p>}
      <div className="customer-tabs">
        <button aria-pressed={!showRecycleBin} onClick={() => setShowRecycleBin(false)}>
          {!showRecycleBin && <Check size={16}/>} Active
        </button>
        <button aria-pressed={showRecycleBin} onClick={() => setShowRecycleBin(true)}>
          {showRecycleBin && <Check size={16}/>} Recycle bin
        </button>
      </div>
      {/* Search */}
      <motion.div style={{ position: 'relative', marginBottom: '1rem' }} variants={itemVariants}>
        <Search size={16} style={{ position: 'absolute', left: 14, top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)' }} />
        <input
          className="form-input"
          style={{ paddingLeft: 40 }}
          placeholder="Search customers..."
          value={search}
          onChange={e => setSearch(e.target.value)}
        />
      </motion.div>

      {/* List */}
      {filtered.length === 0 ? (
        <motion.div className="empty-state" variants={itemVariants}>
          <div className="empty-state-icon"><Users/></div>
          <h3>{search ? 'No matching customers' : showRecycleBin ? 'Recycle bin is empty' : 'No customers yet'}</h3>
          <p>{search ? 'Try another name.' : showRecycleBin ? 'Deleted customers will appear here.' : 'Tap + to add your first customer ledger.'}</p>
        </motion.div>
      ) : (
        <div ref={listRef}>
        {grouped.map(({ letter, items }) => (
          <div key={letter || 'all'}>
            {letter && (
              <motion.div
                ref={el => { letterRefs.current[letter] = el; }}
                style={{ fontSize: '0.75rem', fontWeight: 700, color: 'var(--primary)', padding: '4px 0 2px 4px' }}
                initial={{ opacity: 0 }}
                animate={{ opacity: 1 }}
                transition={{ duration: 0.3 }}
              >
                {letter}
              </motion.div>
            )}
            {items.map((customer, idx) => (
              showRecycleBin ? (
                <DeletedCustomerRow
                  key={customer.id}
                  customer={customer}
                  index={idx}
                  onRestore={() => restoreCustomer(customer.id)}
                  onDelete={() => setConfirmDelete(customer)}
                />
              ) : (
                <CustomerRow
                  key={customer.id}
                  customer={customer}
                  index={idx}
                  onClick={() => navigate(`/customers/${customer.id}`)}
                />
              )
            ))}
          </div>
        ))}
        </div>
      )}

      {/* Alphabet index — rendered into document.body via portal so it is truly
          fixed to the viewport and unaffected by the overflow-y:auto scroll
          container in main-content */}
      {!showRecycleBin && !search && letters.length > 0 && ReactDOM.createPortal(
        <div style={{
          position: 'fixed',
          right: 6,
          top: '50%',
          transform: 'translateY(-50%)',
          zIndex: 200,
          display: 'flex',
          flexDirection: 'column',
          gap: 1,
          pointerEvents: 'auto',
        }}>
          {letters.map(l => (
            <div
              key={l}
              onClick={() => scrollToLetter(l)}
              style={{
                fontSize: '0.625rem',
                fontWeight: 700,
                color: 'var(--text-muted)',
                cursor: 'pointer',
                padding: '1px 4px',
                borderRadius: 4,
                lineHeight: 1.4,
                userSelect: 'none',
              }}
              onMouseEnter={e => {
                (e.currentTarget as HTMLDivElement).style.background = 'var(--bg-soft)';
                (e.currentTarget as HTMLDivElement).style.color = 'var(--text)';
              }}
              onMouseLeave={e => {
                (e.currentTarget as HTMLDivElement).style.background = 'transparent';
                (e.currentTarget as HTMLDivElement).style.color = 'var(--text-muted)';
              }}
            >
              {l}
            </div>
          ))}
        </div>,
        document.querySelector('.app-layout') ?? document.body
      )}

      {/* Add modal */}
      {showAddModal && (
        <div className="modal-overlay" onClick={() => setShowAddModal(false)}>
          <div className="modal" onClick={e => e.stopPropagation()}>
            <h3 className="modal-title">Add Customer</h3>
            <p className="modal-subtitle">Enter the customer's name to create a new ledger.</p>
            <div className="form-group">
              <label className="form-label">Customer Name</label>
              <input
                className="form-input"
                value={newName}
                onChange={e => setNewName(e.target.value)}
                placeholder="Enter name"
                autoFocus
                onKeyDown={e => e.key === 'Enter' && handleAdd()}
              />
            </div>
            <div className="modal-actions">
              <button className="btn btn-outline" onClick={() => setShowAddModal(false)}>Cancel</button>
              <button className="btn btn-primary" onClick={handleAdd} disabled={!newName.trim() || adding}>
                {adding ? 'Adding...' : 'Add Customer'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Confirm delete */}
      {confirmDelete && (
        <div className="modal-overlay" onClick={() => setConfirmDelete(null)}>
          <div className="modal" onClick={e => e.stopPropagation()}>
            <h3 className="modal-title">Delete Forever?</h3>
            <p className="modal-subtitle">
              This will permanently delete <strong>{confirmDelete.name}</strong> and all their transactions. This cannot be undone.
            </p>
            <div className="modal-actions">
              <button className="btn btn-outline" onClick={() => setConfirmDelete(null)}>Cancel</button>
              <button
                className="btn btn-danger"
                onClick={async () => {
                  await permanentlyDeleteCustomer(confirmDelete.id, confirmDelete.name);
                  setConfirmDelete(null);
                }}
              >
                Delete Forever
              </button>
            </div>
          </div>
        </div>
      )}
    </motion.div>
  );
}
