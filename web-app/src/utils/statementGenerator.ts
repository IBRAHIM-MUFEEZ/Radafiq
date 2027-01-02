import { jsPDF } from 'jspdf';
import { CustomerSummary, CustomerTransaction, SettlementHistoryEntry, isVisibleInTransactions } from '../types/models';
import { formatDate, formatMoney, todayString } from './format';

export interface ReportRow {
  title: string;
  details?: string[];
  heading?: boolean;
}

export function balanceText(customer: CustomerSummary) {
  return [customer.name, 'Balance ' + formatMoney(customer.balance), formatDate(todayString())].join('\n');
}

function safeDescription(name: string, destinations: string[], fallback: string) {
  const folded = name.trim().toLowerCase();
  const privateName = destinations.some(label => label && (folded === label.trim().toLowerCase() ||
    folded.startsWith(label.trim().toLowerCase() + ' — emi')));
  return privateName || !folded ? fallback : name.trim();
}

function description(row: CustomerTransaction) {
  return safeDescription(row.name, [row.accountName, row.personName, row.accountId], row.emiGroupId ? 'Installment' : 'Transaction');
}

export function statementRows(customer: CustomerSummary, history: SettlementHistoryEntry[] = []) {
  const rows: ReportRow[] = [
    { title: customer.name, heading: true, details: ['Balance ' + formatMoney(customer.balance)] },
    { title: 'Used ' + formatMoney(customer.totalAmount), details: ['Paid ' + formatMoney(customer.creditDueAmount)] },
  ];
  const groups = new Map<string, CustomerTransaction[]>();
  const ordered = [...customer.transactions].sort((a, b) => a.transactionDate.localeCompare(b.transactionDate));
  const scheduled: CustomerTransaction[] = [];
  for (const txn of ordered) {
    if (!isVisibleInTransactions(txn)) {
      scheduled.push(txn);
      continue;
    }
    const key = txn.splitGroupId ? 'split:' + txn.splitGroupId : 'single:' + txn.id;
    const group = groups.get(key) ?? [];
    group.push(txn);
    groups.set(key, group);
  }
  let balance = -Math.round(customer.manualPaidAmount * 100);
  if (groups.size) rows.push({ title: 'All transactions', heading: true });
  for (const group of groups.values()) {
    const first = group[0];
    const amount = group.reduce((sum, t) => sum + Math.round(t.amount * 100), 0);
    const due = group.reduce((sum, t) => sum + (t.isSettled ? 0 : Math.max(0, Math.round((t.amount - t.partialPaidAmount) * 100))), 0);
    balance += due;
    const status = due === 0 ? 'Settled' : due < amount ? 'Partially paid' : 'Pending';
    rows.push({
      title: description(first) + '   ' + formatMoney(amount / 100),
      details: [formatDate(first.transactionDate) + ' · ' + status, 'Balance ' + formatMoney(balance / 100)],
    });
  }
  if (scheduled.length) rows.push({ title: 'Upcoming transactions', heading: true });
  for (const txn of scheduled) {
    rows.push({ title: description(txn) + '   ' + formatMoney(txn.amount), details: [formatDate(txn.transactionDate)] });
  }
  const installments = ordered.filter(t => t.emiGroupId);
  if (installments.length) rows.push({ title: 'EMI schedule', heading: true });
  for (const txn of installments) {
    const progress = txn.emiTotal ? ' · ' + txn.emiIndex + '/' + txn.emiTotal : '';
    rows.push({ title: description(txn) + progress, details: [
      formatDate(txn.dueDate || txn.transactionDate) + ' · ' + formatMoney(txn.amount) +
        (txn.isSettled ? ' · Settled' : ' · Pending'),
    ] });
  }
  if (history.length) rows.push({ title: 'Settlement history', heading: true });
  const index = new Map(ordered.map(txn => [txn.id, txn]));
  for (const entry of history) {
    const txn = index.get(entry.transactionId);
    const status = entry.type === 'partial' ? 'Partial payment' : entry.type === 'settled' ? 'Settled' : 'Reopened';
    const paid = entry.type === 'settled' ? Math.max(0, entry.amount - entry.previousPartialPaid) : entry.amount;
    rows.push({ title: (txn ? description(txn) : 'Transaction') + ' · ' + status,
      details: [formatDate(entry.date) + '   ' + formatMoney(paid)] });
  }
  if (customer.savingsEntries.length) rows.push({ title: 'Savings', heading: true });
  for (const item of customer.savingsEntries) {
    const label = safeDescription(item.note, [item.bankAccountName, item.bankAccountId], item.type);
    rows.push({ title: label + '   ' + formatMoney(item.amount), details: [formatDate(item.date) + ' · ' + item.type] });
  }
  return rows;
}

// Both formats use the same font and line wrapping, including non-Latin names and the rupee sign.
export async function* reportPages(rows: ReportRow[], dark: boolean, image: boolean) {
  await document.fonts.load('600 16px "Roboto Variable"');
  const width = image ? Math.min(2160, Math.max(1080, Math.round(screen.width * devicePixelRatio))) : 1440;
  const scale = width / (image ? 390 : 560);
  const height = image ? 930 : 792;
  const page = document.createElement('canvas');
  page.width = width;
  page.height = Math.ceil(height * scale);
  const ctx = page.getContext('2d')!;
  ctx.scale(scale, scale);
  const paper = dark ? '#000' : '#fff';
  const ink = dark ? '#fff' : '#151515';
  const muted = dark ? '#ccc' : '#505050';
  const usable = width / scale - 40;
  let y = 20;
  function clear() {
    ctx.fillStyle = paper;
    ctx.fillRect(0, 0, width / scale, height);
    y = 20;
  }
  function finish() {
    const result = document.createElement('canvas');
    result.width = width;
    result.height = image ? Math.min(page.height, Math.ceil((y + 8) * scale)) : page.height;
    result.getContext('2d')!.drawImage(page, 0, 0);
    return result;
  }
  clear();
  for (const row of rows) {
    const lines = [row.title, ...row.details ?? []].flatMap((value, index) => {
      const size = index ? 13 : row.heading ? 21 : 16;
      const font = (index ? '450 ' : '700 ') + size + 'px "Roboto Variable", system-ui';
      ctx.font = font;
      const parts: string[] = [];
      let line = '';
      for (const char of value) {
        if (line && ctx.measureText(line + char).width > usable) {
          parts.push(line);
          line = '';
        }
        line += char;
      }
      return [...parts, line].map(text => ({ font, text, size, color: index ? muted : ink }));
    });
    const needed = lines.reduce((sum, line) => sum + line.size + 6, 20);
    if (y > 20 && y + needed > height) {
      yield finish();
      clear();
    }
    for (const line of lines) {
      if (y + line.size + 14 > height) {
        yield finish();
        clear();
      }
      ctx.fillStyle = line.color;
      ctx.font = line.font;
      ctx.fillText(line.text, 20, y + line.size);
      y += line.size + 6;
    }
    ctx.fillStyle = dark ? '#333' : '#ddd';
    if (!row.heading) ctx.fillRect(20, y + 6, usable, 0.65);
    y += 18;
  }
  yield finish();
}

export async function downloadReport(rows: ReportRow[], dark: boolean, filename: string) {
  const pdf = new jsPDF({ unit: 'pt', format: 'a4', compress: true });
  let count = 0;
  for await (const canvas of reportPages(rows, dark, false)) {
    if (count++) pdf.addPage();
    const { pageSize } = pdf.internal;
    pdf.addImage(canvas, 'PNG', 0, 0, pageSize.getWidth(), pageSize.getHeight());
  }
  pdf.save(filename + '.pdf');
}
