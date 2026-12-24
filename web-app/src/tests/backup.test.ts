import { describe, expect, it } from 'vitest';
import { Timestamp } from 'firebase/firestore';
import { backupFromJson, backupToJson, readJsonFile } from '../utils/backup';

const emptyBackup = {
  version: 1,
  exportedAt: '',
  profile: {},
  settings: {},
  customers: [],
  accounts: [],
  transactions: [],
  payments: [],
  savings: [],
};

describe('backup validation', () => {
  it('rejects unrelated JSON, unsupported versions and a missing collection', () => {
    for (const payload of [{}, { ...emptyBackup, version: 2 }, { ...emptyBackup, savings: null }]) {
      expect(() => backupFromJson(JSON.stringify(payload))).toThrow();
    }
  });

  it('rejects invalid document IDs, duplicate records and missing fields', () => {
    const badCollections = [
      [{ id: '.', fields: {} }],
      [{ id: 'nested/record', fields: {} }],
      [{ id: 'duplicate', fields: {} }, { id: 'duplicate', fields: {} }],
      [{ id: 'missing-fields' }],
    ];
    for (const customers of badCollections) {
      expect(() => backupFromJson(JSON.stringify({ ...emptyBackup, customers }))).toThrow();
    }
  });

  it('preserves transaction history and timestamps across the Android-compatible backup format', () => {
    const timestamp = new Timestamp(1234, 2000);
    const json = backupToJson({
      ...emptyBackup,
      transactions: [{ id: 'transaction', fields: {} }],
      transactionHistory: [{
        transactionId: 'transaction',
        settlements: [{ id: 'payment', fields: { timestamp } }],
        transfers: [],
      }],
    });
    expect(backupFromJson(json).transactionHistory?.[0]?.settlements[0].fields.timestamp).toEqual(timestamp);
    expect(() => backupFromJson(json.replace('"transactionId": "transaction"', '"transactionId": "unknown"'))).toThrow();
  });

  it('rejects an oversized file before reading its contents', async () => {
    await expect(readJsonFile({ size: 51 * 1024 * 1024 } as File)).rejects.toThrow('too large');
  });
});
