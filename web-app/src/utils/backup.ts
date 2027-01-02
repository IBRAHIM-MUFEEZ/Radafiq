import { FirestoreBackupPayload, BackupRecord } from '../types/models';
import { Timestamp } from 'firebase/firestore';

const MAX_BACKUP_BYTES = 50 * 1024 * 1024;
const encoder = new TextEncoder();

function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && Object.getPrototypeOf(value) === Object.prototype;
}

function readRecords(value: unknown): BackupRecord[] {
  if (!Array.isArray(value)) throw new Error('The backup is missing ledger records.');
  const ids = new Set<string>();
  return value.map(record => {
    if (!isObject(record) || typeof record.id !== 'string' || !record.id.trim() ||
        record.id.includes('/') || record.id === '.' || record.id === '..' ||
        /^__.*__$/.test(record.id) || encoder.encode(record.id).length > 1500 ||
        ids.has(record.id) || !isObject(record.fields)) {
      throw new Error('The backup contains a missing, invalid, or repeated ledger record.');
    }
    ids.add(record.id);
    return { id: record.id, fields: record.fields };
  });
}

export function backupToJson(payload: FirestoreBackupPayload): string {
  return JSON.stringify(payload, function (this: Record<string, unknown>, key, value) {
    const original = this[key];
    return original instanceof Timestamp
      ? { __radafiq_timestamp: [original.seconds, original.nanoseconds] }
      : value;
  }, 2);
}

export function backupFromJson(json: string): FirestoreBackupPayload {
  if (json.length > MAX_BACKUP_BYTES || encoder.encode(json).length > MAX_BACKUP_BYTES) {
    throw new Error('Backup file is too large to restore safely.');
  }
  const data: unknown = JSON.parse(json, (_key, value: unknown) => {
    if (!isObject(value) || !Object.prototype.hasOwnProperty.call(value, '__radafiq_timestamp') ||
        Object.keys(value).length !== 1) return value;
    const parts = value.__radafiq_timestamp;
    if (!Array.isArray(parts) || parts.length !== 2 || !parts.every(Number.isInteger)) {
      throw new Error('The backup contains an invalid timestamp.');
    }
    return new Timestamp(parts[0], parts[1]);
  });
  if (!isObject(data) || data.version !== 1) {
    throw new Error('This is not a supported Radafiq backup.');
  }
  const profile = data.profile ?? {};
  const settings = data.settings ?? {};
  if (!isObject(profile) || !isObject(settings)) {
    throw new Error('The backup contains invalid profile or settings data.');
  }
  const transactions = readRecords(data.transactions);
  const transactionIds = new Set(transactions.map(record => record.id));
  const seenHistory = new Set<string>();
  const history = data.transactionHistory ?? [];
  if (!Array.isArray(history)) throw new Error('The backup contains invalid transaction history.');
  const transactionHistory = history.map(entry => {
    if (!isObject(entry) || typeof entry.transactionId !== 'string' ||
        !transactionIds.has(entry.transactionId) || seenHistory.has(entry.transactionId)) {
      throw new Error('The backup contains invalid transaction history.');
    }
    seenHistory.add(entry.transactionId);
    return {
      transactionId: entry.transactionId,
      settlements: readRecords(entry.settlements),
      transfers: readRecords(entry.transfers),
    };
  });
  return {
    version: 1,
    exportedAt: typeof data.exportedAt === 'string' ? data.exportedAt : '',
    profile,
    settings,
    customers: readRecords(data.customers),
    accounts: readRecords(data.accounts),
    transactions,
    payments: readRecords(data.payments),
    savings: readRecords(data.savings),
    ...(data.activityLog === undefined ? {} : { activityLog: readRecords(data.activityLog) }),
    transactionHistory,
  };
}

export function downloadJsonFile(json: string, filename: string): void {
  const blob = new Blob([json], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  try {
    document.body.appendChild(a);
    a.click();
  } finally {
    document.body.removeChild(a);
    URL.revokeObjectURL(url); // BUG-09 fix: always revoke even if click throws
  }
}

export async function readJsonFile(file: File): Promise<string> {
  if (file.size > MAX_BACKUP_BYTES) throw new Error('Backup file is too large to restore safely.');
  return file.text();
}
