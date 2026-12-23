# knowledge/: the vocabulary of the app as an ontology

The words the app is built from (what kinds of billing document exist, what a bill can be for, which currencies,
the numbers behind matching and confidence, and what a person may send) used to be copied by hand into the backend, the
frontend, five locale files and the prompt for the model. Here they are written **once**, as an ontology in
[Turtle](https://www.w3.org/TR/turtle/), and a generator turns that into JSON that both sides read.

The approach is taken from [software-that-knows](https://github.com/almilo/software-that-knows): the ontology
is hand-written, the generator reads it with SPARQL and writes JSON, the JSON is committed, and the app never sees RDF.

```
knowledge/
  ontology/vocab.ttl      the kinds of things (classes) and their properties
  ontology/billing.ttl    the facts: document types, bill types, currencies, UI languages
  ontology/protocol.ttl   handover protocol: row statuses, signature roles, the words printed in the PDF
  ontology/apartment.ttl  apartment statuses and apartment document kinds
  ontology/ticket.ttl     ticket statuses
  ontology/application.ttl the rental application form: sections and fields
  ontology/user.ttl       the roles
  ontology/permissions.ttl who may call each route (described and tested, not enforced from here)
  generated/permissions.json read only by RoutePermissionsTest
  ontology/rules.ttl      the numbers the behaviour depends on, each with an explanation and the code that obeys it
  ontology/shapes.ttl     SHACL: what a person may send (the backend answers 400 otherwise)
  cases/billing.json      examples that the backend and frontend tests run
  generator/rdf.ts        loads the Turtle into Oxigraph, adds the RDFS closure, small helpers
  generator/vocabulary.ts SPARQL -> the object that becomes vocabulary.json (words, rules, constraints)
  generator/generate.ts   writes the JSON (and checks it with --check)
  generator/verify.ts     completeness and consistency checks
```

## Generated files (committed, never edited by hand)

- `backend/src/main/resources/vocabulary.json`, read by `knowledge/Vocabulary.java` (backend package `com.apartmentmanager.knowledge`)
- `frontend/src/generated/vocabulary.json`, read by `src/vocabulary.js` (Create React App only imports from `src/`)

They are committed because the Docker images have no Node step: the backend image does not contain `frontend/` or
Node, and the frontend image only sees `frontend/`.

## Commands (from `knowledge/`)

```bash
npm ci               # once
npm run generate     # ontology -> both vocabulary.json files
npm run verify       # every word in every language, unique keys, one fallback, no hand-kept copy in a locale file
npm run generate -- --check   # exit 1 when a generated file is out of date (CI runs this and verify)
```

## What lives where

| In the ontology (facts) | In the code (behaviour) |
|---|---|
| what a bill and a proof look like, in five languages | what to do with a bill or a proof (matching, balances) |
| each bill type: key, the string stored in the database, labels, the words that identify it | the instructions to the model: amount due or amount paid, "a paid invoice is still a bill", JSON only |
| currencies, their order, their aliases (LEI = RON), the default | which exchange rate to use |
| matching tolerance, confidence thresholds | the pairing order, month grouping, conversion to EUR |
| allowed document types, bill types, currencies; minimum amount | who may send them (permissions) |

Two names for a bill type: the **key** (`maintenance`) is what code and prompt use and never changes; the
**`apiValue`** (`Monthly Maintenance Fee`) is the string persisted in `bill_payments.bill_type`. Changing an
`apiValue` would orphan existing rows, so don't.

## How to...

**Add a bill type.** Add an individual to `ontology/billing.ttl` (`a :BillType`, `:key`, `:apiValue`, `sh:order`, a
`skos:prefLabel` in each of the five languages, a `skos:definition`, `:hints`), then `npm run verify` and
`npm run generate`, and commit both JSON files. The prompt, the stored string, the labels and the upload constraint follow; no code or
locale file changes. Tests do need updating: `VocabularyTest` pins the prompt (`golden-bill-prompt.txt`) and the lists, so
that such a change is deliberate. The same holds for editing a hint or keyword, or adding a currency or language.

**Add a currency.** Add an individual `a :Currency` with `:code`, `sh:order` (picker order), `:selectable true`;
optionally `:alias` and `:promptExampleOrder`.

**Add a language.** Add it to `:languages` in `billing.ttl` and add the label in every individual (`verify` lists
what is missing). The locale JSON file and `i18n.js` are still needed for the rest of the UI.

**Change a rule.** Edit its `:value` in `ontology/rules.ttl`, adjust `cases/billing.json`, run `npm run verify` and
`npm run generate`. A new rule also needs the code that reads it and its key in `verify.ts`.

**Constraints.** Oxigraph does not validate SHACL: the generator reads only `sh:path`, `sh:class` and
`sh:minInclusive`, `sh:in`, `sh:minCount` and `sh:pattern`, and `verify` fails on any other term. The checks themselves are in
the controllers, `InspectionService`, `UserService` and `ApartmentConstraints`.

**Change a protocol word.** Edit `:pdfLabel` (printed) or `skos:prefLabel` (screen) in `ontology/protocol.ttl`, then
`npm run verify` and `npm run generate`. Printed words must stay within the PDF font (no `ș`, `ț`); `verify` checks it.

**Add an application field.** Add an individual `a :ApplicationField` with `:key` (the name the answer is stored
under), `:section`, `:messageKey`, `sh:order` and five labels. The form and the review screen follow.

**Add or change an endpoint.** Add its row to `ontology/permissions.ttl`, run `npm run generate`, then the backend
tests: `RoutePermissionsTest` calls every route as anonymous, owner, admin, the tenant of the apartment and another
tenant.

## Differences from the reference repo

There the generated JSON drives a decision app (questions, rules, a recommendation) and `bun run verify` checks every
possible situation. Here it holds vocabulary, thresholds and input constraints; the algorithms stay in code, so `verify` checks completeness
and consistency, and behaviour is covered by the shared cases.
Both use Oxigraph (RDF store with SPARQL), plain Turtle, and a generator that is the only place that reads RDF.
