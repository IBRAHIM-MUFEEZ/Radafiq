import React, { createContext, useContext, useEffect, useState, useCallback, useRef } from 'react';
import { onAuthStateChanged, signInWithPopup, signInWithRedirect, getRedirectResult, signOut as firebaseSignOut, User } from 'firebase/auth';
import { auth, googleProvider } from '../firebase';
import {
  CardSummary,
  CustomerSummary,
  SavingsEntry,
  SettlementHistoryEntry,
  TransferHistoryEntry,
  UserProfile,
  AppSettings,
  AppSecurityState,
  FirestoreBackupPayload,
  AccountKind,
  SplitEntry,
  defaultSelectedAccountIds,
} from '../types/models';
import * as repo from '../services/firebaseRepository';
import { currentTimestampLabel, todayString } from '../utils/format';
import { backupFromJson, backupToJson, downloadJsonFile, readJsonFile } from '../utils/backup';
import {
  loadSecurityStorage,
  saveSecurityStorage,
  clearSecurityStorage,
  clearSecurityStorageForOtherUser,
  hashPasscode,
  hashRecoveryAnswer,
  generateSalt,
  isPasscodeLockedOut,
  recordPasscodeFailure,
  clearPasscodeFailures,
  getPasskeyCredentialId,
  savePasskeyStorage,
  clearPasskeyStorage,
} from '../utils/security';
import {
  registerPasskey as webAuthnRegister,
  authenticatePasskey as webAuthnAuthenticate,
  isPlatformAuthenticatorAvailable,
} from '../utils/passkey';

// ── Settings storage ──────────────────────────────────────────────────────────

const SETTINGS_KEY = 'radafiq_settings';

function readThemeMode(value: unknown): AppSettings['themeMode'] | null {
  return value === 'LIGHT' || value === 'DARK' ? value : null;
}

function readAccountIds(value: unknown): Set<string> | null {
  if (!Array.isArray(value)) return null;
  const known = defaultSelectedAccountIds();
  const ids = new Set(value.filter((id): id is string => typeof id === 'string' && known.has(id)));
  return ids.size ? ids : null;
}

function loadSettings(): AppSettings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return { themeMode: 'DARK', selectedAccountIds: defaultSelectedAccountIds(), knownAccountIds: defaultSelectedAccountIds(), lastDriveBackupTime: null, lastDriveRestoreTime: null };
    const parsed = JSON.parse(raw);
    const saved = readAccountIds(parsed.selectedAccountIds) ?? defaultSelectedAccountIds();
    const savedKnown = readAccountIds(parsed.knownAccountIds);
    // Use savedKnown as baseline; for backward compat (no knownAccountIds), fall back to saved selections
    const baselineKnown = savedKnown ?? saved;
    // Only add accounts that are genuinely new (didn't exist when user last saved settings)
    const allDefaults = defaultSelectedAccountIds();
    const genuinelyNew = new Set([...allDefaults].filter(id => !baselineKnown.has(id)));
    const merged = new Set([...saved, ...genuinelyNew]);
    // Update knownAccountIds to current full set so future merges are correct
    return {
      themeMode: readThemeMode(parsed.themeMode) ?? 'DARK',
      selectedAccountIds: merged,
      knownAccountIds: allDefaults,
      lastDriveBackupTime: typeof parsed.lastDriveBackupTime === 'string' ? parsed.lastDriveBackupTime : null,
      lastDriveRestoreTime: typeof parsed.lastDriveRestoreTime === 'string' ? parsed.lastDriveRestoreTime : null,
    };
  } catch {
    return { themeMode: 'DARK', selectedAccountIds: defaultSelectedAccountIds(), knownAccountIds: defaultSelectedAccountIds(), lastDriveBackupTime: null, lastDriveRestoreTime: null };
  }
}

function saveSettings(settings: AppSettings): void {
  localStorage.setItem(SETTINGS_KEY, JSON.stringify({
    themeMode: settings.themeMode,
    selectedAccountIds: Array.from(settings.selectedAccountIds),
    knownAccountIds: Array.from(settings.knownAccountIds),
    lastDriveBackupTime: settings.lastDriveBackupTime,
    lastDriveRestoreTime: settings.lastDriveRestoreTime,
  }));
}

// ── Security helpers ──────────────────────────────────────────────────────────

function loadSecurityState(): AppSecurityState {
  const s = loadSecurityStorage();
  const hasPasscode = s.passcodeHash !== '';
  const hasRecoveryQuestion = s.recoveryQuestion !== '' && s.recoveryAnswerHash !== '';
  return {
    lockEnabled: s.lockEnabled && hasPasscode,
    hasPasscode,
    recoveryQuestion: s.recoveryQuestion,
    hasRecoveryQuestion,
    isUnlocked: !(s.lockEnabled && hasPasscode),
  };
}

// ── Context types ─────────────────────────────────────────────────────────────

interface AppContextValue {
  // Auth
  user: User | null;
  authLoading: boolean;
  signInWithGoogle: () => Promise<void>;
  signOut: () => Promise<void>;

  // Profile
  profile: UserProfile | null;
  profileLoading: boolean;
  saveProfile: (displayName: string, businessName: string, email: string, photoUrl?: string) => Promise<void>;

  // Data
  cards: CardSummary[];
  customers: CustomerSummary[];
  deletedCustomers: CustomerSummary[];
  dataLoading: boolean;
  sessionError: string | null;

  // Settings
  settings: AppSettings;
  setThemeMode: (mode: 'LIGHT' | 'DARK') => void;
  setAccountSelected: (id: string, selected: boolean) => void;

  // Security
  security: AppSecurityState;
  setPasscode: (passcode: string, recoveryQuestion: string, recoveryAnswer: string) => Promise<void>;
  updatePasscode: (current: string, newPasscode: string, recoveryQuestion: string, recoveryAnswer: string) => Promise<boolean>;
  clearPasscode: () => void;
  setLockEnabled: (enabled: boolean) => void;
  verifyPasscode: (passcode: string) => Promise<boolean>;
  resetPasscodeWithRecovery: (recoveryAnswer: string, newPasscode: string) => Promise<boolean>;
  unlock: () => void;
  lock: () => void;

  // Passkey (WebAuthn)
  hasPasskey: boolean;
  registerPasskey: () => Promise<void>;
  authenticateWithPasskey: () => Promise<boolean>;
  removePasskey: () => void;

  // Customer operations
  addCustomer: (name: string) => Promise<string>;
  deleteCustomer: (id: string, name: string) => Promise<void>;
  restoreCustomer: (id: string) => Promise<void>;
  permanentlyDeleteCustomer: (id: string, name: string) => Promise<void>;
  updateCustomerDueAmount: (id: string, name: string, amount: string) => Promise<void>;

  // Transaction operations
  addTransaction: (params: {
    customerId: string;
    transactionName: string;
    customerName: string;
    accountId: string;
    accountName: string;
    accountKind: AccountKind;
    amount: string;
    transactionDate: string;
    personName?: string;
  }) => Promise<void>;
  addEmiTransactions: (params: {
    customerId: string;
    transactionName: string;
    customerName: string;
    accountId: string;
    accountName: string;
    accountKind?: AccountKind;
    totalAmount: number;
    transactionDate: string;
    months: number;
    firstMonthOverride?: number;
    dateOverrides?: Record<number, string>;
  }) => Promise<void>;
  addSplitTransactions: (params: {
    customerId: string;
    customerName: string;
    transactionName: string;
    transactionDate: string;
    splits: SplitEntry[];
  }) => Promise<void>;
  convertEmiInstallmentToSplit: (params: {
    originalTransactionId: string;
    customerId: string;
    customerName: string;
    transactionName: string;
    transactionDate: string;
    emiGroupId: string;
    emiIndex: number;
    emiTotal: number;
    splits: SplitEntry[];
  }) => Promise<void>;
  updateTransaction: (params: {
    transactionId: string;
    transactionName: string;
    accountId: string;
    accountName: string;
    accountKind: AccountKind;
    amount: string;
    transactionDate: string;
    personName?: string;
  }) => Promise<void>;
  deleteTransaction: (id: string) => Promise<void>;
  transferTransaction: (
    transactionId: string,
    newCustomerId: string,
    newCustomerName: string,
    oldCustomerId: string,
    oldCustomerName: string,
    splitGroupId?: string,
    emiGroupId?: string,
  ) => Promise<void>;
  addPartialPayment: (transactionId: string, amount: string) => Promise<void>;
  toggleTransactionSettled: (transactionId: string, isSettled: boolean) => Promise<void>;

  // Account operations
  updateCreditCardDue: (params: {
    accountId: string;
    accountName: string;
    amount: string;
    dueDate: string;
    remindersEnabled: boolean;
    reminderEmail: string;
    reminderWhatsApp: string;
  }) => Promise<void>;

  // Payment operations
  addPayment: (accountId: string, accountName: string, accountKind: AccountKind, amount: string) => Promise<void>;

  // Savings operations
  addSavingsDeposit: (customerId: string, customerName: string, amount: string, note: string, bankAccountId?: string, bankAccountName?: string, date?: string) => Promise<void>;
  addSavingsWithdrawal: (customerId: string, customerName: string, amount: string, note: string, bankAccountId?: string, bankAccountName?: string, date?: string) => Promise<void>;
  deleteSavingsEntry: (entryId: string) => Promise<void>;

  // Settlement History
  settlementHistory: SettlementHistoryEntry[];
  settlementHistoryLoading: boolean;
  loadSettlementHistory: (transactionId: string) => Promise<void>;

  // Transfer History
  transferHistory: TransferHistoryEntry[];
  transferHistoryLoading: boolean;
  loadTransferHistory: (transactionId: string) => Promise<void>;

  // Backup / Restore
  exportBackupToFile: () => Promise<void>;
  importBackupFromFile: (file: File) => Promise<void>;
  backupStatusMessage: string;
  backupInProgress: boolean;

  // Sync status
  syncStatus: { state: 'IDLE' | 'SYNCING' | 'SUCCESS' | 'ERROR'; message: string };
  triggerSync: () => void;
}

const AppContext = createContext<AppContextValue | null>(null);

export function useApp(): AppContextValue {
  const ctx = useContext(AppContext);
  if (!ctx) throw new Error('useApp must be used within AppProvider');
  return ctx;
}

// ── Provider ──────────────────────────────────────────────────────────────────

export function AppProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [profileLoading, setProfileLoading] = useState(true);
  const [cards, setCards] = useState<CardSummary[]>([]);
  const [customers, setCustomers] = useState<CustomerSummary[]>([]);
  const [deletedCustomers, setDeletedCustomers] = useState<CustomerSummary[]>([]);
  const [dataLoading, setDataLoading] = useState(true);
  const [sessionError, setSessionError] = useState<string | null>(null);
  const [settings, setSettingsState] = useState<AppSettings>(loadSettings);
  const [security, setSecurityState] = useState<AppSecurityState>(loadSecurityState);
  const [hasPasskey, setHasPasskey] = useState(false);
  const [backupStatusMessage, setBackupStatusMessage] = useState('');
  const [backupInProgress, setBackupInProgress] = useState(false);
  const [syncStatus, setSyncStatus] = useState<{ state: 'IDLE' | 'SYNCING' | 'SUCCESS' | 'ERROR'; message: string }>({ state: 'IDLE', message: '' });
  const [settlementHistory, setSettlementHistory] = useState<SettlementHistoryEntry[]>([]);
  const [settlementHistoryLoading, setSettlementHistoryLoading] = useState(false);
  const [transferHistory, setTransferHistory] = useState<TransferHistoryEntry[]>([]);
  const [transferHistoryLoading, setTransferHistoryLoading] = useState(false);

  const sessionGenerationRef = useRef(0);
  const syncResetTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  // ── Auth listener ─────────────────────────────────────────────────────────

  useEffect(() => {
    // Handle redirect result on page load (from signInWithRedirect)
    getRedirectResult(auth).then((result) => {
      if (result?.user) {
        // User signed in via redirect — auth state listener will handle the rest
      }
    }).catch((e: unknown) => {
      const err = e as { code?: string };
      if (err.code && err.code !== 'auth/no-auth-event') {
        console.error('Redirect sign-in error:', err.code);
      }
    });

    let unsubscribeSession = () => {};
    const unsub = onAuthStateChanged(auth, firebaseUser => {
      const generation = ++sessionGenerationRef.current;
      unsubscribeSession();
      if (syncResetTimerRef.current) clearTimeout(syncResetTimerRef.current);
      setUser(firebaseUser);
      setAuthLoading(!!firebaseUser);
      setProfileLoading(!!firebaseUser);
      setDataLoading(!!firebaseUser);
      setSessionError(null);
      setProfile(null);
      setCards([]);
      setCustomers([]);
      setDeletedCustomers([]);
      setSettlementHistory([]);
      setSettlementHistoryLoading(false);
      setTransferHistory([]);
      setTransferHistoryLoading(false);
      setBackupStatusMessage('');
      setBackupInProgress(false);
      setSyncStatus({ state: 'IDLE', message: '' });
      setHasPasskey(false);

      if (!firebaseUser) {
        clearSecurityStorage();
        setSecurityState(loadSecurityState());
        return;
      }

      const uid = firebaseUser.uid;
      const isActive = () => sessionGenerationRef.current === generation && auth.currentUser?.uid === uid;
      clearSecurityStorageForOtherUser(uid);
      setSecurityState(loadSecurityState());

      const stopProfile = repo.listenProfile(uid, profile => {
        if (!isActive()) return;
        setProfile(profile);
        setProfileLoading(false);
      }, () => {
        if (isActive()) setSessionError('Could not load your profile.');
      });

      const stopLedger = repo.listenAllData(uid, data => {
        if (!isActive()) return;
        setCards(data.accounts);
        setCustomers(data.customers);
        setDeletedCustomers(data.deletedCustomers);
        setDataLoading(false);
      }, () => {
        if (isActive()) setSessionError('Could not load your ledger.');
      });
      unsubscribeSession = () => {
        stopProfile();
        stopLedger.forEach(stop => stop());
      };

      repo.loadSecurityFromCloud(uid).then(cloudData => {
        if (!isActive()) return;
        const localData = loadSecurityStorage();
        if (cloudData?.passcodeHash && !localData.passcodeHash) {
          saveSecurityStorage({ ...cloudData, ownerUid: uid });
        } else if (!cloudData?.passcodeHash && localData.passcodeHash) {
          const { passcodeHash, passcodeSalt, lockEnabled, recoveryQuestion, recoveryAnswerHash } = localData;
          void repo.saveSecurityToCloud(uid, {
            passcodeHash, passcodeSalt, lockEnabled, recoveryQuestion, recoveryAnswerHash,
          }).catch(() => console.warn('Could not sync app lock settings.'));
        }
      }).catch(() => {
        if (isActive() && !loadSecurityStorage().passcodeHash) {
          setSessionError('Could not verify your app lock settings.');
        }
      }).finally(() => {
        if (!isActive()) return;
        setSecurityState(loadSecurityState());
        setHasPasskey(!!getPasskeyCredentialId(uid));
        setAuthLoading(false);
      });
    });

    return () => {
      sessionGenerationRef.current++;
      unsubscribeSession();
      if (syncResetTimerRef.current) clearTimeout(syncResetTimerRef.current);
      unsub();
    };
  }, []);

  // ── Settings helpers ──────────────────────────────────────────────────────

  const updateSettings = useCallback((updater: (prev: AppSettings) => AppSettings) => {
    setSettingsState(prev => {
      const next = updater(prev);
      saveSettings(next);
      return next;
    });
  }, []);

  const setThemeMode = useCallback((mode: 'LIGHT' | 'DARK') => {
    updateSettings(s => ({ ...s, themeMode: mode }));
  }, [updateSettings]);

  const setAccountSelected = useCallback((id: string, selected: boolean) => {
    updateSettings(s => {
      const ids = new Set(s.selectedAccountIds);
      if (selected) ids.add(id);
      else if (ids.size > 1) ids.delete(id);
      return { ...s, selectedAccountIds: ids };
    });
  }, [updateSettings]);

  // ── Security helpers ──────────────────────────────────────────────────────

  const refreshSecurity = useCallback(() => {
    setSecurityState(loadSecurityState());
  }, []);

  const setPasscode = useCallback(async (passcode: string, recoveryQuestion: string, recoveryAnswer: string) => {
    if (!user || !/^\d{6}$/.test(passcode.trim())) return;
    const generation = sessionGenerationRef.current;
    const salt = generateSalt();
    const hash = await hashPasscode(passcode.trim(), salt);
    const answerHash = await hashRecoveryAnswer(recoveryAnswer, salt);
    if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid) return;
    const secData = {
      passcodeHash: hash,
      passcodeSalt: salt,
      lockEnabled: true,
      recoveryQuestion: recoveryQuestion.trim(),
      recoveryAnswerHash: answerHash,
      ownerUid: user.uid,
      failedAttempts: 0,
      lockoutUntil: 0,
    };
    saveSecurityStorage(secData);
    refreshSecurity();
    if (user?.uid) {
      repo.saveSecurityToCloud(user.uid, {
        passcodeHash: secData.passcodeHash,
        passcodeSalt: secData.passcodeSalt,
        lockEnabled: secData.lockEnabled,
        recoveryQuestion: secData.recoveryQuestion,
        recoveryAnswerHash: secData.recoveryAnswerHash,
      }).catch(console.error);
    }
  }, [refreshSecurity, user]);

  const updatePasscode = useCallback(async (current: string, newPasscode: string, recoveryQuestion: string, recoveryAnswer: string): Promise<boolean> => {
    if (!user || !/^\d{6}$/.test(newPasscode.trim()) || isPasscodeLockedOut()) return false;
    const generation = sessionGenerationRef.current;
    const s = loadSecurityStorage();
    const currentHash = await hashPasscode(current.trim(), s.passcodeSalt);
    if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid ||
        loadSecurityStorage().passcodeHash !== s.passcodeHash) return false;
    if (currentHash !== s.passcodeHash) {
      recordPasscodeFailure();
      return false;
    }
    const salt = generateSalt();
    const newHash = await hashPasscode(newPasscode.trim(), salt);
    const answerHash = await hashRecoveryAnswer(recoveryAnswer, salt);
    if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid ||
        loadSecurityStorage().passcodeHash !== s.passcodeHash) return false;
    const secData = {
      passcodeHash: newHash,
      passcodeSalt: salt,
      lockEnabled: s.lockEnabled,
      recoveryQuestion: recoveryQuestion.trim(),
      recoveryAnswerHash: answerHash,
      ownerUid: user.uid,
      failedAttempts: 0,
      lockoutUntil: 0,
    };
    saveSecurityStorage(secData);
    refreshSecurity();
    if (user?.uid) {
      repo.saveSecurityToCloud(user.uid, {
        passcodeHash: secData.passcodeHash,
        passcodeSalt: secData.passcodeSalt,
        lockEnabled: secData.lockEnabled,
        recoveryQuestion: secData.recoveryQuestion,
        recoveryAnswerHash: secData.recoveryAnswerHash,
      }).catch(console.error);
    }
    return true;
  }, [refreshSecurity, user]);

  const clearPasscode = useCallback(() => {
    clearSecurityStorage();
    refreshSecurity();
    if (user?.uid) {
      repo.clearSecurityFromCloud(user.uid).catch(console.error);
    }
  }, [refreshSecurity, user]);

  const setLockEnabled = useCallback((enabled: boolean) => {
    saveSecurityStorage({ lockEnabled: enabled });
    refreshSecurity();
    if (user?.uid) {
      const s = loadSecurityStorage();
      repo.saveSecurityToCloud(user.uid, {
        passcodeHash: s.passcodeHash,
        passcodeSalt: s.passcodeSalt,
        lockEnabled: enabled,
        recoveryQuestion: s.recoveryQuestion,
        recoveryAnswerHash: s.recoveryAnswerHash,
      }).catch(console.error);
    }
  }, [refreshSecurity, user]);

  const verifyPasscode = useCallback(async (passcode: string): Promise<boolean> => {
    if (!user || isPasscodeLockedOut()) return false;
    const generation = sessionGenerationRef.current;
    const s = loadSecurityStorage();
    const hash = await hashPasscode(passcode.trim(), s.passcodeSalt);
    if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid ||
        loadSecurityStorage().passcodeHash !== s.passcodeHash || isPasscodeLockedOut()) return false;
    const matches = hash === s.passcodeHash;
    if (matches) {
      clearPasscodeFailures();
      setSecurityState(prev => ({ ...prev, isUnlocked: true }));
    } else {
      recordPasscodeFailure();
    }
    return matches;
  }, [user]);

  const resetPasscodeWithRecovery = useCallback(async (recoveryAnswer: string, newPasscode: string): Promise<boolean> => {
    if (!user || !/^\d{6}$/.test(newPasscode.trim()) || isPasscodeLockedOut()) return false;
    const generation = sessionGenerationRef.current;
    const s = loadSecurityStorage();
    const answerHash = await hashRecoveryAnswer(recoveryAnswer, s.passcodeSalt);
    if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid ||
        loadSecurityStorage().passcodeHash !== s.passcodeHash || isPasscodeLockedOut()) return false;
    if (answerHash !== s.recoveryAnswerHash) {
      recordPasscodeFailure();
      return false;
    }
    const salt = generateSalt();
    const newHash = await hashPasscode(newPasscode.trim(), salt);
    const recoveryAnswerHash = await hashRecoveryAnswer(recoveryAnswer, salt);
    if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid ||
        loadSecurityStorage().passcodeHash !== s.passcodeHash) return false;
    saveSecurityStorage({
      passcodeHash: newHash, passcodeSalt: salt, recoveryAnswerHash,
      lockEnabled: true, failedAttempts: 0, lockoutUntil: 0,
    });
    setSecurityState(prev => ({ ...prev, isUnlocked: true }));
    if (user?.uid) {
      const full = loadSecurityStorage();
      repo.saveSecurityToCloud(user.uid, {
        passcodeHash: full.passcodeHash,
        passcodeSalt: full.passcodeSalt,
        lockEnabled: full.lockEnabled,
        recoveryQuestion: full.recoveryQuestion,
        recoveryAnswerHash: full.recoveryAnswerHash,
      }).catch(console.error);
    }
    return true;
  }, [user]);

  const unlock = useCallback(() => {
    setSecurityState(prev => ({ ...prev, isUnlocked: true }));
  }, []);

  const lock = useCallback(() => {
    setSecurityState(prev => {
      if (prev.lockEnabled && prev.hasPasscode) return { ...prev, isUnlocked: false };
      return prev;
    });
  }, []);

  // ── Passkey (WebAuthn) helpers ────────────────────────────────────────────

  const registerPasskey = useCallback(async () => {
    if (!user) throw new Error('Must be signed in to register a passkey.');
    const generation = sessionGenerationRef.current;
    const displayName = profile?.displayName || user.email || user.uid;
    const { credentialId } = await webAuthnRegister(user.uid, displayName);
    if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid) return;
    savePasskeyStorage(credentialId, user.uid);
    setHasPasskey(true);
  }, [user, profile]);

  const authenticateWithPasskey = useCallback(async (): Promise<boolean> => {
    if (!user) return false;
    const generation = sessionGenerationRef.current;
    const credentialId = getPasskeyCredentialId(user.uid);
    if (!credentialId) return false;
    try {
      const ok = await webAuthnAuthenticate(credentialId);
      if (generation !== sessionGenerationRef.current || auth.currentUser?.uid !== user.uid ||
          getPasskeyCredentialId(user.uid) !== credentialId) return false;
      if (ok) setSecurityState(prev => ({ ...prev, isUnlocked: true }));
      return ok;
    } catch {
      return false;
    }
  }, [user]);

  const removePasskey = useCallback(() => {
    clearPasskeyStorage();
    setHasPasskey(false);
  }, []);

  useEffect(() => {
    // ── Lock-on-idle strategy ─────────────────────────────────────────────
    // We want to lock when the PC is locked/slept/shut down, but NOT when the
    // user simply switches tabs or alt-tabs to another window.
    //
    // Approach:
    //   • On `visibilitychange → hidden`: record the timestamp but do NOT lock yet.
    //   • On `visibilitychange → visible`: if the page was hidden for longer than
    //     LOCK_AFTER_MS (5 minutes), lock. Short absences (tab switch, alt-tab)
    //     are ignored.
    //   • On `pagehide` with persisted=false: the page is being fully unloaded
    //     (close tab, navigate away, PC shutdown). Lock immediately so the next
    //     load starts locked.
    //   • `blur` is removed — it fires on every alt-tab and is too aggressive.
    //
    // PC lock/sleep causes the browser to hide the page for a long time, so
    // when the user unlocks the PC and returns to the tab, LOCK_AFTER_MS will
    // have elapsed and the app locks correctly.

    const LOCK_AFTER_MS = 5 * 60 * 1000; // 5 minutes
    const HIDDEN_TS_KEY = 'radafiq_hidden_at';

    const lockIfProtected = () => {
      setSecurityState(prev => {
        if (prev.lockEnabled && prev.hasPasscode) return { ...prev, isUnlocked: false };
        return prev;
      });
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'hidden') {
        // Record when the page was hidden
        sessionStorage.setItem(HIDDEN_TS_KEY, String(Date.now()));
      } else {
        // Page became visible again — check how long it was hidden
        const hiddenAt = parseInt(sessionStorage.getItem(HIDDEN_TS_KEY) ?? '0', 10);
        sessionStorage.removeItem(HIDDEN_TS_KEY);
        if (hiddenAt > 0 && Date.now() - hiddenAt >= LOCK_AFTER_MS) {
          lockIfProtected();
        }
      }
    };

    const handlePageHide = (e: PageTransitionEvent) => {
      // persisted=false means the page is being fully unloaded (not bfcache)
      if (!e.persisted) {
        lockIfProtected();
      }
    };

    document.addEventListener('visibilitychange', handleVisibilityChange);
    window.addEventListener('pagehide', handlePageHide);
    return () => {
      document.removeEventListener('visibilitychange', handleVisibilityChange);
      window.removeEventListener('pagehide', handlePageHide);
    };
  }, []);

  // ── Auth operations ───────────────────────────────────────────────────────

  const signInWithGoogle = useCallback(async () => {
    try {
      await signInWithPopup(auth, googleProvider);
    } catch (e: unknown) {
      const err = e as { code?: string; message?: string };
      // If popup blocked, fall back to redirect
      if (err.code === 'auth/popup-blocked') {
        await signInWithRedirect(auth, googleProvider);
      } else if (err.code !== 'auth/popup-closed-by-user') {
        throw e;
      }
    }
  }, []);

  const signOut = useCallback(async () => {
    await firebaseSignOut(auth);
  }, []);

  // ── Profile ───────────────────────────────────────────────────────────────

  const saveProfileFn = useCallback(async (displayName: string, businessName: string, email: string, photoUrl: string = '') => {
    if (!user) return;
    await repo.saveProfile(user.uid, displayName, businessName, email, photoUrl);
  }, [user]);

  // ── Customer operations ───────────────────────────────────────────────────

  const addCustomer = useCallback(async (name: string): Promise<string> => {
    if (!user) return '';
    return repo.addCustomer(user.uid, name.trim());
  }, [user]);

  const deleteCustomer = useCallback(async (id: string, name: string) => {
    if (!user) return;
    await repo.deleteCustomer(user.uid, id, name);
  }, [user]);

  const restoreCustomer = useCallback(async (id: string) => {
    if (!user) return;
    await repo.restoreCustomer(user.uid, id);
  }, [user]);

  const permanentlyDeleteCustomer = useCallback(async (id: string, name: string) => {
    if (!user) return;
    await repo.permanentlyDeleteCustomer(user.uid, id, name);
  }, [user]);

  const updateCustomerDueAmount = useCallback(async (id: string, name: string, amount: string) => {
    if (!user) return;
    const parsed = parseFloat(amount);
    if (isNaN(parsed)) return;
    await repo.updateCustomerDueAmount(user.uid, id, name, parsed);
  }, [user]);

  // ── Transaction operations ────────────────────────────────────────────────

  const addTransaction = useCallback(async (params: {
    customerId: string;
    transactionName: string;
    customerName: string;
    accountId: string;
    accountName: string;
    accountKind: AccountKind;
    amount: string;
    transactionDate: string;
    personName?: string;
  }) => {
    if (!user) return;
    const amount = parseFloat(params.amount);
    if (isNaN(amount)) return;
    await repo.addTransaction(user.uid, {
      ...params,
      amount,
      transactionDate: params.transactionDate || todayString(),
    });
  }, [user]);

  function addMonths(isoDate: string, months: number): string {
    const [y, m, d] = isoDate.split('-').map(Number);
    const totalM = y * 12 + (m - 1) + months;
    let emiYear = Math.floor(totalM / 12);
    let emiMonth = (totalM % 12) + 1;
    if (emiMonth <= 0) { emiMonth += 12; emiYear -= 1; }
    const lastDay = new Date(emiYear, emiMonth, 0).getDate();
    const emiDay = Math.min(d, lastDay);
    return `${emiYear}-${String(emiMonth).padStart(2, '0')}-${String(emiDay).padStart(2, '0')}`;
  }

  const addEmiTransactions = useCallback(async (params: {
    customerId: string;
    transactionName: string;
    customerName: string;
    accountId: string;
    accountName: string;
    accountKind?: AccountKind;
    totalAmount: number;
    transactionDate: string;
    months: number;
    firstMonthOverride?: number;
    dateOverrides?: Record<number, string>;
  }) => {
    if (!user || params.months <= 0 || params.totalAmount <= 0) return;
    const baseDateIso = params.transactionDate || todayString();
    const baseEmi = params.totalAmount / params.months;
    const firstEmi = params.firstMonthOverride && params.firstMonthOverride > 0 ? params.firstMonthOverride : baseEmi;
    const groupId = crypto.randomUUID();

    const instalments = Array.from({ length: params.months }, (_, i) => {
      const emiAmount = i === 0 ? firstEmi : baseEmi;
      const emiDateIso = params.dateOverrides?.[i] ?? addMonths(baseDateIso, i);
      const dueDateIso = addMonths(emiDateIso, 1);
      return {
        customerId: params.customerId,
        transactionName: `${params.transactionName.trim()} — EMI ${i + 1}/${params.months}`,
        accountId: params.accountId,
        accountName: params.accountName,
        accountType: params.accountKind ?? 'credit_card',
        customerName: params.customerName.trim(),
        amount: emiAmount,
        transactionDate: emiDateIso,
        givenDate: emiDateIso,
        dueDate: dueDateIso,
        emiGroupId: groupId,
        emiIndex: i,
        emiTotal: params.months,
      };
    });

    await repo.addEmiTransactionsBatch(user.uid, instalments);
  }, [user]);

  function slugify(text: string): string {
    return text.replace(/\s+/g, ' ').toLowerCase().replace(/\s+/g, '_').replace(/[^a-z0-9_]/g, '');
  }

  const addSplitTransactions = useCallback(async (params: {
    customerId: string;
    customerName: string;
    transactionName: string;
    transactionDate: string;
    splits: SplitEntry[];
  }) => {
    if (!user || params.splits.length === 0) return;
    const groupId = crypto.randomUUID();
    const date = params.transactionDate || todayString();

    const docs = params.splits.flatMap(split => {
      const amount = parseFloat(split.amount);
      if (isNaN(amount) || amount <= 0) return [];
      const isPerson = split.accountKind === 'person';
      const rawName = isPerson ? split.personName : (split.accountName || split.accountId || '');
      const normalized = rawName.replace(/\s+/g, ' ').trim();
      const accountId = isPerson
        ? `person_${slugify(normalized)}`
        : split.accountId || slugify(normalized);
      const accountName = isPerson ? split.personName.trim() : split.accountName.trim();
      if (!accountName) return [];

      const doc: Record<string, unknown> = {
        customerId: params.customerId,
        customerName: params.customerName,
        transactionName: params.transactionName,
        accountId,
        accountName,
        accountType: split.accountKind,
        amount,
        transactionDate: date,
        givenDate: date,
        splitGroupId: groupId,
      };
      if (isPerson && split.personName) doc.personName = split.personName.trim();
      return [doc];
    });

    if (docs.length > 0) await repo.addSplitTransactionsBatch(user.uid, docs);
  }, [user]);

  const convertEmiInstallmentToSplit = useCallback(async (params: {
    originalTransactionId: string;
    customerId: string;
    customerName: string;
    transactionName: string;
    transactionDate: string;
    emiGroupId: string;
    emiIndex: number;
    emiTotal: number;
    splits: SplitEntry[];
  }) => {
    if (!user || params.splits.length === 0) return;
    const splitGroupId = crypto.randomUUID();

    const docs = params.splits.flatMap(split => {
      const amount = parseFloat(split.amount);
      if (isNaN(amount) || amount <= 0) return [];
      const isPerson = split.accountKind === 'person';
      const rawName = isPerson ? split.personName : (split.accountName || split.accountId || '');
      const normalized = rawName.replace(/\s+/g, ' ').trim();
      const accountId = isPerson
        ? `person_${slugify(normalized)}`
        : split.accountId || slugify(normalized);
      const accountName = isPerson ? split.personName.trim() : split.accountName.trim();
      if (!accountName) return [];

      const doc: Record<string, unknown> = {
        customerId: params.customerId,
        customerName: params.customerName,
        transactionName: params.transactionName,
        accountId,
        accountName,
        accountType: split.accountKind,
        amount,
        transactionDate: params.transactionDate,
        givenDate: params.transactionDate,
        splitGroupId,
        // Preserve EMI group membership so this installment still belongs to the plan
        emiGroupId: params.emiGroupId,
        emiIndex: params.emiIndex,
        emiTotal: params.emiTotal,
      };
      if (isPerson && split.personName) doc.personName = split.personName.trim();
      return [doc];
    });

    if (docs.length > 0) {
      await repo.convertEmiInstallmentToSplit(user.uid, params.originalTransactionId, docs);
    }
  }, [user]);

  const updateTransaction = useCallback(async (params: {
    transactionId: string;
    transactionName: string;
    accountId: string;
    accountName: string;
    accountKind: AccountKind;
    amount: string;
    transactionDate: string;
    personName?: string;
  }) => {
    if (!user) return;
    const amount = parseFloat(params.amount);
    if (isNaN(amount)) return;
    await repo.updateTransaction(user.uid, params.transactionId, {
      ...params,
      amount,
      transactionDate: params.transactionDate || todayString(),
    });
  }, [user]);

  const deleteTransaction = useCallback(async (id: string) => {
    if (!user) return;
    await repo.deleteTransaction(user.uid, id);
  }, [user]);

  const transferTransaction = useCallback(async (
    transactionId: string,
    newCustomerId: string,
    newCustomerName: string,
    oldCustomerId: string,
    oldCustomerName: string,
    splitGroupId?: string,
    emiGroupId?: string,
  ) => {
    if (!user) return;
    await repo.transferTransaction(user.uid, transactionId, newCustomerId, newCustomerName, oldCustomerId, oldCustomerName, splitGroupId, emiGroupId);
  }, [user]);

  const addPartialPayment = useCallback(async (transactionId: string, amount: string) => {
    if (!user) return;
    const parsed = parseFloat(amount);
    if (isNaN(parsed) || parsed <= 0) return;
    await repo.addPartialPayment(user.uid, transactionId, parsed, todayString());
  }, [user]);

  const toggleTransactionSettled = useCallback(async (transactionId: string, isSettled: boolean) => {
    if (!user) return;
    await repo.toggleTransactionSettled(user.uid, transactionId, isSettled, isSettled ? todayString() : '');
  }, [user]);

  const loadSettlementHistory = useCallback(async (transactionId: string) => {
    if (!user) return;
    const generation = sessionGenerationRef.current;
    const isActive = () => generation === sessionGenerationRef.current && auth.currentUser?.uid === user.uid;
    setSettlementHistoryLoading(true);
    try {
      const history = await repo.getSettlementHistory(user.uid, transactionId);
      if (isActive()) setSettlementHistory(history);
    } catch {
      if (isActive()) setSettlementHistory([]);
    } finally {
      if (isActive()) setSettlementHistoryLoading(false);
    }
  }, [user]);

  const loadTransferHistory = useCallback(async (transactionId: string) => {
    if (!user) return;
    const generation = sessionGenerationRef.current;
    const isActive = () => generation === sessionGenerationRef.current && auth.currentUser?.uid === user.uid;
    setTransferHistoryLoading(true);
    try {
      const history = await repo.getTransferHistory(user.uid, transactionId);
      if (isActive()) setTransferHistory(history);
    } catch {
      if (isActive()) setTransferHistory([]);
    } finally {
      if (isActive()) setTransferHistoryLoading(false);
    }
  }, [user]);

  // ── Account operations ────────────────────────────────────────────────────

  const updateCreditCardDue = useCallback(async (params: {
    accountId: string;
    accountName: string;
    amount: string;
    dueDate: string;
    remindersEnabled: boolean;
    reminderEmail: string;
    reminderWhatsApp: string;
  }) => {
    if (!user) return;
    const amount = parseFloat(params.amount);
    if (isNaN(amount)) return;
    await repo.updateCreditCardDue(
      user.uid,
      params.accountId,
      params.accountName,
      amount,
      params.dueDate,
      params.remindersEnabled,
      params.reminderEmail.trim(),
      params.reminderWhatsApp.trim()
    );
  }, [user]);

  // ── Payment operations ────────────────────────────────────────────────────

  const addPayment = useCallback(async (accountId: string, accountName: string, accountKind: AccountKind, amount: string) => {
    if (!user) return;
    const parsed = parseFloat(amount);
    if (isNaN(parsed) || parsed <= 0) return;
    await repo.addPayment(user.uid, accountId, accountName, accountKind, parsed, todayString());
  }, [user]);

  // ── Savings operations ────────────────────────────────────────────────────

  const addSavingsDeposit = useCallback(async (customerId: string, customerName: string, amount: string, note: string, bankAccountId: string = '', bankAccountName: string = '', date: string = todayString()) => {
    if (!user) return;
    const parsed = parseFloat(amount);
    if (isNaN(parsed) || parsed <= 0) return;
    const optimisticId = `opt_${Date.now()}_${Math.random().toString(36).slice(2, 9)}`;
    setCustomers(prev => prev.map(c => {
      if (c.id !== customerId) return c;
      const newEntry: SavingsEntry = {
        id: optimisticId,
        customerId,
        customerName,
        amount: parsed,
        type: 'deposit',
        note: note.trim(),
        date,
        bankAccountId,
        bankAccountName,
      };
      return { ...c, savingsEntries: [...c.savingsEntries, newEntry], savingsBalance: c.savingsBalance + parsed };
    }));
    await repo.addSavingsEntry(user.uid, customerId, customerName, parsed, 'deposit', note.trim(), date, bankAccountId, bankAccountName);
  }, [user]);

  const addSavingsWithdrawal = useCallback(async (customerId: string, customerName: string, amount: string, note: string, bankAccountId: string = '', bankAccountName: string = '', date: string = todayString()) => {
    if (!user) return;
    const parsed = parseFloat(amount);
    if (isNaN(parsed) || parsed <= 0) return;
    const optimisticId = `opt_${Date.now()}_${Math.random().toString(36).slice(2, 9)}`;
    setCustomers(prev => prev.map(c => {
      if (c.id !== customerId) return c;
      const newEntry: SavingsEntry = {
        id: optimisticId,
        customerId,
        customerName,
        amount: parsed,
        type: 'withdrawal',
        note: note.trim(),
        date,
        bankAccountId,
        bankAccountName,
      };
      return { ...c, savingsEntries: [...c.savingsEntries, newEntry], savingsBalance: c.savingsBalance - parsed };
    }));
    await repo.addSavingsEntry(user.uid, customerId, customerName, parsed, 'withdrawal', note.trim(), date, bankAccountId, bankAccountName);
  }, [user]);

  const deleteSavingsEntry = useCallback(async (entryId: string) => {
    if (!user) return;
    setCustomers(prev => prev.map(c => {
      const entry = c.savingsEntries.find(e => e.id === entryId);
      if (!entry) return c;
      const balanceDelta = entry.type === 'deposit' ? -entry.amount : entry.amount;
      return {
        ...c,
        savingsEntries: c.savingsEntries.filter(e => e.id !== entryId),
        savingsBalance: c.savingsBalance + balanceDelta,
      };
    }));
    await repo.deleteSavingsEntry(user.uid, entryId);
  }, [user]);

  // ── Backup / Restore ──────────────────────────────────────────────────────

  const exportBackupToFile = useCallback(async () => {
    if (!user) return;
    const generation = sessionGenerationRef.current;
    const isActive = () => generation === sessionGenerationRef.current && auth.currentUser?.uid === user.uid;
    setBackupInProgress(true);
    setBackupStatusMessage('Exporting backup...');
    try {
      const payload = await repo.exportBackup(user.uid, {}, {
        app: {
          themeMode: settings.themeMode,
          selectedAccountIds: Array.from(settings.selectedAccountIds),
          knownAccountIds: Array.from(settings.knownAccountIds),
        },
      });
      if (!isActive()) return;
      const json = backupToJson(payload);
      const ts = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
      downloadJsonFile(json, `radafiq_backup_${ts}.json`);
      setBackupStatusMessage('Backup exported successfully.');
    } catch {
      if (isActive()) setBackupStatusMessage('Export failed. Check your connection and try again.');
    } finally {
      if (isActive()) setBackupInProgress(false);
    }
  }, [user, settings]);

  const importBackupFromFile = useCallback(async (file: File) => {
    if (!user) return;
    const generation = sessionGenerationRef.current;
    const isActive = () => generation === sessionGenerationRef.current && auth.currentUser?.uid === user.uid;
    setBackupInProgress(true);
    setBackupStatusMessage('Importing backup...');
    try {
      const json = await readJsonFile(file);
      const payload = backupFromJson(json);
      if (!isActive()) return;
      await repo.restoreBackup(user.uid, payload);
      if (!isActive()) return;

      // BUG-17 fix: merge both settings updates into a single call
      updateSettings(s => {
        const appSettings = payload.settings?.app as Record<string, unknown> | undefined;
        const restoredIds = readAccountIds(appSettings?.selectedAccountIds);
        const restoredKnown = readAccountIds(appSettings?.knownAccountIds);
        return {
          ...s,
          themeMode: readThemeMode(appSettings?.themeMode) ?? s.themeMode,
          selectedAccountIds: restoredIds ?? s.selectedAccountIds,
          knownAccountIds: restoredKnown ?? s.knownAccountIds,
          lastDriveRestoreTime: currentTimestampLabel(),
        };
      });
      setBackupStatusMessage('Backup restored successfully.');
    } catch (e: unknown) {
      if (isActive()) {
        setBackupStatusMessage(`Import failed: ${e instanceof Error && !(e instanceof SyntaxError) ? e.message : 'Invalid backup file.'}`);
      }
    } finally {
      if (isActive()) setBackupInProgress(false);
    }
  }, [user, updateSettings]);

  // ── Sync status ───────────────────────────────────────────────────────────

  const triggerSync = useCallback(async () => {
    if (!user || syncStatus.state === 'SYNCING') return;
    const generation = sessionGenerationRef.current;
    setSyncStatus({ state: 'SYNCING', message: 'Syncing ledger…' });
    if (syncResetTimerRef.current) clearTimeout(syncResetTimerRef.current);
    const finish = (status: typeof syncStatus) => {
      if (sessionGenerationRef.current !== generation || auth.currentUser?.uid !== user.uid) return;
      setSyncStatus(status);
      syncResetTimerRef.current = setTimeout(() => setSyncStatus({ state: 'IDLE', message: '' }), 4000);
    };
    let deadline: ReturnType<typeof setTimeout> | undefined;
    try {
      await Promise.race([
        repo.syncLedger(user.uid),
        new Promise<never>((_, reject) => {
          deadline = setTimeout(() => reject(new Error('Ledger sync timed out.')), 12_000);
        }),
      ]);
      finish({ state: 'SUCCESS', message: 'Ledger is up to date.' });
    } catch {
      finish({ state: 'ERROR', message: 'Could not sync the ledger. Check your connection and try again.' });
    } finally {
      clearTimeout(deadline);
    }
  }, [user, syncStatus.state]);

  // ── Context value ─────────────────────────────────────────────────────────

  const value: AppContextValue = {
    user,
    authLoading,
    signInWithGoogle,
    signOut,
    profile,
    profileLoading,
    saveProfile: saveProfileFn,
    cards,
    customers,
    deletedCustomers,
    dataLoading,
    sessionError,
    settings,
    setThemeMode,
    setAccountSelected,
    security,
    setPasscode,
    updatePasscode,
    clearPasscode,
    setLockEnabled,
    verifyPasscode,
    resetPasscodeWithRecovery,
    unlock,
    lock,
    hasPasskey,
    registerPasskey,
    authenticateWithPasskey,
    removePasskey,
    addCustomer,
    deleteCustomer,
    restoreCustomer,
    permanentlyDeleteCustomer,
    updateCustomerDueAmount,
    addTransaction,
    addEmiTransactions,
    addSplitTransactions,
    convertEmiInstallmentToSplit,
    updateTransaction,
    deleteTransaction,
    transferTransaction,
    addPartialPayment,
    toggleTransactionSettled,
    updateCreditCardDue,
    addPayment,
    addSavingsDeposit,
    addSavingsWithdrawal,
    deleteSavingsEntry,
    settlementHistory,
    settlementHistoryLoading,
    loadSettlementHistory,
    transferHistory,
    transferHistoryLoading,
    loadTransferHistory,
    exportBackupToFile,
    importBackupFromFile,
    backupStatusMessage,
    backupInProgress,
    syncStatus,
    triggerSync,
  };

  return <AppContext.Provider value={value}>{children}</AppContext.Provider>;
}
