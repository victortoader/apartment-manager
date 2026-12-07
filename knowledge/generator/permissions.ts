// Reads the permission table (ontology/permissions.ttl). It is written to knowledge/generated/permissions.json,
// which only the backend's RoutePermissionsTest reads: the app neither ships nor obeys it.
import { loadStore, select, type Term } from './rdf.ts';

export interface Route {
  method: string;
  path: string;
  access: string;
  refusal: string;
}

export function buildPermissions(): { _generated: string; routes: Route[] } {
  const rows = select(loadStore(), `SELECT ?method ?path ?access ?refusal WHERE {
    ?route a :Route ; :method ?method ; :path ?path ; :access/:key ?access .
    OPTIONAL { ?route :refusal ?refusal }
  } ORDER BY ?path ?method`);
  const value = (row: Map<string, Term>, name: string) => (row.get(name) as Term | undefined)?.value;
  return {
    _generated: 'Generated from knowledge/ontology/permissions.ttl by `npm run generate`. Do not edit.',
    routes: rows.map((row) => ({
      method: value(row, 'method')!,
      path: value(row, 'path')!,
      access: value(row, 'access')!,
      refusal: value(row, 'refusal') ?? '403',
    })),
  };
}
