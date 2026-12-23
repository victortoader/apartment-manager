// Reads the ontology and builds the object that is written to vocabulary.json.
// The generator is the only place that reads RDF: the backend and the frontend only see this JSON.
import { ask, byLanguage, iri, loadStore, objects, readList, select, text, type Store, type Term } from './rdf.ts';

export interface DocumentType {
  key: string;
  order: number;
  labels: Record<string, string>;
  definition: string;
  keywords: string[];
}

export interface BillType {
  key: string;
  order: number;
  apiValue: string;
  fallback: boolean;
  labels: Record<string, string>;
  definition: string;
  hints: string[];
}

export interface Currency {
  code: string;
  order: number;
  selectable: boolean;
  isDefault: boolean;
  aliases: string[];
  promptExampleOrder: number | null;
}

export interface RowStatus {
  key: string;
  labels: Record<string, string>;
}

export interface SignatureRole {
  key: string;
  apiValue: string;
  defaultOrder: number | null;
  labels: Record<string, string>;
}

export interface ApartmentStatus {
  key: string;
  messageKey: string;
  publicOrder: number;
  requiresDate: boolean;
  labels: Record<string, string>;
  publicLabels: Record<string, string>;
}

export interface ApartmentDocumentKind {
  key: string;
  messageKey: string;
  labels: Record<string, string>;
}

export interface Constraint {
  allowed?: string[];
  min?: number;
  required?: boolean;
  pattern?: string;
}

export interface Role {
  key: string;
  messageKey: string;
  mayHaveApartment: boolean;
  labels: Record<string, string>;
}

export interface ApplicationField {
  name: string;
  section: string;
  messageKey: string;
  type: string | null;
  onForm: boolean;
  contactRole: string | null;
  labels: Record<string, string>;
}

export interface Vocabulary {
  _generated: string;
  languages: string[];
  documentTypes: DocumentType[];
  billTypes: BillType[];
  currencies: Currency[];
  rowStatuses: RowStatus[];
  signatureRoles: SignatureRole[];
  pdfLabels: Record<string, Record<string, string>>;
  apartmentStatuses: ApartmentStatus[];
  apartmentDocumentKinds: ApartmentDocumentKind[];
  ticketStatuses: RowStatus[];
  applicationSections: RowStatus[];
  applicationFields: ApplicationField[];
  roles: Role[];
  rules: Record<string, number>;
  constraints: Record<string, Constraint>;
}

export const generatedNote =
  'Generated from knowledge/ontology/*.ttl by knowledge/generator/generate.ts. Do not edit; change the ontology and run `npm run generate` in knowledge/.';

const PREF_LABEL = 'http://www.w3.org/2004/02/skos/core#prefLabel';
const DEFINITION = 'http://www.w3.org/2004/02/skos/core#definition';

/** The individuals of a class with their :key and sh:order, in order. */
function individuals(store: Store, className: string): { subject: Term; order: number }[] {
  const rows = select(store, `SELECT ?s ?order WHERE { ?s a :${className} ; sh:order ?order }`);
  return rows
    .map((row) => ({ subject: row.get('s') as Term, order: Number((row.get('order') as Term).value) }))
    .sort((a, b) => a.order - b.order);
}

/** The same texts in the order of the app's languages, so the generated file does not depend on the store's internal order. */
function inLanguageOrder(texts: Record<string, string>, languages: string[]): Record<string, string> {
  const ordered: Record<string, string> = {};
  for (const language of languages) if (texts[language] !== undefined) ordered[language] = texts[language];
  for (const language of Object.keys(texts).sort()) if (!(language in ordered)) ordered[language] = texts[language]; // unsupported ones stay visible to verify
  return ordered;
}

function one(store: Store, subject: Term, predicate: string): string {
  const value = text(store, subject, predicate);
  if (value === undefined) throw new Error(`${subject.value} has no ${predicate}`);
  return value;
}

function list(store: Store, subject: Term, predicate: string): string[] {
  const head = objects(store, subject, predicate)[0];
  return head ? readList(store, head) : [];
}

/** The numbers of rules.ttl by key, in key order. */
function readRules(store: Store): Record<string, number> {
  const rows = select(store, 'SELECT ?key ?value WHERE { ?rule a :Rule ; :key ?key ; :value ?value } ORDER BY ?key');
  return Object.fromEntries(rows.map((row) => [(row.get('key') as Term).value, Number((row.get('value') as Term).value)]));
}

/** The property shapes of shapes.ttl: the allowed values (sh:class) or the minimum (sh:minInclusive) of each field. */
function readConstraints(store: Store): Record<string, Constraint> {
  const rows = select(store, `SELECT ?path ?class ?min ?in ?count ?pattern WHERE {
    ?shape a sh:NodeShape ; sh:property ?property . ?property sh:path ?path .
    OPTIONAL { ?property sh:class ?class } OPTIONAL { ?property sh:minInclusive ?min } OPTIONAL { ?property sh:in ?in } OPTIONAL { ?property sh:minCount ?count } OPTIONAL { ?property sh:pattern ?pattern }
  } ORDER BY ?path`);
  const constraints: Record<string, Constraint> = {};
  for (const row of rows) {
    const field = (row.get('path') as Term).value.split('#')[1];
    const type = row.get('class') as Term | undefined;
    const min = row.get('min') as Term | undefined;
    const constraint: Constraint = {};
    if (type) {
      constraint.allowed = select(store, `SELECT ?value WHERE {
        <${type.value}> :identifiedBy ?by . ?item a <${type.value}> ; ?by ?value ; sh:order ?order
      } ORDER BY ?order`).map((item) => (item.get('value') as Term).value);
    }
    if (min) constraint.min = Number(min.value);
    const values = row.get('in') as Term | undefined;
    if (values) constraint.allowed = readList(store, values);
    const count = row.get('count') as Term | undefined;
    if (count && Number(count.value) > 0) constraint.required = true;
    const pattern = row.get('pattern') as Term | undefined;
    if (pattern) constraint.pattern = pattern.value;
    constraints[field] = constraint;
  }
  return constraints;
}

export function buildVocabulary(): Vocabulary {
  const store = loadStore();

  const app = select(store, 'SELECT ?app WHERE { ?app a :Application }')[0]?.get('app') as Term;
  const languages = readList(store, objects(store, app, iri('languages'))[0]);

  const documentTypes = individuals(store, 'DocumentType').map(({ subject, order }) => ({
    key: one(store, subject, iri('key')),
    order,
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
    definition: one(store, subject, DEFINITION),
    keywords: list(store, subject, iri('keywords')),
  }));

  const billTypes = individuals(store, 'BillType').map(({ subject, order }) => ({
    key: one(store, subject, iri('key')),
    order,
    apiValue: one(store, subject, iri('apiValue')),
    fallback: ask(store, `ASK { <${subject.value}> a :FallbackBillType }`),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
    definition: one(store, subject, DEFINITION),
    hints: list(store, subject, iri('hints')),
  }));

  const flag = (subject: Term, predicate: string) => objects(store, subject, iri(predicate))[0]?.value === 'true';
  const currencies = individuals(store, 'Currency').map(({ subject, order }) => {
    const example = objects(store, subject, iri('promptExampleOrder'))[0];
    return {
      code: one(store, subject, iri('code')),
      order,
      selectable: flag(subject, 'selectable'),
      isDefault: flag(subject, 'isDefault'),
      aliases: objects(store, subject, iri('alias')).map((alias) => alias.value).sort(),
      promptExampleOrder: example ? Number(example.value) : null,
    };
  });

  const rowStatuses = individuals(store, 'RowStatus').map(({ subject }) => ({
    key: one(store, subject, iri('key')),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
  }));

  const signatureRoles = individuals(store, 'SignatureRole').map(({ subject }) => {
    const preset = objects(store, subject, iri('defaultOrder'))[0];
    return {
      key: one(store, subject, iri('key')),
      apiValue: one(store, subject, iri('apiValue')),
      defaultOrder: preset ? Number(preset.value) : null,
      labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
    };
  });

  const pdfLabels = Object.fromEntries(individuals(store, 'PdfLabel').map(({ subject }) => [
    one(store, subject, iri('key')),
    inLanguageOrder(byLanguage(store, subject, iri('pdfLabel')), languages),
  ]));

  const apartmentStatuses = individuals(store, 'ApartmentStatus').map(({ subject }) => ({
    key: one(store, subject, iri('key')),
    messageKey: one(store, subject, iri('messageKey')),
    publicOrder: Number(one(store, subject, iri('publicOrder'))),
    requiresDate: flag(subject, 'requiresDate'),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
    publicLabels: inLanguageOrder(byLanguage(store, subject, iri('publicLabel')), languages),
  }));

  const apartmentDocumentKinds = individuals(store, 'ApartmentDocumentKind').map(({ subject }) => ({
    key: one(store, subject, iri('key')),
    messageKey: one(store, subject, iri('messageKey')),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
  }));

  const ticketStatuses = individuals(store, 'TicketStatus').map(({ subject }) => ({
    key: one(store, subject, iri('key')),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
  }));

  const applicationSections = individuals(store, 'ApplicationSection').map(({ subject }) => ({
    key: one(store, subject, iri('key')),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
  }));

  const optional = (subject: Term, predicate: string) => objects(store, subject, iri(predicate))[0]?.value ?? null;
  const applicationFields = individuals(store, 'ApplicationField').map(({ subject }) => ({
    name: one(store, subject, iri('key')),
    section: one(store, objects(store, subject, iri('section'))[0], iri('key')),
    messageKey: one(store, subject, iri('messageKey')),
    type: optional(subject, 'inputType'),
    onForm: optional(subject, 'onForm') !== 'false',
    contactRole: optional(subject, 'contactRole'),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
  }));

  const roles = individuals(store, 'Role').map(({ subject }) => ({
    key: one(store, subject, iri('key')),
    messageKey: one(store, subject, iri('messageKey')),
    mayHaveApartment: flag(subject, 'mayHaveApartment'),
    labels: inLanguageOrder(byLanguage(store, subject, PREF_LABEL), languages),
  }));

  return {
    _generated: generatedNote,
    languages,
    documentTypes,
    billTypes,
    currencies,
    rowStatuses,
    signatureRoles,
    pdfLabels,
    apartmentStatuses,
    apartmentDocumentKinds,
    ticketStatuses,
    applicationSections,
    applicationFields,
    roles,
    rules: readRules(store),
    constraints: readConstraints(store),
  };
}
