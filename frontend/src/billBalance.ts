// Totals of billing documents. Amounts in different currencies are never added together as they are:
// they are converted to EUR at the BNR rate, or, when a rate is missing, totalled per currency.
import type { BillPayment, ExchangeRates } from './types';

const defaultCurrency = 'EUR'; // a document without a currency counts as EUR

const BASE = 'EUR'; // the currency the exchange rates are quoted against: 1 EUR = rates[code]

export type BalanceDoc = Pick<BillPayment, 'documentType' | 'extractedAmount' | 'extractedCurrency'>;
type PricedDoc = BalanceDoc & { extractedAmount: number };

export interface CurrencyTotal {
  currency: string;
  bills: number;
  paid: number;
  balance: number;
}

export interface Summary {
  totals: CurrencyTotal[];
  /** true when amounts of several currencies were converted to EUR */
  converted: boolean;
}

const total = (currency: string, docs: PricedDoc[], convert: (doc: PricedDoc) => number): CurrencyTotal => {
  let bills = 0;
  let paid = 0;
  docs.forEach((doc) => {
    const amount = convert(doc);
    if (doc.documentType === 'proof') paid += Math.abs(amount);
    else bills += amount;
  });
  return { currency, bills, paid, balance: bills - paid };
};

/**
 * @param docs  billing documents; those without an amount do not count
 * @param rates the rates of /api/exchange-rates (code -> units per EUR), or undefined when unavailable
 * @returns one total, unless a rate is missing
 */
export function summarize(docs: BalanceDoc[], rates?: ExchangeRates | null): Summary {
  const priced = docs.filter((doc): doc is PricedDoc => doc.extractedAmount != null);
  const currencyOf = (doc: BalanceDoc): string => doc.extractedCurrency || defaultCurrency;
  const currencies = [...new Set(priced.map(currencyOf))];
  const amountOf = (doc: PricedDoc) => doc.extractedAmount;

  if (currencies.length <= 1) {
    return { totals: [total(currencies[0] || defaultCurrency, priced, amountOf)], converted: false };
  }

  const rateOf = (currency: string): number | undefined => (currency === BASE ? 1 : rates?.[currency]);
  if (currencies.every((currency) => (rateOf(currency) ?? 0) > 0)) {
    return { totals: [total(BASE, priced, (doc) => doc.extractedAmount / (rateOf(currencyOf(doc)) as number))], converted: true };
  }

  return {
    totals: currencies.map((currency) => total(currency, priced.filter((doc) => currencyOf(doc) === currency), amountOf)),
    converted: false,
  };
}
