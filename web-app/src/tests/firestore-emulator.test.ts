import { deleteApp, initializeApp, FirebaseApp } from 'firebase/app';
import { connectAuthEmulator, getAuth, signInAnonymously } from 'firebase/auth';
import {
  collection, connectFirestoreEmulator, doc, getDocFromServer, getDocsFromServer, getFirestore, setDoc, terminate,
} from 'firebase/firestore';
import { afterAll, describe, expect, it, vi } from 'vitest';
import { backupFromJson, backupToJson } from '../utils/backup';

const apps: FirebaseApp[] = [];

async function localClient(name: string, authenticated: boolean) {
  const app = initializeApp({ apiKey: 'emulator-local-test', projectId: 'demo-radafiq' }, name);
  apps.push(app);
  const auth = getAuth(app);
  const db = getFirestore(app);
  connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
  connectFirestoreEmulator(db, '127.0.0.1', 8080);
  const uid = authenticated ? (await signInAnonymously(auth)).user.uid : '';
  return { db, uid };
}

describe.runIf(import.meta.env.VITE_RADAFIQ_TEST_EMULATORS === '1')('local Firestore boundaries', () => {
  afterAll(async () => {
    for (const app of apps) {
      await terminate(getFirestore(app));
      await deleteApp(app);
    }
  });

  it('limits ledger documents and nested history to the authenticated owner', async () => {
    const owner = await localClient('owner', true);
    const other = await localClient('other', true);
    const signedOut = await localClient('signed-out', false);
    const path = `users/${owner.uid}/transactions/sample/settlementHistory/payment`;

    await setDoc(doc(owner.db, path), { amount: 25 });
    expect((await getDocFromServer(doc(owner.db, path))).get('amount')).toBe(25);
    await expect(getDocFromServer(doc(signedOut.db, path))).rejects.toMatchObject({ code: 'permission-denied' });
    await expect(getDocFromServer(doc(other.db, path))).rejects.toMatchObject({ code: 'permission-denied' });
    await expect(setDoc(doc(other.db, path), { amount: 0 })).rejects.toMatchObject({ code: 'permission-denied' });
    await expect(setDoc(doc(owner.db, 'unscoped/sample'), {})).rejects.toMatchObject({ code: 'permission-denied' });
    expect((await getDocFromServer(doc(owner.db, path))).get('amount')).toBe(25);
  }, 20_000);

  it('merges backups without deleting unrelated ledger data, and exports their history', async () => {
    const { db, uid } = await localClient('restore-owner', true);
    vi.doMock('../firebase', () => ({ db }));
    const {
      restoreBackup, exportBackup, addPartialPayment, toggleTransactionSettled, permanentlyDeleteCustomer,
    } = await import('../services/firebaseRepository');
    const existing = doc(db, 'users', uid, 'customers', 'existing');
    const unrelated = doc(db, 'users', uid, 'customers', 'unrelated');
    await setDoc(existing, { name: 'Before', note: 'keep' });
    await setDoc(unrelated, { name: 'Unrelated' });

    const payload = backupFromJson(JSON.stringify({
      version: 1,
      customers: [{ id: 'existing', fields: { name: 'After' } }],
      accounts: [],
      transactions: [{ id: 'transaction', fields: { amount: 25 } }],
      payments: [],
      savings: [],
      transactionHistory: [{
        transactionId: 'transaction',
        settlements: [{ id: 'payment', fields: { amount: 25, timestamp: { __radafiq_timestamp: [1234, 2000] } } }],
        transfers: [],
      }],
    }));
    await restoreBackup(uid, payload);
    expect((await getDocFromServer(existing)).data()).toEqual({ name: 'After', note: 'keep' });
    expect((await getDocFromServer(unrelated)).get('name')).toBe('Unrelated');
    const restored = backupFromJson(backupToJson(await exportBackup(uid, {}, {})));
    expect(restored.transactionHistory?.[0].settlements[0].fields.amount).toBe(25);
    expect(restored.transactionHistory?.[0].settlements[0].fields.timestamp).toEqual(
      payload.transactionHistory?.[0].settlements[0].fields.timestamp,
    );

    const payable = doc(db, 'users', uid, 'transactions', 'payable');
    await setDoc(payable, { amount: 100 });
    const results = await Promise.allSettled([
      addPartialPayment(uid, payable.id, 60, '2026-12-11'),
      addPartialPayment(uid, payable.id, 60, '2026-12-11'),
    ]);
    expect(results.filter(result => result.status === 'fulfilled')).toHaveLength(1);
    expect((await getDocFromServer(payable)).get('partialPaidAmount')).toBe(60);
    await toggleTransactionSettled(uid, payable.id, true, '2026-12-11');
    await toggleTransactionSettled(uid, payable.id, true, '2026-12-11');
    await toggleTransactionSettled(uid, payable.id, false, '');
    const log = await getDocsFromServer(collection(db, 'users', uid, 'activityLog'));
    expect(log.size).toBe(3);
    expect(log.docs.find(d => d.get('action') === 'TRANSACTION_PARTIALLY_SETTLED')?.get('amountSettled')).toBe(60);
    expect(log.docs.find(d => d.get('action') === 'TRANSACTION_SETTLED')?.get('amountSettled')).toBe(40);
    const history = await getDocsFromServer(collection(payable, 'settlementHistory'));
    expect(history.docs.map(record => record.get('type')).sort()).toEqual(['partial', 'settled', 'unsettled']);

    const customers = collection(db, 'users', uid, 'customers');
    const transactions = collection(db, 'users', uid, 'transactions');
    const selected = doc(transactions, 'to-delete');
    const other = doc(transactions, 'to-keep');
    const legacy = doc(transactions, 'ambiguous');
    const selectedHistory = doc(selected, 'settlementHistory', 'sample');
    const selectedSavings = doc(db, 'users', uid, 'savings', 'sample');
    await Promise.all([
      setDoc(doc(customers, 'deleted'), { name: 'Same Name', isDeleted: true }),
      setDoc(doc(customers, 'retained'), { name: 'Same Name' }),
      setDoc(selected, { customerId: 'deleted', customerName: 'Same Name' }),
      setDoc(other, { customerId: 'retained', customerName: 'Same Name' }),
      setDoc(legacy, { customerName: 'Same Name' }),
      setDoc(selectedHistory, { amount: 25 }),
      setDoc(selectedSavings, { customerId: 'deleted', amount: 50 }),
    ]);
    await permanentlyDeleteCustomer(uid, 'deleted', 'Same Name');
    expect((await getDocFromServer(selected)).exists()).toBe(false);
    expect((await getDocFromServer(selectedHistory)).exists()).toBe(false);
    expect((await getDocFromServer(selectedSavings)).exists()).toBe(false);
    expect((await getDocFromServer(other)).exists()).toBe(true);
    expect((await getDocFromServer(legacy)).get('legacyUnassigned')).toBe(true);

    const repo = await import('../services/firebaseRepository');
    const source = await repo.addCustomer(uid, 'First');
    const destination = await repo.addCustomer(uid, 'Second');
    const data = { transactionName: 'Sample', amount: 2500, transactionDate: '2026-01-01',
      accountKind: 'credit_card' as const, accountId: 'card', accountName: 'Test card' };
    await repo.addTransaction(uid, { ...data, customerId: source, customerName: 'First' });
    await repo.renameCustomer(uid, source, 'First', 'Renamed');
    const row = (await getDocsFromServer(transactions)).docs.find(d => d.get('customerId') === source)!;
    expect(row.get('customerName')).toBe('Renamed');
    await repo.updateTransaction(uid, row.id, { ...data, amount: 2800 });
    await repo.transferTransaction(uid, row.id, destination, 'Second', source, 'Renamed');
    await repo.addPartialPayment(uid, row.id, 500, '2026-01-02');
    await repo.addPartialPayment(uid, row.id, 2300, '2026-01-03');
    expect((await getDocFromServer(row.ref)).get('isSettled')).toBe(true);
    const archive = backupFromJson(backupToJson(await repo.exportBackup(uid, {}, {})));
    const events = archive.activityLog!.map(item => item.fields);
    expect(events).toContainEqual(expect.objectContaining({
      action: 'TRANSACTION_SETTLED', amountSettled: 2300, transactionIds: [row.id],
    }));
    expect(events.find(e => e.action === 'TRANSACTION_EDITED')?.changes).toContainEqual({
      field: 'Amount', oldValue: '₹2,500.00', newValue: '₹2,800.00',
    });
    expect(events.find(e => e.action === 'TRANSACTION_TRANSFERRED')).toMatchObject({
      fromCustomerName: 'Renamed', toCustomerName: 'Second', amount: 2800, transactionIds: [row.id],
    });
    const copy = await localClient('backup-copy', true);
    await expect(repo.restoreBackup(copy.uid, archive)).rejects.toThrow();
    await repo.restoreBackup(uid, archive);
    expect((await getDocsFromServer(collection(db, 'users', uid, 'activityLog'))).size).toBe(events.length);
  }, 30_000);
});
