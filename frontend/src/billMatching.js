// Pairs each bill with the proof of payment for the same amount.
//
// A bill and a proof match when both have an extracted amount, the amounts are equal to the cent
// and the currencies are equal. A document belongs to at most one pair. When several proofs have
// the same amount, a bill takes the one uploaded closest in time, so equal monthly fees pair up
// in order instead of all competing for the same proof.

import { defaultCurrency, rules } from './vocabulary';

const currencyOf = (doc) => doc.extractedCurrency || defaultCurrency;
const timeOf = (doc) => new Date(doc.uploadDate).getTime() || 0;

export function matchBillsToProofs(docs) {
  const bills = docs
    .filter((d) => d.documentType !== 'proof' && d.extractedAmount != null && d.extractedAmount > rules.matchBillAmountAbove)
    .sort((a, b) => timeOf(a) - timeOf(b) || a.id - b.id);
  const proofs = docs.filter((d) => d.documentType === 'proof' && d.extractedAmount != null && d.extractedAmount !== rules.matchProofAmountOtherThan);

  const proofOfBill = new Map(); // bill id -> proof id
  const billOfProof = new Map(); // proof id -> bill id

  bills.forEach((bill) => {
    let best = null;
    proofs.forEach((proof) => {
      if (billOfProof.has(proof.id)) return;
      if (currencyOf(proof) !== currencyOf(bill)) return;
      if (Math.abs(Math.abs(proof.extractedAmount) - bill.extractedAmount) >= rules.matchTolerance) return;
      const distance = Math.abs(timeOf(proof) - timeOf(bill));
      if (!best || distance < best.distance || (distance === best.distance && proof.id < best.proof.id)) {
        best = { proof, distance };
      }
    });
    if (best) {
      proofOfBill.set(bill.id, best.proof.id);
      billOfProof.set(best.proof.id, bill.id);
    }
  });

  return { proofOfBill, billOfProof };
}
