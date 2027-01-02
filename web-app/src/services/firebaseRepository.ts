import {
  collection,
  doc,
  addDoc,
  setDoc,
  deleteDoc,
  getDoc,
  getDocs,
  getDocsFromServer,
  getDocFromServer,
  onSnapshot,
  writeBatch,
  serverTimestamp,
  deleteField,
  query,
  where,
  orderBy,
  Unsubscribe,
  DocumentSnapshot,
  QuerySnapshot,
  DocumentReference,
  runTransaction,
  waitForPendingWrites,
} from 'firebase/firestore';
import { db } from '../firebase';
import { formatMoney, todayString } from '../utils/format';
import {
  AccountKind,
  CardSummary,
  CustomerSummary,
  CustomerTransaction,
  SavingsEntry,
  SettlementHistoryEntry,
  TransferHistoryEntry,
  FirestoreBackupPayload,
  BackupTransactionHistory,
  BackupRecord,
  accountKindFromStorage,
  isVisibleInTransactions,
  localToday,
  parseLocalDate,
} from '../types/models';

type SavingsType = 'deposit' | 'withdrawal';

// ── Path helpers ──────────────────────────────────────────────────────────────

function userRoot(uid: string) {
  return doc(db, 'users', uid);
}

function customersCol(uid: string) {
  return collection(db, 'users', uid, 'customers');
}

function transactionsCol(uid: string) {
  return collection(db, 'users', uid, 'transactions');
}

function accountsCol(uid: string) {
  return collection(db, 'users', uid, 'accounts');
}

function paymentsCol(uid: string) {
  return collection(db, 'users', uid, 'payments');
}

function savingsCol(uid: string) {
  return collection(db, 'users', uid, 'savings');
}

function settlementHistoryCol(uid: string, transactionId: string) {
  return collection(db, 'users', uid, 'transactions', transactionId, 'settlementHistory');
}

function transferHistoryCol(uid: string, transactionId: string) {
  return collection(db, 'users', uid, 'transactions', transactionId, 'transferHistory');
}

function profileDoc(uid: string) {
  return doc(db, 'users', uid, 'profile', 'main');
}

function securityDoc(uid: string) {
  return doc(db, 'users', uid, 'settings', 'security');
}

// ── Security settings ─────────────────────────────────────────────────────────

export async function saveSecurityToCloud(uid: string, data: {
  passcodeHash: string;
  passcodeSalt: string;
  lockEnabled: boolean;
  recoveryQuestion: string;
  recoveryAnswerHash: string;
}): Promise<void> {
  await setDoc(securityDoc(uid), {
    ...data,
    updatedAt: serverTimestamp(),
  });
}

export async function loadSecurityFromCloud(uid: string): Promise<{
  passcodeHash: string;
  passcodeSalt: string;
  lockEnabled: boolean;
  recoveryQuestion: string;
  recoveryAnswerHash: string;
} | null> {
  const snap = await getDocFromServer(securityDoc(uid));
  if (!snap.exists()) return null;
  const d = snap.data();
  if (typeof d.passcodeHash !== 'string' || typeof d.passcodeSalt !== 'string' ||
      (d.passcodeHash && (!/^[a-f0-9]{64}$/i.test(d.passcodeHash) || !/^[a-f0-9]{32}$/i.test(d.passcodeSalt)))) {
    throw new Error('Invalid app lock settings.');
  }
  return {
    passcodeHash: d.passcodeHash,
    passcodeSalt: d.passcodeSalt,
    lockEnabled: d.lockEnabled !== false,
    recoveryQuestion: typeof d.recoveryQuestion === 'string' ? d.recoveryQuestion : '',
    recoveryAnswerHash: typeof d.recoveryAnswerHash === 'string' ? d.recoveryAnswerHash : '',
  };
}

export async function clearSecurityFromCloud(uid: string): Promise<void> {
  await deleteDoc(securityDoc(uid));
}

// ── Data builders ─────────────────────────────────────────────────────────────

function buildAppData(
  customerDocs: DocumentSnapshot[],
  accountDocs: DocumentSnapshot[],
  transactionDocs: DocumentSnapshot[],
  paymentDocs: DocumentSnapshot[],
  savingsDocs: DocumentSnapshot[]
): { accounts: CardSummary[]; customers: CustomerSummary[]; deletedCustomers: CustomerSummary[] } {
  const today = localToday();
  const customersByName = new Map<string, string | null>();
  for (const customer of customerDocs) {
    const name = customer.get('name');
    if (typeof name !== 'string' || !name.trim()) continue;
    const key = name.trim().toLowerCase();
    customersByName.set(key, customersByName.has(key) ? null : customer.id);
  }

  // Build transactions map
  const allTransactions: CustomerTransaction[] = transactionDocs.map(d => {
    const data = d.data() ?? {};
    const legacyName = typeof data.customerName === 'string' ? data.customerName.trim().toLowerCase() : '';
    return {
      id: d.id,
      customerId: (data.customerId as string) ||
        (data.legacyUnassigned !== true ? customersByName.get(legacyName) : null) || '',
      name: (data.transactionName as string) ?? '',
      accountId: (data.accountId as string) ?? '',
      accountName: (data.accountName as string) ?? '',
      accountKind: accountKindFromStorage(data.accountType as string),
      amount: (data.amount as number) ?? 0,
      transactionDate: (data.transactionDate as string) ?? '',
      isSettled: (data.isSettled as boolean) ?? false,
      settledDate: (data.settledDate as string) ?? '',
      partialPaidAmount: (data.partialPaidAmount as number) ?? 0,
      dueDate: (data.dueDate as string) ?? '',
      personName: (data.personName as string) ?? '',
      splitGroupId: (data.splitGroupId as string) ?? '',
      emiGroupId: (data.emiGroupId as string) ?? '',
      emiIndex: (data.emiIndex as number) ?? 0,
      emiTotal: (data.emiTotal as number) ?? 0,
    };
  });

  // Build savings map
  const allSavings: SavingsEntry[] = savingsDocs.map(d => {
    const data = d.data() ?? {};
    return {
      id: d.id,
      customerId: (data.customerId as string) ?? '',
      customerName: (data.customerName as string) ?? '',
      amount: (data.amount as number) ?? 0,
      type: ((data.type as string) === 'withdrawal' ? 'withdrawal' : 'deposit') as SavingsType,
      note: (data.note as string) ?? '',
      date: (data.date as string) ?? '',
      bankAccountId: (data.bankAccountId as string) ?? '',
      bankAccountName: (data.bankAccountName as string) ?? '',
    };
  });

  // Build payments map
  const paymentsByAccount: Record<string, number> = {};
  paymentDocs.forEach(d => {
    const data = d.data() ?? {};
    const accountId = (data.accountId as string) ?? '';
    const amount = (data.amount as number) ?? 0;
    paymentsByAccount[accountId] = (paymentsByAccount[accountId] ?? 0) + amount;
  });

  // Build customer summaries
  const customerMap = new Map<string, CustomerSummary>();
  customerDocs.forEach(d => {
    const data = d.data() ?? {};
    const isDeleted = (data.isDeleted as boolean) ?? false;
    customerMap.set(d.id, {
      id: d.id,
      name: (data.name as string) ?? '',
      totalAmount: 0,
      creditDueAmount: (data.creditDueAmount as number) ?? 0,
      manualPaidAmount: 0,
      settledTransactionAmount: 0,
      partialPaidAmount: 0,
      balance: 0,
      transactions: [],
      isDeleted,
      savingsBalance: 0,
      savingsEntries: [],
    });
  });

  // Attach transactions to customers
  allTransactions.forEach(t => {
    const customer = customerMap.get(t.customerId);
    if (customer) {
      customer.transactions.push(t);
    }
  });

  // Attach savings to customers
  allSavings.forEach(s => {
    const customer = customerMap.get(s.customerId);
    if (customer) {
      customer.savingsEntries.push(s);
    }
  });

  // Compute customer balances
  customerMap.forEach(customer => {
    // Match Android's buildAppData: totalAmount/settledAmount use isFutureScheduledEmi
    // (effectiveDate = dueDate - 20 days); partialPaidAmount uses isVisibleInTransactions.
    const totalsTxns = customer.transactions.filter(t => {
      if (!t.emiGroupId) return true;
      const baseDate = t.dueDate ? parseLocalDate(t.dueDate) : parseLocalDate(t.transactionDate);
      if (isNaN(baseDate.getTime())) return true;
      const effectiveDate = new Date(baseDate.getTime() - 20 * 24 * 60 * 60 * 1000);
      return effectiveDate <= today;
    });

    let totalAmount = 0;
    let settledAmount = 0;

    totalsTxns.forEach(t => {
      totalAmount += t.amount;
      if (t.isSettled) {
        settledAmount += t.amount;
      }
    });

    customer.totalAmount = totalAmount;
    customer.settledTransactionAmount = settledAmount;

    const visibleTxns = customer.transactions.filter(t => isVisibleInTransactions(t, today));
    let partialAmount = 0;
    visibleTxns.filter(t => !t.isSettled).forEach(t => {
      partialAmount += t.partialPaidAmount;
    });
    customer.partialPaidAmount = partialAmount;
    customer.manualPaidAmount = customer.creditDueAmount; // raw stored value
    // creditDueAmount = total customer paid = manual + settled + partial (matches Android)
    const customerPaidAmount = customer.creditDueAmount + settledAmount + partialAmount;
    customer.creditDueAmount = customerPaidAmount;
    customer.balance = totalAmount - customerPaidAmount;

    // Savings balance
    const deposited = customer.savingsEntries
      .filter(s => s.type === 'deposit')
      .reduce((sum, s) => sum + s.amount, 0);
    const withdrawn = customer.savingsEntries
      .filter(s => s.type === 'withdrawal')
      .reduce((sum, s) => sum + s.amount, 0);
    customer.savingsBalance = deposited - withdrawn;
  });

  // Build account summaries
  const accountSummaryMap = new Map<string, CardSummary>();

  // Initialize from accounts collection
  accountDocs.forEach(d => {
    const data = d.data() ?? {};
    const kind = accountKindFromStorage((data.accountType ?? data.type) as string);
    accountSummaryMap.set(d.id, {
      id: d.id,
      name: (data.name as string) ?? '',
      accountKind: kind,
      bill: 0,
      pending: paymentsByAccount[d.id] ?? 0,
      payable: 0,
      dueAmount: (data.dueAmount as number) ?? 0,
      dueDate: (data.dueDate as string) ?? '',
      stored: true,
      remindersEnabled: (data.remindersEnabled as boolean) ?? false,
      reminderEmail: (data.reminderEmail as string) ?? '',
      reminderWhatsApp: (data.reminderWhatsApp as string) ?? '',
    });
  });

  // Aggregate transaction amounts per account
  allTransactions.forEach(t => {
    // Person transactions don't affect account totals — only bank/credit card do
    if (t.accountKind === 'person') return;

    if (t.emiGroupId) {
      // Match Android's isFutureScheduledEmi: effectiveDate = dueDate - 20 days
      const baseDate = t.dueDate ? parseLocalDate(t.dueDate) : parseLocalDate(t.transactionDate);
      if (isNaN(baseDate.getTime())) return;
      const effectiveDate = new Date(baseDate.getTime() - 20 * 24 * 60 * 60 * 1000);
      if (effectiveDate > today) return;
    }

    let summary = accountSummaryMap.get(t.accountId);
    if (!summary) {
      summary = {
        id: t.accountId,
        name: t.accountName,
        accountKind: t.accountKind,
        bill: 0,
        pending: paymentsByAccount[t.accountId] ?? 0,
        payable: 0,
        dueAmount: 0,
        dueDate: '',
        remindersEnabled: false,
        reminderEmail: '',
        reminderWhatsApp: '',
      };
      accountSummaryMap.set(t.accountId, summary);
    }
    summary.bill += t.amount;

    // Track customer payments (settled + partial) to compute payable correctly
    // matching Android's logic: payable = totalUsed - customerPaid
    if (t.isSettled) {
      summary.payable -= t.amount; // will be corrected after loop
    } else if (t.partialPaidAmount > 0) {
      summary.payable -= t.partialPaidAmount; // will be corrected after loop
    }
  });

  // Compute payable: bill - customerPaid (settled + partial), floored at 0
  // This matches Android: payable = totalUsed - customerPaid
  accountSummaryMap.forEach(summary => {
    // payable was used as a running customerPaid accumulator above (negative)
    // bill + payable(negative) = bill - customerPaid
    const customerPaid = -summary.payable;
    summary.payable = Math.max(0, summary.bill - customerPaid);
  });

  const customers = Array.from(customerMap.values()).filter(c => !c.isDeleted);
  const deletedCustomers = Array.from(customerMap.values()).filter(c => c.isDeleted);
  const accounts = Array.from(accountSummaryMap.values());

  return { accounts, customers, deletedCustomers };
}

// ── Listener ──────────────────────────────────────────────────────────────────

export function listenAllData(
  uid: string,
  onResult: (data: { accounts: CardSummary[]; customers: CustomerSummary[]; deletedCustomers: CustomerSummary[] }) => void,
  onError: () => void
): Unsubscribe[] {
  let latestCustomers: DocumentSnapshot[] = [];
  let latestAccounts: DocumentSnapshot[] = [];
  let latestTransactions: DocumentSnapshot[] = [];
  let latestPayments: DocumentSnapshot[] = [];
  let latestSavings: DocumentSnapshot[] = [];

  let customersReady = false;
  let accountsReady = false;
  let transactionsReady = false;
  let paymentsReady = false;
  let savingsReady = false;

  function notifyIfReady() {
    if (customersReady && accountsReady && transactionsReady && paymentsReady && savingsReady) {
      onResult(buildAppData(latestCustomers, latestAccounts, latestTransactions, latestPayments, latestSavings));
    }
  }

  const u1 = onSnapshot(customersCol(uid),
    snap => {
      latestCustomers = snap.docs;
      customersReady = true;
      notifyIfReady();
    },
    onError
  );

  const u2 = onSnapshot(accountsCol(uid),
    snap => {
      latestAccounts = snap.docs;
      accountsReady = true;
      notifyIfReady();
    },
    onError
  );

  const u3 = onSnapshot(transactionsCol(uid),
    snap => {
      latestTransactions = snap.docs;
      transactionsReady = true;
      notifyIfReady();
    },
    onError
  );

  const u4 = onSnapshot(paymentsCol(uid),
    snap => {
      latestPayments = snap.docs;
      paymentsReady = true;
      notifyIfReady();
    },
    onError
  );

  const u5 = onSnapshot(savingsCol(uid),
    snap => {
      latestSavings = snap.docs;
      savingsReady = true;
      notifyIfReady();
    },
    onError
  );

  return [u1, u2, u3, u4, u5];
}

export async function syncLedger(uid: string): Promise<void> {
  const collections = [customersCol(uid), accountsCol(uid), transactionsCol(uid), paymentsCol(uid), savingsCol(uid)];
  await Promise.all([waitForPendingWrites(db), ...collections.map(ref => getDocsFromServer(ref))]);
}

// ── Customer CRUD ─────────────────────────────────────────────────────────────

function activityCol(uid: string) {
  return collection(userRoot(uid), 'activityLog');
}

export function listenActivity(uid: string, receive: (records: BackupRecord[]) => void, failed: () => void) {
  return onSnapshot(query(activityCol(uid), orderBy('occurredAt', 'desc')), snap => {
    receive(snap.docs.map(row => ({ id: row.id, fields: row.data({ serverTimestamps: 'estimate' }) })));
  }, failed);
}

function activity(action: string, data: Record<string, unknown>, ids: string[] = []) {
  return {
    action, occurredAt: serverTimestamp(), customerId: data.customerId ?? '',
    customerName: data.customerName ?? '', transactionName: data.transactionName ?? data.name ?? '',
    transactionIds: ids, transactionCount: ids.length || 1, amount: data.amount ?? null,
    accountId: data.accountId ?? '', accountName: data.accountName ?? '', changes: [],
  };
}

export async function addCustomer(uid: string, name: string): Promise<string> {
  const ref = doc(customersCol(uid));
  const batch = writeBatch(db);
  batch.set(ref, { name, creditDueAmount: 0, isDeleted: false });
  batch.set(doc(activityCol(uid)), activity('CUSTOMER_ADDED', { customerId: ref.id, customerName: name }));
  await batch.commit();
  return ref.id;
}

export async function deleteCustomer(uid: string, customerId: string, customerName: string): Promise<void> {
  const batch = writeBatch(db);
  batch.update(doc(customersCol(uid), customerId), { isDeleted: true, deletedAt: serverTimestamp() });
  batch.set(doc(activityCol(uid)), activity('CUSTOMER_REMOVED', { customerId, customerName }));
  await batch.commit();
}

export async function renameCustomer(uid: string, customerId: string, previous: string, input: string) {
  const name = input.trim();
  if (!name || name === previous) return;
  const normalize = (value: string) => value.trim().toLowerCase();
  const [customers, entries, savings] = await Promise.all([
    getDocsFromServer(customersCol(uid)), getDocsFromServer(transactionsCol(uid)),
    getDocsFromServer(query(savingsCol(uid), where('customerId', '==', customerId))),
  ]);
  const others = customers.docs.filter(c => c.id !== customerId);
  if (others.some(c => normalize(c.get('name') || '') === normalize(name))) {
    throw new Error('Another customer already has this name.');
  }
  const unique = !others.some(c => normalize(c.get('name') || '') === normalize(previous));
  const related = entries.docs.filter(row => row.get('customerId') === customerId ||
    (!row.get('customerId') && !row.get('legacyUnassigned') &&
      [normalize(previous), normalize(name)].includes(normalize(row.get('customerName') || ''))));
  const refs = [...related, ...savings.docs];
  if (refs.length > 498) throw new Error('This ledger is too large to rename in a single update.');
  await runTransaction(db, async tx => {
    const customer = await tx.get(doc(customersCol(uid), customerId));
    if (customer.get('name') !== previous || customer.get('isDeleted')) throw new Error('The customer changed. Please retry.');
    const rows = await Promise.all(refs.map(r => tx.get(r.ref)));
    for (const row of rows) {
      if (!row.exists() || row.get('legacyUnassigned')) continue;
      const owner = row.get('customerId');
      if (owner && owner !== customerId) continue;
      if (!owner && (!unique || normalize(row.get('customerName') || '') !== normalize(previous))) {
        throw new Error('A legacy entry has an ambiguous customer name.');
      }
      tx.update(row.ref, { customerId, customerName: name });
    }
    tx.update(customer.ref, { name });
    tx.set(doc(activityCol(uid)), {
      ...activity('CUSTOMER_RENAMED', { customerId, customerName: name }),
      changes: [{ field: 'Name', oldValue: previous, newValue: name }],
    });
  });
}

export async function restoreCustomer(uid: string, customerId: string): Promise<void> {
  await setDoc(
    doc(customersCol(uid), customerId),
    { isDeleted: false, deletedAt: deleteField() },
    { merge: true }
  );
}

export async function permanentlyDeleteCustomer(uid: string, customerId: string, customerName: string): Promise<void> {
  const customer = doc(customersCol(uid), customerId);
  const owner = await getDocFromServer(customer);
  if (owner.get('isDeleted') !== true) throw new Error('This customer is no longer in the recycle bin.');
  const storedName = owner.get('name');
  const name = typeof storedName === 'string' ? storedName : customerName;
  const sameName = (await getDocsFromServer(customersCol(uid))).docs.filter(row => {
    const candidate = row.get('name');
    return typeof candidate === 'string' && candidate.trim().toLowerCase() === name.trim().toLowerCase();
  });
  const unique = sameName.length === 1 && sameName[0].id === customerId;
  const [explicit, savings, ...legacySnapshots] = await Promise.all([
    getDocsFromServer(query(transactionsCol(uid), where('customerId', '==', customerId))),
    getDocsFromServer(query(savingsCol(uid), where('customerId', '==', customerId))),
    ...[...new Set(sameName.map(row => row.get('name') as string))].map(candidate =>
      getDocsFromServer(query(transactionsCol(uid), where('customerName', '==', candidate)))),
  ]);
  const legacy = legacySnapshots.flatMap(snap => snap.docs)
    .filter(row => !row.get('customerId') && row.get('legacyUnassigned') !== true);
  const deletion = [...explicit.docs, ...(unique ? legacy : [])];
  if (!unique) {
    for (let offset = 0; offset < legacy.length; offset += 100) {
      await runTransaction(db, async transaction => {
        const parent = await transaction.get(customer);
        if (parent.get('isDeleted') !== true) throw new Error('This customer is no longer in the recycle bin.');
        const rows = await Promise.all(legacy.slice(offset, offset + 100).map(row => transaction.get(row.ref)));
        rows.filter(row => row.exists() && !row.get('customerId')).forEach(row => {
          transaction.update(row.ref, { legacyUnassigned: true });
        });
      });
    }
  }
  for (const row of deletion) {
    await deleteTransactionRecords(uid, row.id, customer, unique ? name : undefined);
  }
  for (let offset = 0; offset < savings.docs.length; offset += 400) {
    await runTransaction(db, async transaction => {
      const parent = await transaction.get(customer);
      if (parent.get('isDeleted') !== true) throw new Error('This customer is no longer in the recycle bin.');
      savings.docs.slice(offset, offset + 400).forEach(row => transaction.delete(row.ref));
    });
  }
  await runTransaction(db, async transaction => {
    const parent = await transaction.get(customer);
    if (parent.get('isDeleted') !== true) throw new Error('This customer is no longer in the recycle bin.');
    transaction.delete(customer);
    transaction.set(doc(activityCol(uid)), activity('CUSTOMER_DELETED', { customerId, customerName: name }));
  });
}

export async function updateCustomerDueAmount(uid: string, customerId: string, customerName: string, amount: number): Promise<void> {
  await setDoc(
    doc(customersCol(uid), customerId),
    { name: customerName, creditDueAmount: amount },
    { merge: true }
  );
}

// ── Transaction CRUD ──────────────────────────────────────────────────────────

export async function addTransaction(
  uid: string,
  params: {
    customerId: string;
    transactionName: string;
    accountId: string;
    accountName: string;
    accountKind: AccountKind;
    customerName: string;
    amount: number;
    transactionDate: string;
    personName?: string;
    splitGroupId?: string;
    dueDate?: string;
    emiGroupId?: string;
    emiIndex?: number;
    emiTotal?: number;
  }
): Promise<void> {
  const data: Record<string, unknown> = {
    customerId: params.customerId,
    transactionName: params.transactionName,
    accountId: params.accountId,
    accountName: params.accountName,
    accountType: params.accountKind,
    customerName: params.customerName,
    amount: params.amount,
    transactionDate: params.transactionDate,
    givenDate: params.transactionDate,
  };
  if (params.personName) data.personName = params.personName;
  if (params.splitGroupId) data.splitGroupId = params.splitGroupId;
  if (params.dueDate) data.dueDate = params.dueDate;
  if (params.emiGroupId) {
    data.emiGroupId = params.emiGroupId;
    data.emiIndex = params.emiIndex ?? 0;
    data.emiTotal = params.emiTotal ?? 0;
  }
  await addSplitTransactionsBatch(uid, [data]);
}

function recordTransactions(uid: string, batch: ReturnType<typeof writeBatch>, rows: Record<string, unknown>[]) {
  if (!rows.length) throw new Error('Add a transaction first.');
  const ids = rows.map(row => {
    const ref = doc(transactionsCol(uid));
    batch.set(ref, row);
    return ref.id;
  });
  const amount = rows.reduce((sum, row) => sum + Number(row.amount), 0);
  batch.set(doc(activityCol(uid)), activity('TRANSACTION_ADDED', { ...rows[0], amount }, ids));
}

export async function addSplitTransactionsBatch(uid: string, splits: Record<string, unknown>[]): Promise<void> {
  const batch = writeBatch(db);
  recordTransactions(uid, batch, splits);
  await batch.commit();
}

/**
 * Convert a single EMI installment into split entries.
 * Deletes the original transaction and creates new split docs that preserve
 * the emiGroupId/emiIndex/emiTotal so the installment still belongs to the EMI plan.
 */
export async function convertEmiInstallmentToSplit(
  uid: string,
  originalTransactionId: string,
  splits: Record<string, unknown>[]
): Promise<void> {
  const batch = writeBatch(db);
  // Delete the original single-account EMI installment
  batch.delete(doc(transactionsCol(uid), originalTransactionId));
  // Create the replacement split docs (each carries emiGroupId etc.)
  recordTransactions(uid, batch, splits);
  await batch.commit();
}

export async function addEmiTransactionsBatch(uid: string, instalments: Record<string, unknown>[]): Promise<void> {
  const batch = writeBatch(db);
  recordTransactions(uid, batch, instalments);
  await batch.commit();
}

export async function updateTransaction(
  uid: string,
  transactionId: string,
  params: {
    transactionName: string;
    accountId: string;
    accountName: string;
    accountKind: AccountKind;
    amount: number;
    transactionDate: string;
    personName?: string;
  }
): Promise<void> {
  const data: Record<string, unknown> = {
    transactionName: params.transactionName,
    accountId: params.accountId,
    accountName: params.accountName,
    accountType: params.accountKind,
    amount: params.amount,
    transactionDate: params.transactionDate,
    givenDate: params.transactionDate,
    dueDate: deleteField(),
    personName: params.personName || deleteField(),
  };
  await runTransaction(db, async tx => {
    const ref = doc(transactionsCol(uid), transactionId);
    const before = (await tx.get(ref)).data();
    if (!before) throw new Error('This transaction was deleted.');
    const fields = { transactionName: 'Description', amount: 'Amount', transactionDate: 'Date',
      accountName: 'Account', accountType: 'Type', personName: 'Person' };
    const changes = Object.entries(fields).flatMap(([key, field]) => {
      const display = (value: unknown) => key === 'amount' ? formatMoney(Number(value)) : String(value ?? '');
      const oldValue = display(before[key]);
      const newValue = display(key === 'personName' ? params.personName : data[key]);
      return oldValue === newValue ? [] : [{ field, oldValue, newValue }];
    });
    tx.update(ref, data);
    if (changes.length) tx.set(doc(activityCol(uid)), {
      ...activity('TRANSACTION_EDITED', { ...before, ...data }, [transactionId]), changes,
    });
  });
}

export async function deleteTransaction(uid: string, transactionId: string): Promise<void> {
  await deleteTransactionRecords(uid, transactionId);
}

async function deleteTransactionRecords(
  uid: string,
  transactionId: string,
  customer?: DocumentReference,
  uniqueLegacyName?: string,
): Promise<void> {
  const parent = doc(transactionsCol(uid), transactionId);
  const [settlements, transfers] = await Promise.all([
    getDocsFromServer(settlementHistoryCol(uid, transactionId)),
    getDocsFromServer(transferHistoryCol(uid, transactionId)),
  ]);
  const refs = [...settlements.docs, ...transfers.docs].map(row => row.ref);
  refs.push(parent);
  for (let offset = 0; offset < refs.length; offset += 400) {
    await runTransaction(db, async transaction => {
      if (customer) {
        const owner = await transaction.get(customer);
        if (owner.get('isDeleted') !== true) throw new Error('This customer is no longer in the recycle bin.');
        const row = await transaction.get(parent);
        const currentId = row.get('customerId');
        const legacyName = row.get('customerName');
        const legacyMatch = !currentId && typeof legacyName === 'string' &&
          legacyName.trim().toLowerCase() === uniqueLegacyName?.trim().toLowerCase() &&
          row.get('legacyUnassigned') !== true;
        if (row.exists() && currentId !== customer.id && !legacyMatch) {
          throw new Error('A transaction changed owners. Review the customer before retrying.');
        }
      }
      if (!customer && offset + 400 >= refs.length) {
        const row = (await transaction.get(parent)).data();
        if (row) transaction.set(doc(activityCol(uid)), activity('TRANSACTION_REMOVED', row, [transactionId]));
      }
      refs.slice(offset, offset + 400).forEach(ref => transaction.delete(ref));
    });
  }
}

export async function addPartialPayment(uid: string, transactionId: string, amount: number, date: string): Promise<void> {
  const paise = Math.round(amount * 100);
  if (!Number.isSafeInteger(paise) || paise <= 0) throw new Error('Enter a positive payment amount.');
  const ref = doc(transactionsCol(uid), transactionId);
  const historyRef = doc(settlementHistoryCol(uid, transactionId));
  await runTransaction(db, async transaction => {
    const current = (await transaction.get(ref)).data();
    if (!current || current.isSettled === true) throw new Error('This transaction is no longer unpaid.');
    const total = Math.round(Number(current.amount) * 100);
    const paid = Math.round(Number(current.partialPaidAmount ?? 0) * 100);
    if (!Number.isSafeInteger(total) || !Number.isSafeInteger(paid) || paid < 0 || paise > total - paid) {
      throw new Error('The payment exceeds the current balance or the balance is invalid.');
    }
    const accountWasStored = typeof current.accountId === 'string' && current.accountId.length > 0 &&
      !current.accountId.includes('/') && (await transaction.get(doc(accountsCol(uid), current.accountId))).exists();
    const fullyPaid = paid + paise === total;
    const next = fullyPaid ? paid / 100 : (paid + paise) / 100;
    transaction.update(ref, fullyPaid
      ? { isSettled: true, settledDate: date }
      : { partialPaidAmount: next, lastPartialPaymentDate: date });
    transaction.set(doc(activityCol(uid)), {
      ...activity(fullyPaid ? 'TRANSACTION_SETTLED' : 'TRANSACTION_PARTIALLY_SETTLED', current, [transactionId]),
      amountSettled: paise / 100, paymentDate: date, accountWasStored,
    });
    transaction.set(historyRef, {
      transactionId,
      customerId: typeof current.customerId === 'string' ? current.customerId : '',
      type: fullyPaid ? 'settled' : 'partial',
      amount: fullyPaid ? total / 100 : paise / 100,
      previousPartialPaid: paid / 100,
      newPartialPaid: next,
      previousIsSettled: false,
      newIsSettled: fullyPaid,
      date,
      timestamp: serverTimestamp(),
    });
  });
}

export async function toggleTransactionSettled(uid: string, transactionId: string, isSettled: boolean, settledDate: string): Promise<void> {
  const ref = doc(transactionsCol(uid), transactionId);
  const historyRef = doc(settlementHistoryCol(uid, transactionId));
  const date = settledDate || todayString();
  await runTransaction(db, async transaction => {
    const current = (await transaction.get(ref)).data();
    if (!current) throw new Error('This transaction was deleted.');
    const previousIsSettled = current.isSettled === true;
    if (previousIsSettled === isSettled) return;
    const accountWasStored = typeof current.accountId === 'string' && current.accountId.length > 0 &&
      !current.accountId.includes('/') && (await transaction.get(doc(accountsCol(uid), current.accountId))).exists();
    const previousPartialPaid = current.partialPaidAmount ?? 0;
    transaction.update(ref, {
      isSettled,
      settledDate: isSettled ? date : deleteField(),
    });
    transaction.set(doc(activityCol(uid)), {
      ...activity(isSettled ? 'TRANSACTION_SETTLED' : 'TRANSACTION_REOPENED', current, [transactionId]),
      amountSettled: isSettled ? Math.max(0, Math.round(((current.amount ?? 0) - previousPartialPaid) * 100)) / 100 : null,
      paymentDate: date, accountWasStored,
    });
    transaction.set(historyRef, {
      transactionId,
      customerId: typeof current.customerId === 'string' ? current.customerId : '',
      type: isSettled ? 'settled' : 'unsettled',
      amount: current.amount ?? 0,
      previousPartialPaid,
      newPartialPaid: previousPartialPaid,
      previousIsSettled,
      newIsSettled: isSettled,
      date,
      timestamp: serverTimestamp(),
    });
  });
}

/**
 * Transfer a transaction (and its split/EMI group siblings) from one customer to another.
 * Only updates customerId and customerName — preserves amount, date, account, settlement,
 * partial payments, and all other fields.
 */
export async function transferTransaction(
  uid: string,
  transactionId: string,
  newCustomerId: string,
  newCustomerName: string,
  oldCustomerId: string,
  oldCustomerName: string,
  splitGroupId?: string,
  emiGroupId?: string,
): Promise<void> {
  if (oldCustomerId === newCustomerId) throw new Error('Choose a different customer.');
  const refsToUpdate: Set<string> = new Set([transactionId]);

  // Run split and EMI queries in parallel
  const [splitSnap, emiSnap] = await Promise.all([
    splitGroupId
      ? getDocs(query(transactionsCol(uid), where('splitGroupId', '==', splitGroupId)))
      : Promise.resolve(null),
    emiGroupId
      ? getDocs(query(transactionsCol(uid), where('emiGroupId', '==', emiGroupId)))
      : Promise.resolve(null),
  ]);

  splitSnap?.forEach(d => refsToUpdate.add(d.id));
  emiSnap?.forEach(d => refsToUpdate.add(d.id));

  const ids = Array.from(refsToUpdate);
  if (ids.length > 249) throw new Error('This transfer is too large to record in one update.');
  await runTransaction(db, async tx => {
    const [source, destination, ...rows] = await Promise.all([
      tx.get(doc(customersCol(uid), oldCustomerId)), tx.get(doc(customersCol(uid), newCustomerId)),
      ...ids.map(id => tx.get(doc(transactionsCol(uid), id))),
    ]);
    if (!source.exists() || !destination.exists() || source.get('isDeleted') || destination.get('isDeleted') ||
        rows.some(row => !row.exists() || row.get('customerId') !== oldCustomerId)) {
      throw new Error('The transfer details changed. Refresh and try again.');
    }
    const history = {
      fromCustomerId: oldCustomerId, fromCustomerName: source.get('name') || oldCustomerName,
      toCustomerId: newCustomerId, toCustomerName: destination.get('name') || newCustomerName,
      transactionIds: ids,
    };
    const log = doc(activityCol(uid));
    for (const row of rows) {
      tx.update(row.ref, { customerId: newCustomerId, customerName: history.toCustomerName });
      tx.set(doc(transferHistoryCol(uid, row.id), log.id), { ...history, timestamp: serverTimestamp() });
    }
    tx.set(log, {
      ...activity('TRANSACTION_TRANSFERRED', rows[0].data()!, ids), ...history,
      customerId: newCustomerId, customerName: history.toCustomerName,
      amount: rows.reduce((sum, row) => sum + Number(row.get('amount')), 0),
    });
  });
}

export async function getTransferHistory(uid: string, transactionId: string): Promise<TransferHistoryEntry[]> {
  const snapshot = await getDocs(
    query(transferHistoryCol(uid, transactionId), orderBy('timestamp', 'asc'))
  );
  return snapshot.docs.map(d => {
    const data = d.data();
    const ts = data.timestamp as { toMillis?: () => number; seconds?: number; nanoseconds?: number } | null;
    return {
      id: d.id,
      fromCustomerId: (data.fromCustomerId as string) ?? '',
      fromCustomerName: (data.fromCustomerName as string) ?? '',
      toCustomerId: (data.toCustomerId as string) ?? '',
      toCustomerName: (data.toCustomerName as string) ?? '',
      transactionIds: (data.transactionIds as string[]) ?? [],
      timestamp: ts?.toMillis?.() ?? (ts?.seconds ?? 0) * 1000,
    };
  });
}

// ── Settlement History ─────────────────────────────────────────────────────────

export async function getSettlementHistory(uid: string, transactionId: string): Promise<SettlementHistoryEntry[]> {
  const snapshot = await getDocs(
    query(settlementHistoryCol(uid, transactionId), orderBy('timestamp', 'asc'))
  );
  return snapshot.docs.map(d => {
    const data = d.data();
    const ts = data.timestamp as { toMillis?: () => number; seconds?: number; nanoseconds?: number } | null;
    return {
      id: d.id,
      transactionId: (data.transactionId as string) ?? '',
      customerId: (data.customerId as string) ?? '',
      type: (data.type as 'settled' | 'partial' | 'unsettled') ?? 'settled',
      amount: (data.amount as number) ?? 0,
      previousPartialPaid: (data.previousPartialPaid as number) ?? 0,
      newPartialPaid: (data.newPartialPaid as number) ?? 0,
      previousIsSettled: (data.previousIsSettled as boolean) ?? false,
      newIsSettled: (data.newIsSettled as boolean) ?? false,
      date: (data.date as string) ?? '',
      timestamp: ts?.toMillis?.() ?? (ts?.seconds ?? 0) * 1000,
    };
  });
}

export async function getAllSettlementHistory(
  uid: string,
  transactions: { id: string; name: string }[]
): Promise<(SettlementHistoryEntry & { transactionName: string })[]> {
  const results = await Promise.all(
    transactions.map(t => getSettlementHistory(uid, t.id))
  );
  const entries: (SettlementHistoryEntry & { transactionName: string })[] = [];
  for (let i = 0; i < transactions.length; i++) {
    for (const h of results[i]) {
      entries.push({ ...h, transactionName: transactions[i].name });
    }
  }
  return entries.sort((a, b) => b.timestamp - a.timestamp);
}

// ── Account CRUD ──────────────────────────────────────────────────────────────

export async function updateCreditCardDue(
  uid: string,
  accountId: string,
  accountName: string,
  dueAmount: number,
  dueDate: string,
  remindersEnabled: boolean,
  reminderEmail: string,
  reminderWhatsApp: string
): Promise<void> {
  await setDoc(
    doc(accountsCol(uid), accountId),
    {
      name: accountName,
      accountType: 'credit_card',
      type: 'credit_card',
      dueAmount,
      dueDate,
      remindersEnabled,
      reminderEmail,
      reminderWhatsApp,
    },
    { merge: true }
  );
}

// ── Payment CRUD ──────────────────────────────────────────────────────────────

export async function addPayment(
  uid: string,
  accountId: string,
  accountName: string,
  accountKind: AccountKind,
  amount: number,
  date: string
): Promise<void> {
  await addDoc(paymentsCol(uid), {
    accountId,
    accountName,
    accountType: accountKind,
    amount,
    date,
  });
}

// ── Savings CRUD ──────────────────────────────────────────────────────────────

export async function addSavingsEntry(
  uid: string,
  customerId: string,
  customerName: string,
  amount: number,
  type: SavingsType,
  note: string,
  date: string,
  bankAccountId: string = '',
  bankAccountName: string = ''
): Promise<void> {
  await addDoc(savingsCol(uid), { customerId, customerName, amount, type, note, date, bankAccountId, bankAccountName });
}

export async function deleteSavingsEntry(uid: string, entryId: string): Promise<void> {
  await deleteDoc(doc(savingsCol(uid), entryId));
}

// ── Profile ───────────────────────────────────────────────────────────────────

export async function saveProfile(
  uid: string,
  displayName: string,
  businessName: string,
  email: string,
  photoUrl: string = ''
): Promise<void> {
  await setDoc(
    profileDoc(uid),
    {
      uid,
      displayName: displayName.trim(),
      businessName: businessName.trim(),
      email: email.trim(),
      photoUrl: photoUrl.trim(),
      isProfileComplete: true,
    },
    { merge: true }
  );
}

export function listenProfile(
  uid: string,
  onResult: (profile: {
    uid: string;
    displayName: string;
    businessName: string;
    email: string;
    photoUrl: string;
    isProfileComplete: boolean;
  } | null) => void,
  onError: () => void
): Unsubscribe {
  return onSnapshot(profileDoc(uid),
    snap => {
      if (!snap.exists()) {
        onResult(null);
        return;
      }
      const data = snap.data();
      onResult({
        uid,
        displayName: (data.displayName as string) ?? '',
        businessName: (data.businessName as string) ?? '',
        email: (data.email as string) ?? '',
        photoUrl: (data.photoUrl as string) ?? '',
        isProfileComplete: (data.isProfileComplete as boolean) ?? false,
      });
    },
    onError
  );
}

// ── Backup / Restore ──────────────────────────────────────────────────────────

export async function exportBackup(
  uid: string,
  profile: Record<string, unknown>,
  settings: Record<string, unknown>
): Promise<FirestoreBackupPayload> {
  const [customerSnap, accountSnap, txnSnap, paymentSnap, savingsSnap, profileSnap, logs] = await Promise.all([
    getDocsFromServer(customersCol(uid)),
    getDocsFromServer(accountsCol(uid)),
    getDocsFromServer(transactionsCol(uid)),
    getDocsFromServer(paymentsCol(uid)),
    getDocsFromServer(savingsCol(uid)),
    getDocFromServer(profileDoc(uid)),
    getDocsFromServer(activityCol(uid)),
  ]);

  const toRecords = (snap: QuerySnapshot): BackupRecord[] =>
    snap.docs.map(d => ({ id: d.id, fields: d.data() as Record<string, unknown> }));
  const transactions = toRecords(txnSnap);
  const transactionHistory: BackupTransactionHistory[] = [];
  for (let offset = 0; offset < transactions.length; offset += 12) {
    const chunk = await Promise.all(transactions.slice(offset, offset + 12).map(async ({ id }) => {
      const [settlements, transfers] = await Promise.all([
        getDocsFromServer(settlementHistoryCol(uid, id)),
        getDocsFromServer(transferHistoryCol(uid, id)),
      ]);
      return { transactionId: id, settlements: toRecords(settlements), transfers: toRecords(transfers) };
    }));
    transactionHistory.push(...chunk.filter(history => history.settlements.length || history.transfers.length));
  }

  return {
    version: 1,
    exportedAt: new Date().toISOString(),
    profile: backupProfileFields(profileSnap.data() ?? profile),
    settings,
    customers: toRecords(customerSnap),
    accounts: toRecords(accountSnap),
    transactions,
    payments: toRecords(paymentSnap),
    savings: toRecords(savingsSnap),
    activityLog: toRecords(logs),
    transactionHistory,
  };
}

function backupProfileFields(profile: Record<string, unknown>): Record<string, unknown> {
  const fields: Record<string, unknown> = {};
  for (const key of ['displayName', 'businessName', 'email', 'photoUrl']) {
    if (typeof profile[key] === 'string') fields[key] = profile[key];
  }
  if (typeof profile.isProfileComplete === 'boolean') fields.isProfileComplete = profile.isProfileComplete;
  return fields;
}

export async function restoreBackup(uid: string, payload: FirestoreBackupPayload): Promise<void> {
  const groups = [
    [customersCol(uid), payload.customers],
    [accountsCol(uid), payload.accounts],
    [transactionsCol(uid), payload.transactions],
    [paymentsCol(uid), payload.payments],
    [savingsCol(uid), payload.savings],
    [activityCol(uid), payload.activityLog ?? []],
    ...(payload.transactionHistory ?? []).flatMap(history => [
      [settlementHistoryCol(uid, history.transactionId), history.settlements],
      [transferHistoryCol(uid, history.transactionId), history.transfers],
    ] as const),
  ] as const;
  const writes = groups.flatMap(([collection, records]) => records.map(record => ({
    ref: doc(collection, record.id),
    fields: record.fields,
  })));
  const profile = backupProfileFields(payload.profile);
  if (Object.keys(profile).length) writes.push({ ref: profileDoc(uid), fields: { ...profile, uid } });
  type Change = {
    ref: DocumentReference;
    before: Record<string, unknown> | undefined;
    after: Record<string, unknown>;
  };
  const applied: Change[][] = [];
  const chunkSize = 400;
  try {
    for (let offset = 0; offset < writes.length; offset += chunkSize) {
      const chunk = writes.slice(offset, offset + chunkSize);
      const changes = await runTransaction(db, async transaction => {
        const previous = await Promise.all(chunk.map(write => transaction.get(write.ref)));
        return chunk.map(({ ref, fields }, index): Change => {
          const before = previous[index].data();
          const after = { ...before, ...fields };
          transaction.set(ref, after);
          return { ref, before, after };
        });
      });
      applied.push(changes);
    }
  } catch {
    let rollbackIncomplete = false;
    for (const chunk of applied.reverse()) {
      try {
        const restored = await runTransaction(db, async transaction => {
          const current = await Promise.all(chunk.map(change => transaction.get(change.ref)));
          const unchanged = chunk.filter((change, index) => equalLedgerValue(current[index].data(), change.after));
          for (const change of unchanged) {
            if (change.before) transaction.set(change.ref, change.before);
            else transaction.delete(change.ref);
          }
          return unchanged.length === chunk.length;
        });
        if (!restored) rollbackIncomplete = true;
      } catch {
        rollbackIncomplete = true;
      }
    }
    throw new Error(rollbackIncomplete
      ? 'Restore failed and some records could not be rolled back. Check your ledger before retrying.'
      : 'Restore failed. Any imported records were rolled back.');
  }
}

function equalLedgerValue(left: unknown, right: unknown): boolean {
  if (Object.is(left, right)) return true;
  if (!left || !right || typeof left !== 'object' || typeof right !== 'object') return false;
  if (left instanceof DocumentReference || right instanceof DocumentReference) {
    return left instanceof DocumentReference && right instanceof DocumentReference &&
      left.firestore === right.firestore && left.path === right.path;
  }
  if (Object.getPrototypeOf(left) !== Object.getPrototypeOf(right)) return false;
  const a = left as Record<string, unknown>;
  const b = right as Record<string, unknown>;
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length &&
    keys.every(key => Object.prototype.hasOwnProperty.call(b, key) && equalLedgerValue(a[key], b[key]));
}
