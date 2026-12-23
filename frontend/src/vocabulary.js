// The vocabulary of billing documents (document types, bill types, currencies, rules, constraints), as generated from the ontology in
// knowledge/ontology/ into ./generated/vocabulary.json. Do not copy these values anywhere else: change the
// ontology and run `npm run generate` in knowledge/.
import vocabulary from './generated/vocabulary.json';

export const documentTypes = vocabulary.documentTypes;
export const billTypes = vocabulary.billTypes;
export const currencies = vocabulary.currencies;
export const rowStatuses = vocabulary.rowStatuses;
export const signatureRoles = vocabulary.signatureRoles;
export const pdfLabelKeys = Object.keys(vocabulary.pdfLabels);
export const apartmentStatuses = vocabulary.apartmentStatuses;
/** The same statuses in the order of the public presentation page's picker. */
export const publicApartmentStatuses = [...apartmentStatuses].sort((a, b) => a.publicOrder - b.publicOrder);
export const apartmentDocumentKinds = vocabulary.apartmentDocumentKinds;
export const ticketStatuses = vocabulary.ticketStatuses;
export const applicationSections = vocabulary.applicationSections;
export const applicationFields = vocabulary.applicationFields;
/** The stored name of the field each part of the applicant's contact details is taken from. */
export const applicationContactFields = Object.fromEntries(
  applicationFields.filter((field) => field.contactRole).map((field) => [field.contactRole, field.name])
);
export const roles = vocabulary.roles;
export const rules = vocabulary.rules;

/** The signatures a new handover protocol starts with, as the JSON text the inspection stores. */
export const defaultSignaturesJson = () => JSON.stringify(
  signatureRoles
    .filter((role) => role.defaultOrder !== null)
    .sort((a, b) => a.defaultOrder - b.defaultOrder)
    .map((role) => ({ role: role.apiValue, name: '', city: '', signature: '' }))
);

/** An empty signature in the first offered role. */
export const emptySignature = () => ({ role: signatureRoles[0].apiValue, name: '', city: '', signature: '' });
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
  const textOf = (items, keyOf) => Object.fromEntries(items.map((item) => [keyOf(item), item.labels[language]]));
  const byMessageKey = (items, labels) => Object.fromEntries(items.map((item) => [item.messageKey, item[labels][language]]));
  // application.section.<key> and application.<group>.<field>
  const application = { section: textOf(applicationSections, (section) => section.key) };
  applicationFields.forEach((field) => {
    const [group, key] = field.messageKey.split('.');
    application[group] = { ...application[group], [key]: field.labels[language] };
  });
  return {
    userManagement: Object.fromEntries(roles.map((role) => [role.messageKey, role.labels[language]])),
    application,
    tickets: { status: textOf(ticketStatuses, (status) => status.key) },
    apartmentList: { status: textOf(apartmentStatuses, (status) => status.key) },
    presentationList: byMessageKey(apartmentStatuses, 'publicLabels'),
    detail: byMessageKey(apartmentDocumentKinds, 'labels'),
    inspection: {
      ...textOf(rowStatuses, (status) => status.key),
      ...textOf(signatureRoles, (role) => `role${role.key[0].toUpperCase()}${role.key.slice(1)}`),
      pdf: Object.fromEntries(Object.entries(vocabulary.pdfLabels).map(([key, labels]) => [key, labels[language]])),
    },
    paidBills: {
      billTypes: labelsOf(billTypes),
      documentTypes: labelsOf(documentTypes),
    },
  };
}
