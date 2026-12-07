// Writes vocabulary.json for the backend (classpath resource) and the frontend (CRA only imports from src/).
//
//   npm run generate          write both files
//   npm run generate -- --check   write nothing, exit 1 when a file is out of date (used in CI)
//
// The generated files are committed: the backend Docker image has no Node and the frontend image only sees
// frontend/, so nothing could generate them at image build time.
import fs from 'node:fs';
import path from 'node:path';
import { repoRoot } from './rdf.ts';
import { buildPermissions } from './permissions.ts';
import { buildVocabulary } from './vocabulary.ts';

export const targets = [
  path.join(repoRoot, 'backend', 'src', 'main', 'resources', 'vocabulary.json'),
  path.join(repoRoot, 'frontend', 'src', 'generated', 'vocabulary.json'),
];

export function render(): string {
  return JSON.stringify(buildVocabulary(), null, 2) + '\n';
}

const check = process.argv.includes('--check');
const vocabulary = render();
const outputs: [string, string][] = [
  ...targets.map((target): [string, string] => [target, vocabulary]),
  [path.join(repoRoot, 'knowledge', 'generated', 'permissions.json'), JSON.stringify(buildPermissions(), null, 2) + '\n'],
];
let outOfDate = 0;

for (const [target, expected] of outputs) {
  const relative = path.relative(repoRoot, target);
  const current = fs.existsSync(target) ? fs.readFileSync(target, 'utf8').replace(/\r\n/g, '\n') : null;
  if (check) {
    if (current !== expected) {
      console.error(`out of date: ${relative}`);
      outOfDate++;
    } else {
      console.log(`up to date:  ${relative}`);
    }
  } else {
    fs.mkdirSync(path.dirname(target), { recursive: true });
    fs.writeFileSync(target, expected, 'utf8');
    console.log(`written:     ${relative}  (${expected.length} bytes)`);
  }
}

if (check && outOfDate > 0) {
  console.error('Run `npm run generate` in knowledge/ and commit the result.');
  process.exit(1);
}
