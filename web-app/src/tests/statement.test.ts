import { describe, expect, it } from 'vitest';
import { balanceText, statementRows } from '../utils/statementGenerator';
import { formatDate, todayString } from '../utils/format';
import { CustomerSummary, CustomerTransaction } from '../types/models';

const first: CustomerTransaction = {
  id: 'first', name: 'Books', customerId: 'demo', transactionDate: '2026-01-12',
  accountId: 'private-account', accountKind: 'credit_card', accountName: 'Private card',
  personName: '', amount: 7000, isSettled: false, partialPaidAmount: 0, settledDate: '',
  dueDate: '', splitGroupId: '', emiGroupId: '', emiIndex: 0, emiTotal: 0,
};

const customer: CustomerSummary = {
  id: 'demo', name: 'Demo Customer', totalAmount: 9000, creditDueAmount: 0, balance: 9000,
  isDeleted: false, partialPaidAmount: 0, manualPaidAmount: 0, settledTransactionAmount: 0,
  savingsBalance: 0, savingsEntries: [], transactions: [
    { ...first, id: 'second', name: 'Travel', amount: 2000, transactionDate: '2026-01-18' }, first,
  ],
};

describe('customer sharing', () => {
  it('includes only the reviewed name, current balance and local date', () => {
    expect(balanceText(customer)).toBe('Demo Customer\nBalance ₹9,000.00\n' + formatDate(todayString()));
  });

  it('groups transactions chronologically and shows the running balance once per row', () => {
    const rows = statementRows(customer);
    expect(rows.filter(row => row.title === 'All transactions')).toHaveLength(1);
    expect(rows.slice(-2).map(row => row.details?.[1])).toEqual(['Balance ₹7,000.00', 'Balance ₹9,000.00']);
    const partial = { ...first, partialPaidAmount: 500 };
    expect(statementRows({ ...customer, transactions: [partial] }).slice(-1)[0].details).toContain('Balance ₹6,500.00');
  });

  it('removes settlement destinations from shared descriptions, including older EMI and savings rows', () => {
    const rows = statementRows({ ...customer, transactions: [
      { ...first, name: 'PRIVATE CARD — EMI 1/2', emiGroupId: 'plan', emiTotal: 2, emiIndex: 1 },
      { ...first, id: 'person', name: 'Private recipient', personName: 'Private recipient' },
      { ...first, id: 'legacy', name: first.accountId },
    ], savingsEntries: [{
      id: 'savings', customerId: 'demo', customerName: customer.name, bankAccountId: 'bank',
      note: 'Private bank', bankAccountName: 'Private bank', amount: 200, type: 'deposit', date: '2026-01-01',
    }] });
    expect(JSON.stringify(rows)).not.toMatch(/private/i);
  });
});
