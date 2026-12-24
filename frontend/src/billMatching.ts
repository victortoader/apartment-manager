// Pairs each bill with the proof of payment for the same amount.
//
// A bill and a proof match when both have an extracted amount, the amounts are equal to the cent
// and the currencies are equal. A document belongs to at most one pair. When several proofs have
// the same amount, a bill takes the one uploaded closest in time, so equal monthly fees pair up
// in order instead of all competing for the same proof.
import type { BillPayment } from './types';

const CENT = 0.005;

export type MatchableDoc = Pick<BillPayment, 'id' | 'documentType' | 'extractedAmount' | 'extractedCurrency' | 'uploadDate'>;
type PricedDoc = MatchableDoc & { extractedAmount: number };

export interface BillProofMatches {
  /** bill id -> proof id */
  proofOfBill: Map<number, number>;
  /** proof id -> bill id */
  billOfProof: Map<number, number>;
}

const isPriced = (doc: MatchableDoc): doc is PricedDoc => doc.extractedAmount != null;
const currencyOf = (doc: MatchableDoc): string => doc.extractedCurrency || 'EUR';
const timeOf = (doc: MatchableDoc): number => new Date(doc.uploadDate).getTime() || 0;

export function matchBillsToProofs(docs: MatchableDoc[]): BillProofMatches {
  const bills = docs
    .filter(isPriced)
    .filter((d) => d.documentType !== 'proof' && d.extractedAmount > 0)
    .sort((a, b) => timeOf(a) - timeOf(b) || a.id - b.id);
  const proofs = docs.filter(isPriced).filter((d) => d.documentType === 'proof' && d.extractedAmount !== 0);

  const proofOfBill = new Map<number, number>(); // bill id -> proof id
  const billOfProof = new Map<number, number>(); // proof id -> bill id

  bills.forEach((bill) => {
    let best: { proof: PricedDoc; distance: number } | null = null;
    for (const proof of proofs) {
      if (billOfProof.has(proof.id)) continue;
      if (currencyOf(proof) !== currencyOf(bill)) continue;
      if (Math.abs(Math.abs(proof.extractedAmount) - bill.extractedAmount) >= CENT) continue;
      const distance = Math.abs(timeOf(proof) - timeOf(bill));
      if (!best || distance < best.distance || (distance === best.distance && proof.id < best.proof.id)) {
        best = { proof, distance };
      }
    }
    if (best) {
      proofOfBill.set(bill.id, best.proof.id);
      billOfProof.set(best.proof.id, bill.id);
    }
  });

  return { proofOfBill, billOfProof };
}
