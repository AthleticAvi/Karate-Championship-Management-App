// Keeps the workflow generic: no project term anywhere in it, and no stack term outside the
// technology folders.
//
// A word list only catches known terms. It reduces the risk of a leak and proves nothing more.
//
// Run from the project root:
//   node context/tools/terms.ts
//   node context/tools/terms.ts --project-terms "acme,widget"   (overrides the manifest)
// Exits 1 when a term is found.

import { join } from "node:path";
import {
  README,
  WORKFLOW,
  isDirectory,
  isTechnologyFile,
  markdownUnder,
  read,
  rel,
  settings,
} from "./lib.ts";

/**
 * Stack names that may appear only inside the technology folders. Extend as stacks arrive. A name
 * that is also an everyday word stays off the list ("react", as in "others react to it").
 */
export const STACK_TERMS = [
  "java",
  "spring",
  "spring boot",
  "maven",
  "mongodb",
  "junit",
  "mockito",
  "testcontainers",
  "archunit",
  "checkstyle",
  "spotless",
  "python",
  "ffmpeg",
  "typescript",
  "vite",
  "vitest",
  "eslint",
  "prettier",
  "playwright",
  "stryker",
];

/** The terms found in the text, matched as whole words. */
export function found(terms: string[], text: string): string[] {
  return terms.filter((term) => {
    const escaped = term.toLowerCase().replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    return new RegExp(`(?<![\\w])${escaped}(?![\\w])`).test(text);
  });
}

/** Lower-cased text, without the workflow README's generated catalogue of technology paths. */
function generic(path: string, readme: string): string {
  const text = read(path).toLowerCase();
  if (path !== readme) {
    return text;
  }
  const start = text.indexOf("## catalogue");
  if (start < 0) {
    return text;
  }
  const end = text.indexOf("## [", start);
  return text.substring(0, start) + (end < 0 ? "" : text.substring(end));
}

/** Every project or stack term the workflow names where it must not. */
export function termProblems(root: string, projectTerms: string[]): string[] {
  const workflow = join(root, WORKFLOW);
  const readme = join(workflow, README);
  const problems: string[] = [];
  for (const path of markdownUnder(workflow)) {
    const relative = rel(workflow, path);
    const text = generic(path, readme);
    for (const term of found(projectTerms, text)) {
      problems.push(`${relative}: names the project term '${term}'`);
    }
    if (!isTechnologyFile(relative)) {
      for (const term of found(STACK_TERMS, text)) {
        problems.push(`${relative}: names the stack term '${term}' outside a technology folder`);
      }
    }
  }
  return problems;
}

function main(): void {
  const root = process.cwd();
  if (!isDirectory(join(root, WORKFLOW))) {
    console.log(`run from the project root: ${WORKFLOW} not found`);
    process.exit(1);
  }
  const config = settings(root, process.argv.slice(2));
  const problems = termProblems(root, config.projectTerms);
  problems.forEach((problem) => console.log(problem));
  process.exit(problems.length > 0 ? 1 : 0);
}

if (import.meta.main) {
  main();
}
