// Loads the ontology (Turtle) into an Oxigraph store and offers the few helpers the generator needs.
// Same idea as the reference repo's generator/rdf.ts: Turtle in, RDFS closure, SPARQL out.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import oxigraph from 'oxigraph';

const { Store, namedNode } = oxigraph;

export const NS = 'https://apartment-manager.example/vocab#';
const RDF = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#';

const here = path.dirname(fileURLToPath(import.meta.url));
export const repoRoot = path.resolve(here, '..', '..');
export const ontologyDir = path.resolve(here, '..', 'ontology');
export const ontologyFiles = ['vocab.ttl', 'billing.ttl', 'protocol.ttl', 'apartment.ttl', 'ticket.ttl', 'application.ttl', 'user.ttl', 'permissions.ttl', 'rules.ttl', 'shapes.ttl'];

export const prefixes = `
PREFIX :     <${NS}>
PREFIX rdf:  <${RDF}>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
PREFIX skos: <http://www.w3.org/2004/02/skos/core#>
PREFIX sh:   <http://www.w3.org/ns/shacl#>
PREFIX dcterms: <http://purl.org/dc/terms/>
`;

export type Term = { termType: string; value: string; language?: string };
export type Store = InstanceType<typeof Store>;

export function loadStore(): Store {
  const store = new Store();
  for (const file of ontologyFiles) {
    store.load(fs.readFileSync(path.join(ontologyDir, file), 'utf8'), { format: 'text/turtle', base_iri: NS });
  }
  // RDFS closure: what is a :FallbackBillType is also a :BillType.
  store.update(`${prefixes} INSERT { ?s a ?super } WHERE { ?s a/rdfs:subClassOf+ ?super }`);
  return store;
}

/** The rows of a SELECT query. */
export function select(store: Store, sparql: string): Map<string, Term>[] {
  return store.query(prefixes + sparql) as Map<string, Term>[];
}

export function ask(store: Store, sparql: string): boolean {
  return store.query(prefixes + sparql) as boolean;
}

/** Every object of subject --predicate--> ?o. */
export function objects(store: Store, subject: Term, predicate: string): Term[] {
  return store.match(subject as never, namedNode(predicate), null, null).map((quad: { object: Term }) => quad.object);
}

/** The texts of a predicate by language tag, e.g. { en: 'Bill', de: 'Rechnung' }. */
export function byLanguage(store: Store, subject: Term, predicate: string): Record<string, string> {
  const result: Record<string, string> = {};
  for (const literal of objects(store, subject, predicate)) {
    if (literal.language) result[literal.language] = literal.value;
  }
  return result;
}

/** The text of a predicate in one language (or the single plain literal). */
export function text(store: Store, subject: Term, predicate: string, language = 'en'): string | undefined {
  const all = objects(store, subject, predicate);
  return (all.find((o) => o.language === language) ?? all[0])?.value;
}

/** The items of an RDF list (an ordered collection) starting at head, as plain strings. */
export function readList(store: Store, head: Term): string[] {
  const items: string[] = [];
  let node: Term | undefined = head;
  while (node && node.value !== `${RDF}nil`) {
    const first = objects(store, node, `${RDF}first`)[0];
    if (!first) throw new Error(`broken RDF list at ${node.value}`);
    items.push(first.value);
    node = objects(store, node, `${RDF}rest`)[0];
  }
  return items;
}

export const iri = (local: string): string => `${NS}${local}`;
export { namedNode };
