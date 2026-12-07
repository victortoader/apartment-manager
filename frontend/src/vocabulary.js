// The vocabulary of billing documents (document types, bill types, currencies, rules, constraints), as generated from the ontology in
// knowledge/ontology/ into ./generated/vocabulary.json. Do not copy these values anywhere else: change the
// ontology and run `npm run generate` in knowledge/.
import vocabulary from './generated/vocabulary.json';

export const documentTypes = vocabulary.documentTypes;
export const billTypes = vocabulary.billTypes;
export const currencies = vocabulary.currencies;
export const rules = vocabulary.rules;
export const constraints = vocabulary.constraints;

/** The currencies the user can pick when correcting an amount, in picker order. */
export const selectableCurrencies = currencies.filter((currency) => currency.selectable);

/** The currency assumed when a document names none. */
export const defaultCurrency = currencies.find((currency) => currency.isDefault).code;

const fallbackBillType = billTypes.find((billType) => billType.fallback);

/** The key of the stored bill type string (BillPayment.billType); unknown or legacy strings fall back to "other". */
export function billTypeKeyOf(apiValue) {
  return (billTypes.find((billType) => billType.apiValue === apiValue) || fallbackBillType).key;
}

/** The generated labels in the shape i18next uses, for one language: paidBills.billTypes.<key> and so on. */
export function vocabularyTranslations(language) {
  const labelsOf = (items) => Object.fromEntries(items.map((item) => [item.key, item.labels[language]]));
  return {
    paidBills: {
      billTypes: labelsOf(billTypes),
      documentTypes: labelsOf(documentTypes),
    },
  };
}
