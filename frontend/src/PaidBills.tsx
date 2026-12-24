import React, { useState, useEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAuth } from './AuthContext';
import { matchBillsToProofs } from './billMatching';
import { summarize } from './billBalance';
import type { TFunction } from 'i18next';
import type { BillPayment, ExchangeRatesResponse } from './types';

const API = import.meta.env.VITE_API_URL || '';

const BILL_TYPES = [
  { key: 'maintenance', apiValue: 'Monthly Maintenance Fee' },
  { key: 'electricity', apiValue: 'Electricity Bill' },
  { key: 'internet', apiValue: 'Internet Subscription' },
  { key: 'other', apiValue: 'Other Payments' }
];

const CURRENCIES = ['RON', 'EUR', 'CHF', 'USD'];
const DEFAULT_CURRENCY = 'EUR';

const OCR_POLL_MS = 2000;
const OCR_POLL_MAX_MS = 210000;

const BILL_TYPE_TO_KEY: Record<string, string> = Object.fromEntries(BILL_TYPES.map(bt => [bt.apiValue, bt.key]));

// Groups documents by upload month. A proof of payment that matches a bill (same amount and
// currency, see billMatching.ts) is shown together with its bill, in the bill's month, so the
// pair's balance cancels out. Each item is either { doc } or { bill, proof }; docs lists every
// document of the month for its totals (see billBalance.ts).
type MonthItem = { doc: BillPayment } | { bill: BillPayment; proof: BillPayment };

interface MonthGroup {
  label: string;
  order: number;
  items: MonthItem[];
  docs: BillPayment[];
}

function groupByMonth(bills: BillPayment[], t: TFunction): MonthGroup[] {
  const groups: Record<string, MonthGroup> = {};
  const { proofOfBill, billOfProof } = matchBillsToProofs(bills);
  const byId = new Map(bills.map(b => [b.id, b]));

  bills.forEach(doc => {
    if (billOfProof.has(doc.id)) return; // rendered together with its bill
    const proofId = proofOfBill.get(doc.id);
    const proof = proofId != null ? byId.get(proofId) : undefined;

    const date = new Date(doc.uploadDate);
    const key = `${date.getFullYear()}-${date.getMonth()}`;
    const order = date.getFullYear() * 12 + date.getMonth();
    const monthName = t(`paidBills.months.${date.getMonth()}`);
    const label = `${monthName} ${date.getFullYear()}`;
    if (!groups[key]) groups[key] = { label, order, items: [], docs: [] };
    groups[key].items.push(proof ? { bill: doc, proof } : { doc });
    groups[key].docs.push(doc);
    if (proof) groups[key].docs.push(proof);
  });

  return Object.values(groups).sort((a, b) => b.order - a.order); // newest month first
}

// showAll: every month (payment history page). Otherwise only the latest month that has documents,
// with a link to the history.
interface PaidBillsProps {
  apartmentId: number | string;
  showAll?: boolean;
}

function PaidBills({ apartmentId, showAll = false }: PaidBillsProps) {
  const { t } = useTranslation();
  const { user, authHeader } = useAuth();
  const isTenant = user?.role === 'TENANT';
  const isOwner = user?.role === 'OWNER';
  const isAdmin = user?.role === 'ADMIN';
  const canUpload = isTenant || isOwner || isAdmin;
  const canDelete = isOwner;
  const [bills, setBills] = useState<BillPayment[]>([]);
  const [loading, setLoading] = useState(true);
  const [uploading, setUploading] = useState(false);
  const [showForm, setShowForm] = useState(false);
  const [editingId, setEditingId] = useState<number | null>(null);
  const [editAmount, setEditAmount] = useState('');
  const [editCurrency, setEditCurrency] = useState('');
  const [editError, setEditError] = useState(false);
  const [ocrPending, setOcrPending] = useState(false);
  const [rates, setRates] = useState<ExchangeRatesResponse | null>(null); // BNR rates, 1 EUR = rates.rates[currency]
  const pollDeadlineRef = useRef<number | null>(null);

  const hasPendingOcr = (list: BillPayment[]) => list.some(b => b.extractedAmount == null && !b.ocrFailed);

  useEffect(() => { fetchBills(); }, [apartmentId]);

  useEffect(() => {
    fetch(`${API}/api/exchange-rates`, { headers: authHeader() })
      .then(res => (res.ok ? res.json() : null))
      .then(data => setRates(data))
      .catch(() => setRates(null)); // no rates: balances just show without the EUR value
  }, []);

  useEffect(() => {
    if (!ocrPending) {
      pollDeadlineRef.current = null;
      return;
    }
    if (pollDeadlineRef.current == null) {
      pollDeadlineRef.current = Date.now() + OCR_POLL_MAX_MS;
    }
    const id = setInterval(() => {
      if (pollDeadlineRef.current != null && Date.now() > pollDeadlineRef.current) {
        clearInterval(id);
        setOcrPending(false);
        return;
      }
      fetchBills(true);
    }, OCR_POLL_MS);
    return () => clearInterval(id);
  }, [ocrPending, apartmentId]);

  const fetchBills = async (silent = false) => {
    if (!silent) setLoading(true);
    try {
      const res = await fetch(`${API}/api/apartments/${apartmentId}/bills`, { headers: authHeader() });
      if (res.ok) {
        const data: BillPayment[] = await res.json();
        setBills(data);
        setOcrPending(hasPendingOcr(data));
      }
    } catch (e) {
      console.error('Fetch bills failed:', e);
    } finally {
      if (!silent) setLoading(false);
    }
  };

  const handleUpload = async (file: File | undefined) => {
    if (!file) return;
    setUploading(true);
    const formData = new FormData();
    formData.append('file', file);
    await fetch(`${API}/api/apartments/${apartmentId}/bills`, {
      method: 'POST',
      headers: { 'Authorization': authHeader().Authorization },
      body: formData
    });
    setUploading(false);
    setShowForm(false);
    // Give the new upload a full polling window. Don't clear the deadline: if polling is already
    // running, a cleared deadline used to make it stop at its next tick (Date.now() > null).
    pollDeadlineRef.current = Date.now() + OCR_POLL_MAX_MS;
    fetchBills();
  };

  const handleDelete = async (billId: number) => {
    if (!window.confirm(t('paidBills.deleteConfirm'))) return;
    await fetch(`${API}/api/bills/${billId}`, {
      method: 'DELETE',
      headers: authHeader()
    });
    fetchBills();
  };

  const handleUpdateAmount = async (billId: number) => {
    const amount = editAmount === '' ? null : parseFloat(editAmount);
    const currency = editCurrency || null;
    try {
      const res = await fetch(`${API}/api/bills/${billId}/amount`, {
        method: 'PUT',
        headers: { ...authHeader(), 'Content-Type': 'application/json' },
        body: JSON.stringify({ amount, currency })
      });
      if (res.status === 400) {
        setEditError(true); // keep the editor open: the value was refused
        return;
      }
      if (res.ok) {
        const updated: BillPayment = await res.json();
        setBills(prev => prev.map(b => b.id === billId ? { ...b, extractedAmount: updated.extractedAmount, extractedCurrency: updated.extractedCurrency } : b));
      }
    } catch (err) {
      console.error('Update amount failed:', err);
    }
    setEditingId(null);
    setEditAmount('');
    setEditCurrency('');
  };

  // The document type is detected on upload; one click flips a wrong guess and confirms it.
  const handleToggleType = async (bill: BillPayment) => {
    const documentType = bill.documentType === 'proof' ? 'bill' : 'proof';
    try {
      const res = await fetch(`${API}/api/bills/${bill.id}/type`, {
        method: 'PUT',
        headers: { ...authHeader(), 'Content-Type': 'application/json' },
        body: JSON.stringify({ documentType })
      });
      if (res.ok) {
        const updated: BillPayment = await res.json();
        setBills(prev => prev.map(b => b.id === bill.id ? { ...b, documentType: updated.documentType, documentTypeUncertain: updated.documentTypeUncertain } : b));
      }
    } catch (err) {
      console.error('Update document type failed:', err);
    }
  };

  const startEditAmount = (bill: BillPayment) => {
    setEditingId(bill.id);
    setEditError(false);
    setEditAmount(bill.extractedAmount != null ? bill.extractedAmount.toString() : '');
    // A currency the model read but nobody can pick (e.g. HUF) would be refused on save.
    const current = bill.extractedCurrency;
    const pickable = current != null && CURRENCIES.includes(current);
    setEditCurrency(pickable ? current : DEFAULT_CURRENCY);
  };

  const openBillFile = async (storedFileName: string) => {
    try {
      const res = await fetch(`${API}/api/bills/${storedFileName}`, { headers: authHeader() });
      if (!res.ok) return;
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      window.open(url, '_blank', 'noopener,noreferrer');
      setTimeout(() => URL.revokeObjectURL(url), 60000);
    } catch (err) {
      console.error('Open bill file failed:', err);
    }
  };

  const getConfidenceColor = (confidence: number | null) => {
    if (confidence != null && confidence >= 0.85) return 'confidence-high';
    if (confidence != null && confidence >= 0.60) return 'confidence-medium';
    return 'confidence-low';
  };

  const grouped = groupByMonth(bills, t);

  // "(+12.34 EUR)" for an amount in another currency, converted at the BNR rate; null when not applicable.
  const eurAmount = (amount: number, currency: string, signed: boolean) => {
    const rate = rates?.rates?.[currency];
    if (!currency || currency === 'EUR' || !rate) return null;
    const eur = amount / rate;
    return `(${signed && eur >= 0 ? '+' : ''}${eur.toFixed(2)} EUR)`;
  };
  const rateTitle = (currency: string) => {
    const rate = rates?.rates?.[currency];
    return rate ? t('paidBills.rateTooltip', { rate: rate.toFixed(4), currency, source: rates?.source, date: rates?.date }) : undefined;
  };

  const getFileExtension = (name: string | null) => {
    if (!name) return '';
    const parts = name.split('.');
    return parts.length > 1 ? (parts.pop() as string).toUpperCase() : '';
  };

  const visibleGroups = showAll ? grouped : grouped.slice(0, 1);
  const overall = summarize(bills, rates?.rates);
  const sign = (value: number) => (value > 0 ? 'positive' : value < 0 ? 'negative' : 'zero');
  const convertedTitle = (converted: boolean) =>
    converted ? t('paidBills.convertedTooltip', { source: rates?.source, date: rates?.date }) : undefined;

  const renderDoc = (bill: BillPayment) => (
    <li key={bill.id} className="paid-bills-item">
      <button
        type="button"
        className={`paid-bills-doc-label ${bill.documentType === 'proof' ? 'proof' : 'bill'}${bill.documentTypeUncertain ? ' uncertain' : ''}`}
        onClick={() => handleToggleType(bill)}
        title={bill.documentTypeUncertain ? t('paidBills.checkType') : t('paidBills.changeType')}
      >
        {bill.documentType === 'proof' ? t('paidBills.documentTypes.proof') : t('paidBills.documentTypes.bill')}
        {bill.documentTypeUncertain && ' ?'}
      </button>
      <span className="paid-bills-format">{getFileExtension(bill.originalFileName)}</span>
      {bill.documentType !== 'proof' && (
        <span className="paid-bills-type">{t(`paidBills.billTypes.${(bill.billType && BILL_TYPE_TO_KEY[bill.billType]) || 'other'}`)}</span>
      )}
      <a
        href="#"
        onClick={(e) => { e.preventDefault(); openBillFile(bill.storedFileName); }}
        className="paid-bills-link"
      >
        {bill.originalFileName}
      </a>
      <span className="paid-bills-date">
        {new Date(bill.uploadDate).toLocaleDateString()}
      </span>
      {bill.uploadedBy && (
        <span className="paid-bills-uploader">{bill.uploadedBy.username}</span>
      )}
      <span className="paid-bills-ocr">
        {editingId === bill.id ? (
          <span className="ocr-edit">
            <select
              className="ocr-currency-select"
              value={editCurrency}
              onChange={e => setEditCurrency(e.target.value)}
            >
              {CURRENCIES.map(currency => <option key={currency} value={currency}>{currency}</option>)}
            </select>
            <input
              type="number"
              step="0.01"
              min="0"
              className="ocr-amount-input"
              value={editAmount}
              onChange={e => setEditAmount(e.target.value)}
              placeholder="0.00"
            />
            <button className="btn-save tiny" onClick={() => handleUpdateAmount(bill.id)}>✓</button>
            <button className="btn-cancel tiny" onClick={() => setEditingId(null)}>×</button>
            {editError && <span className="ocr-failed">{t('paidBills.invalidAmount')}</span>}
          </span>
        ) : bill.extractedAmount != null ? (
          <span className="ocr-result">
            <span className={`ocr-amount ${getConfidenceColor(bill.ocrConfidence)}`}>
              {bill.extractedAmount.toFixed(2)} {bill.extractedCurrency || DEFAULT_CURRENCY}
            </span>
            {bill.ocrConfidence != null && (
              <span className="ocr-confidence" title={t('paidBills.ocr.confidence')}>
                {Math.round(bill.ocrConfidence * 100)}%
              </span>
            )}
            <button className="btn-edit tiny" onClick={() => startEditAmount(bill)} title={t('paidBills.ocr.editAmount')}>✎</button>
          </span>
        ) : bill.ocrFailed ? (
          <span className="ocr-failed">
            <span className="ocr-no-amount">{t('paidBills.ocr.notRecognized')}</span>
            <button className="btn-edit tiny" onClick={() => startEditAmount(bill)} title={t('paidBills.ocr.editAmount')}>✎</button>
          </span>
        ) : (
          <span className="ocr-waiting">{t('paidBills.ocr.processing')}</span>
        )}
      </span>
      {canDelete && (
        <button className="btn-delete tiny" onClick={() => handleDelete(bill.id)}>×</button>
      )}
    </li>
  );

  return (
    <div className="paid-bills-section">
      <div className="paid-bills-header">
        <h3>{showAll ? t('paidBills.historyTitle') : t('paidBills.title')}</h3>
        {canUpload && !showForm && (
          <button className="btn-upload small" onClick={() => setShowForm(true)}>
            {t('paidBills.uploadProof')}
          </button>
        )}
      </div>

      {canUpload && showForm && (
        <div className="paid-bills-form">
          <div className="paid-bills-form-row">
            <label className="btn-upload small">
              {uploading ? t('paidBills.uploading') : t('paidBills.chooseFile')}
              <input
                type="file"
                accept=".pdf,.jpg,.jpeg,.png,.gif,.webp"
                hidden
                disabled={uploading}
                onChange={(e) => handleUpload(e.target.files?.[0])}
              />
            </label>
            <button className="btn-cancel small" onClick={() => setShowForm(false)} disabled={uploading}>{t('cancel')}</button>
          </div>
        </div>
      )}

      {loading ? (
        <p className="paid-bills-empty">{t('loading')}</p>
      ) : bills.length === 0 ? (
        <p className="paid-bills-empty">{t('paidBills.noPayments')}</p>
      ) : (
        <div className="paid-bills-groups">
          {visibleGroups.map(group => (
            <div key={group.label} className="paid-bills-month">
              <div className="paid-bills-month-header">
                <h4 className="paid-bills-month-label">{group.label}</h4>
                {(({ totals, converted }) => totals.map(({ currency, balance }) => (
                  <span key={currency} className={`paid-bills-month-balance ${sign(balance)}`} title={convertedTitle(converted)}>
                    {balance >= 0 ? '+' : ''}{balance.toFixed(2)} {currency}
                    {eurAmount(balance, currency, true) && (
                      <span className="paid-bills-eur" title={rateTitle(currency)}> {eurAmount(balance, currency, true)}</span>
                    )}
                  </span>
                )))(summarize(group.docs, rates?.rates))}
              </div>
              <ul className="paid-bills-list">
                {group.items.map(item => 'doc' in item ? renderDoc(item.doc) : (
                  <li key={`pair-${item.bill.id}`} className="paid-bills-pair">
                    <ul className="paid-bills-pair-list">
                      {renderDoc(item.bill)}
                      {renderDoc(item.proof)}
                    </ul>
                    <span className="paid-bills-pair-badge">✓ {t('paidBills.matchedPair')}</span>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>
      )}

      {!showAll && grouped.length > 0 && (
        <Link className="paid-bills-history-link" to={`/apartments/${apartmentId}/payments`}>
          {t('paidBills.allPayments')}
        </Link>
      )}

      {bills.length > 0 && (
        <div className="paid-bills-summary">
          <div className="summary-row">
            <span className="summary-label">{t('paidBills.summary.totalBills')}</span>
            <span className="summary-value positive" title={convertedTitle(overall.converted)}>
              {overall.totals.map(({ currency, bills: sum }) => `${sum.toFixed(2)} ${currency}`).join(' · ')}
            </span>
          </div>
          <div className="summary-row">
            <span className="summary-label">{t('paidBills.summary.totalPaid')}</span>
            <span className="summary-value negative" title={convertedTitle(overall.converted)}>
              {overall.totals.map(({ currency, paid }) => `-${paid.toFixed(2)} ${currency}`).join(' · ')}
            </span>
          </div>
          <div className="summary-row total">
            <span className="summary-label">{t('paidBills.summary.balance')}</span>
            {overall.totals.map(({ currency, balance }) => (
              <span key={currency} className={`summary-value ${sign(balance)}`} title={convertedTitle(overall.converted)}>
                {balance.toFixed(2)} {currency}
                {eurAmount(balance, currency, false) && (
                  <span className="paid-bills-eur" title={rateTitle(currency)}> {eurAmount(balance, currency, false)}</span>
                )}
              </span>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}

export default PaidBills;
