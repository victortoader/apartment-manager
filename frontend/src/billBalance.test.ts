// Month and overall totals of billing documents: amounts in different currencies are never added as they are.
import { summarize, type BalanceDoc, type CurrencyTotal } from './billBalance';
import type { ExchangeRates } from './types';

interface Case {
  name: string;
  rates: ExchangeRates;
  docs: BalanceDoc[];
  converted: boolean;
  totals: CurrencyTotal[];
}

const bill = (extractedAmount: number | null, extractedCurrency: string | null): BalanceDoc => ({ documentType: 'bill', extractedAmount, extractedCurrency });
const proof = (extractedAmount: number | null, extractedCurrency: string | null): BalanceDoc => ({ documentType: 'proof', extractedAmount, extractedCurrency });

const cases: Case[] = [
  {
    name: 'one currency stays in that currency',
    rates: { RON: 5 },
    docs: [bill(300, 'RON'), proof(100, 'RON')],
    converted: false,
    totals: [{ currency: 'RON', bills: 300, paid: 100, balance: 200 }],
  },
  {
    name: 'mixed currencies are converted to EUR',
    rates: { RON: 5 },
    docs: [bill(100, 'RON'), bill(100, 'EUR'), proof(50, 'RON')],
    converted: true,
    totals: [{ currency: 'EUR', bills: 120, paid: 10, balance: 110 }],
  },
  {
    name: 'without a rate the currencies are kept apart',
    rates: {},
    docs: [bill(100, 'RON'), bill(100, 'EUR')],
    converted: false,
    totals: [
      { currency: 'RON', bills: 100, paid: 0, balance: 100 },
      { currency: 'EUR', bills: 100, paid: 0, balance: 100 },
    ],
  },
  {
    name: 'a document without an amount does not decide the currency',
    rates: { RON: 5 },
    docs: [bill(null, null), bill(10, 'RON')],
    converted: false,
    totals: [{ currency: 'RON', bills: 10, paid: 0, balance: 10 }],
  },
];

test.each(cases.map((c): [string, Case] => [c.name, c]))('%s', (_, { docs, rates, converted, totals }) => {
  const result = summarize(docs, rates);
  expect(result.converted).toBe(converted);
  expect(result.totals).toHaveLength(totals.length);
  result.totals.forEach((total, index) => {
    expect(total.currency).toBe(totals[index].currency);
    expect(total.bills).toBeCloseTo(totals[index].bills);
    expect(total.paid).toBeCloseTo(totals[index].paid);
    expect(total.balance).toBeCloseTo(totals[index].balance);
  });
});
