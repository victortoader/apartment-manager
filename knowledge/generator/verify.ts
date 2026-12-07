// Checks that the ontology is complete and consistent. Same spirit as the reference repo's `bun run verify`:
// a finding is a model that would make the app wrong, so the exit code is 1.
import fs from 'node:fs';
import path from 'node:path';
import { loadStore, repoRoot, select, type Term } from './rdf.ts';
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

// rules: every one the code reads is there, explained and sourced; thresholds are in a sensible order
const requiredRules = [
  'matchTolerance', 'matchBillAmountAbove', 'matchProofAmountOtherThan', 'typeConfirmedFrom',
  'confidenceWhenMissing', 'confidenceCapWithoutAmount', 'confidenceHighFrom', 'confidenceMediumFrom',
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
const understood = ['NodeShape', 'property', 'path', 'class', 'minInclusive', 'order'];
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
const generatedPaths: string[][] = [['paidBills', 'billTypes'], ['paidBills', 'documentTypes']];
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
