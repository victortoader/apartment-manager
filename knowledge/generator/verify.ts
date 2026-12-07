// Checks that the ontology is complete and consistent. Same spirit as the reference repo's `bun run verify`:
// a finding is a model that would make the app wrong, so the exit code is 1.
import fs from 'node:fs';
import path from 'node:path';
import { loadStore, repoRoot, select, type Term } from './rdf.ts';
import { buildPermissions } from './permissions.ts';
import { buildVocabulary } from './vocabulary.ts';

const vocabulary = buildVocabulary();
const findings: string[] = [];
const fail = (message: string) => findings.push(message);

const duplicates = (values: (string | number)[]) => values.filter((value, index) => values.indexOf(value) !== index);

// every user-visible word exists in every language
for (const [kind, items] of [['document type', vocabulary.documentTypes], ['bill type', vocabulary.billTypes]] as const) {
  for (const item of items) {
    for (const language of vocabulary.languages) {
      if (!item.labels[language]?.trim()) fail(`${kind} "${item.key}" has no label in "${language}"`);
    }
    const unknown = Object.keys(item.labels).filter((language) => !vocabulary.languages.includes(language));
    if (unknown.length) fail(`${kind} "${item.key}" has labels in languages the app does not support: ${unknown.join(', ')}`);
    if (!item.definition.trim()) fail(`${kind} "${item.key}" has no definition`);
  }
}

// keys and stored values are unique, and the keys code depends on are present
for (const [kind, keys] of [
  ['document type key', vocabulary.documentTypes.map((d) => d.key)],
  ['bill type key', vocabulary.billTypes.map((b) => b.key)],
  ['bill type apiValue', vocabulary.billTypes.map((b) => b.apiValue)],
  ['currency code', vocabulary.currencies.map((c) => c.code)],
  ['currency example order', vocabulary.currencies.map((c) => c.promptExampleOrder).filter((o): o is number => o !== null)],
] as const) {
  for (const duplicate of duplicates([...keys])) fail(`duplicate ${kind}: ${duplicate}`);
}
for (const required of ['bill', 'proof']) {
  if (!vocabulary.documentTypes.some((d) => d.key === required)) fail(`document type "${required}" is missing; the matching and the prompt depend on it`);
}
for (const documentType of vocabulary.documentTypes) {
  if (!documentType.keywords.length) fail(`document type "${documentType.key}" has no keywords for the model`);
}
for (const billType of vocabulary.billTypes) {
  if (!billType.hints.length) fail(`bill type "${billType.key}" has no hints for the model`);
  if (!/^[a-z]+$/.test(billType.key)) fail(`bill type key "${billType.key}" must be lower-case letters`);
}

// exactly one fallback bill type and one default currency
const fallbacks = vocabulary.billTypes.filter((b) => b.fallback);
if (fallbacks.length !== 1) fail(`expected exactly one fallback bill type, found ${fallbacks.length}`);
const defaults = vocabulary.currencies.filter((c) => c.isDefault);
if (defaults.length !== 1) fail(`expected exactly one default currency, found ${defaults.length}`);

// currencies: ISO shape, aliases do not collide with codes
const codes = vocabulary.currencies.map((c) => c.code);
for (const currency of vocabulary.currencies) {
  if (!/^[A-Z]{3}$/.test(currency.code)) fail(`currency code "${currency.code}" is not an ISO 4217 code`);
  for (const alias of currency.aliases) {
    if (codes.includes(alias)) fail(`alias "${alias}" of ${currency.code} is also a currency code`);
  }
}
if (!vocabulary.currencies.some((c) => c.promptExampleOrder !== null)) fail('no currency is given to the model as an example');

// handover protocol: complete in every language, printable, and what the PDF layout expects
const translated: [string, Record<string, string>][] = [
  ...vocabulary.rowStatuses.map((s): [string, Record<string, string>] => [`row status "${s.key}"`, s.labels]),
  ...vocabulary.signatureRoles.map((r): [string, Record<string, string>] => [`signature role "${r.key}"`, r.labels]),
  ...Object.entries(vocabulary.pdfLabels).map(([key, labels]): [string, Record<string, string>] => [`PDF label "${key}"`, labels]),
];
translated.push(
  ...vocabulary.apartmentStatuses.map((s): [string, Record<string, string>] => [`apartment status "${s.key}"`, s.labels]),
  ...vocabulary.apartmentStatuses.map((s): [string, Record<string, string>] => [`public words of "${s.key}"`, s.publicLabels]),
  ...vocabulary.apartmentDocumentKinds.map((k): [string, Record<string, string>] => [`document kind "${k.key}"`, k.labels]),
);
for (const field of ['apartmentStatus', 'documentKind', 'documentExtension']) {
  if (!vocabulary.constraints[field]?.allowed?.length) fail(`constraint on "${field}" has no allowed values`);
}
for (const field of ['price', 'rooms', 'area']) {
  if (vocabulary.constraints[field]?.min === undefined) fail(`constraint on "${field}" has no minimum`);
}
translated.push(...vocabulary.ticketStatuses.map((s): [string, Record<string, string>] => [`ticket status "${s.key}"`, s.labels]));
if (!vocabulary.constraints.ticketStatus?.allowed?.length) fail('constraint on "ticketStatus" has no allowed values');
if (!vocabulary.constraints.ticketTitle?.required) fail('constraint "ticketTitle" is not marked as required');
translated.push(
  ...vocabulary.applicationSections.map((s): [string, Record<string, string>] => [`application section "${s.key}"`, s.labels]),
  ...vocabulary.applicationFields.map((f): [string, Record<string, string>] => [`application field "${f.name}"`, f.labels]),
);
for (const duplicate of duplicates(vocabulary.applicationFields.map((f) => f.name))) fail(`duplicate application field name: ${duplicate}`);
for (const duplicate of duplicates(vocabulary.applicationFields.map((f) => f.messageKey))) fail(`duplicate application messageKey: ${duplicate}`);
for (const field of vocabulary.applicationFields) {
  if (!vocabulary.applicationSections.some((s) => s.key === field.section)) fail(`field "${field.name}" is in an unknown section`);
}
for (const role of ['firstName', 'lastName', 'email', 'mobilePhone', 'privatePhone']) {
  if (vocabulary.applicationFields.filter((f) => f.contactRole === role && f.onForm).length !== 1) fail(`exactly one field on the form must have the contact role "${role}"`);
}
for (const field of ['applicantName', 'applicantEmail', 'applicationFile']) {
  if (!vocabulary.constraints[field]?.required) fail(`constraint "${field}" is not marked as required`);
}
if (!vocabulary.constraints.applicantEmail?.pattern) fail('constraint "applicantEmail" has no pattern');
translated.push(...vocabulary.roles.map((r): [string, Record<string, string>] => [`role "${r.key}"`, r.labels]));
if (!vocabulary.roles.some((r) => r.mayHaveApartment)) fail('no role can be given an apartment');
for (const field of ['userName', 'userPassword']) {
  if (!vocabulary.constraints[field]?.required) fail(`constraint "${field}" is not marked as required`);
}
if (!vocabulary.constraints.userRole?.allowed?.length) fail('constraint on "userRole" has no allowed values');
const routes = buildPermissions().routes;
for (const duplicate of duplicates(routes.map((r) => `${r.method} ${r.path}`))) fail(`route listed twice or with two accesses: ${duplicate}`);
const declared = select(loadStore(), 'SELECT (COUNT(?r) AS ?n) WHERE { ?r a :Route }')[0].get('n') as Term;
if (Number(declared.value) !== routes.length) fail('a route lacks its method, path or a known access');
if (!vocabulary.constraints.applicationExtension?.allowed?.length) fail('constraint on "applicationExtension" has no allowed values');
for (const field of ['contactName', 'contactValue', 'noteContent']) {
  if (!vocabulary.constraints[field]?.required) fail(`constraint "${field}" is not marked as required`);
}
for (const [name, labels] of translated) {
  for (const language of vocabulary.languages) if (!labels[language]?.trim()) fail(`${name} has no text in "${language}"`);
}
for (const [key, labels] of Object.entries(vocabulary.pdfLabels)) {
  for (const [language, label] of Object.entries(labels)) {
    if ([...label].some((c) => c.charCodeAt(0) > 255)) fail(`PDF label "${key}" in "${language}" has a character the PDF font cannot print`);
  }
}
const statusKeys = vocabulary.rowStatuses.map((s) => s.key).join(',');
if (statusKeys !== 'new,normal,defect,missing') fail(`the PDF table has the columns new, normal, defect, missing; found ${statusKeys}`);
for (const key of statusKeys.split(',')) if (!vocabulary.pdfLabels[key]) fail(`row status "${key}" has no PDF label for its column`);
for (const duplicate of duplicates(vocabulary.signatureRoles.map((r) => r.apiValue))) fail(`duplicate signature role apiValue: ${duplicate}`);
if (!vocabulary.signatureRoles.some((r) => r.defaultOrder !== null)) fail('a new protocol would start without any signature');
if (!vocabulary.constraints.rowStatus?.allowed?.length) fail('constraint on "rowStatus" has no allowed values');

// rules: every one the code reads is there, explained and sourced; thresholds are in a sensible order
const requiredRules = [
  'matchTolerance', 'matchBillAmountAbove', 'matchProofAmountOtherThan', 'typeConfirmedFrom',
  'confidenceWhenMissing', 'confidenceCapWithoutAmount', 'confidenceHighFrom', 'confidenceMediumFrom', 'pdfLabelMaxLength', 'ticketPhotoLimit',
];
for (const key of requiredRules) {
  if (!Number.isFinite(vocabulary.rules[key])) fail(`rule "${key}" is missing or has no number`);
}
for (const key of Object.keys(vocabulary.rules)) {
  if (!requiredRules.includes(key)) fail(`rule "${key}" is not read by any code`);
}
if (vocabulary.rules.confidenceMediumFrom >= vocabulary.rules.confidenceHighFrom) fail('confidenceMediumFrom must be below confidenceHighFrom');

const store = loadStore();
for (const row of select(store, `SELECT ?rule WHERE { ?rule a :Rule .
  FILTER (NOT EXISTS { ?rule rdfs:comment ?c } || NOT EXISTS { ?rule dcterms:source ?s }) }`)) {
  fail(`rule ${(row.get('rule') as Term).value} lacks an explanation or a source`);
}

// shapes: only the SHACL the generator understands, and every field the backend checks
const understood = ['NodeShape', 'property', 'path', 'class', 'in', 'minInclusive', 'minCount', 'pattern', 'order'];
for (const row of select(store, `SELECT DISTINCT ?term WHERE {
  { ?s ?term ?o } UNION { ?s a ?term }
  FILTER (STRSTARTS(STR(?term), "http://www.w3.org/ns/shacl#")) }`)) {
  const term = (row.get('term') as Term).value.split('#')[1];
  if (!understood.includes(term)) fail(`sh:${term} is not understood by the generator, so it would be ignored`);
}
for (const field of ['documentType', 'billType', 'currency']) {
  if (!vocabulary.constraints[field]?.allowed?.length) fail(`constraint on "${field}" has no allowed values`);
}
if (vocabulary.constraints.amount?.min === undefined) fail('constraint on "amount" has no minimum');

// the generated labels must not also be hand-kept in a locale file: two sources would drift again
const generatedPaths: string[][] = [
  ['paidBills', 'billTypes'], ['paidBills', 'documentTypes'], ['inspection', 'pdf'],
  ...vocabulary.rowStatuses.map((s) => ['inspection', s.key]),
  ['tickets', 'status'], ['application', 'section'],
  ...vocabulary.roles.map((r) => ['userManagement', r.messageKey]),
  ...vocabulary.applicationFields.map((f) => ['application', ...f.messageKey.split('.')]),
  ...vocabulary.apartmentStatuses.map((s) => ['apartmentList', 'status', s.key]),
  ...vocabulary.apartmentStatuses.map((s) => ['presentationList', s.messageKey]),
  ...vocabulary.apartmentDocumentKinds.map((k) => ['detail', k.messageKey]),
  ...vocabulary.signatureRoles.map((r) => ['inspection', `role${r.key[0].toUpperCase()}${r.key.slice(1)}`]),
];
for (const language of vocabulary.languages) {
  const file = path.join(repoRoot, 'frontend', 'src', 'locales', `${language}.json`);
  const locale = JSON.parse(fs.readFileSync(file, 'utf8'));
  for (const generatedPath of generatedPaths) {
    if (generatedPath.reduce((node, part) => node?.[part], locale) !== undefined) {
      fail(`${language}.json still defines ${generatedPath.join('.')}, which is generated from the ontology`);
    }
  }
}

console.log('document types:', vocabulary.documentTypes.map((d) => d.key).join(', '));
console.log('bill types:    ', vocabulary.billTypes.map((b) => `${b.key}${b.fallback ? ' (fallback)' : ''}`).join(', '));
console.log('currencies:    ', vocabulary.currencies.map((c) => c.code).join(', '));
console.log('languages:     ', vocabulary.languages.join(', '));
console.log('rules:         ', Object.entries(vocabulary.rules).map(([key, value]) => `${key}=${value}`).join(', '));
console.log('constraints:   ', Object.keys(vocabulary.constraints).join(', '));
if (findings.length) {
  console.error(`\n${findings.length} finding(s):`);
  for (const finding of findings) console.error(`  - ${finding}`);
  process.exit(1);
}
console.log('\nOK: no findings.');
