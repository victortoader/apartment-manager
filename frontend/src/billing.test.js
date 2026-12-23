// The frontend half of knowledge/cases/billing.json: matching and balances as the ontology's rules describe them.
import fs from 'fs';
import path from 'path';
import { matchBillsToProofs } from './billMatching';
import { summarize } from './billBalance';

const cases = JSON.parse(fs.readFileSync(path.resolve(__dirname, '../../knowledge/cases/billing.json'), 'utf8'));

describe('matching', () => {
  test.each(cases.matching.map((c) => [c.name, c]))('%s', (_, { docs, pairs }) => {
    expect([...matchBillsToProofs(docs).proofOfBill]).toEqual(pairs);
  });
});

describe('balances', () => {
  test.each(cases.balances.map((c) => [c.name, c]))('%s', (_, { docs, rates, converted, totals }) => {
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
});
