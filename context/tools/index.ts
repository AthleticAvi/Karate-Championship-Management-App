// Generates the indexes agents grep, and checks the structure of the workflow and the docs.
//
// Every indexed file gets a `## Index` built from its `## [tag] Title` headings, and the
// workflow README also gets a `## Catalogue` of every workflow file with its tags.
//
// Run from the project root:
//   node context/tools/index.ts           regenerate indexes, then report problems
//   node context/tools/index.ts --check   change nothing; fail on a stale index or a problem
// Exits 1 when anything is wrong.

import { existsSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import {
  type Manifest,
  README,
  ROOT_DOCS,
  ROUTER,
  TECHNOLOGY_CATEGORIES,
  TEMPLATE,
  WORKFLOW,
  directories,
  isDirectory,
  isTechnologyFile,
  markdownUnder,
  read,
  rel,
  settings,
  write,
} from "./lib.ts";

const FENCE = "```";
const EM_DASH = "—";
const PLAIN_HEADINGS = new Set(["## Index", "## Catalogue"]);
const SECTION = /^## \[([a-z0-9-]+)\] (.+)$/;
const DOC_PATH = /`([A-Za-z0-9_./-]+\.md)`/g;
const TAG_REFERENCE = /`\[([a-z0-9-]+)\]` in\s+`([A-Za-z0-9_./-]+\.md)`/g;

/** The `## ` heading lines outside code fences. */
function headings(text: string): string[] {
  const found: string[] = [];
  let inFence = false;
  for (const line of text.split("\n")) {
    if (line.startsWith(FENCE)) {
      inFence = !inFence;
    } else if (!inFence && line.startsWith("## ")) {
      found.push(line);
    }
  }
  return found;
}

/** Replaces the content under a heading, up to the next `## ` heading. */
function replaceSection(text: string, heading: string, body: string): string {
  const target = "## " + heading;
  const lines = text.split("\n");
  let start = -1;
  let end = lines.length;
  let inFence = false;
  for (let number = 0; number < lines.length; number++) {
    const line = lines[number];
    if (line.startsWith(FENCE)) {
      inFence = !inFence;
    } else if (!inFence && line.startsWith("## ")) {
      if (start >= 0) {
        end = number;
        break;
      }
      if (line === target) {
        start = number;
      }
    }
  }
  if (start < 0) {
    throw new Error(`missing '${target}'`);
  }
  const replaced = [...lines.slice(0, start), target, "", body, "", ...lines.slice(end)];
  return replaced.join("\n").trimEnd() + "\n";
}

/** The text with its index regenerated. */
export function withIndex(text: string): string {
  const found = headings(text);
  const untagged = found.filter((line) => !SECTION.test(line) && !PLAIN_HEADINGS.has(line));
  if (untagged.length > 0) {
    throw new Error("untagged headings: " + untagged.join(", "));
  }
  const seen = new Set<string>();
  const index: string[] = [];
  for (const line of found) {
    const match = SECTION.exec(line);
    if (match) {
      if (seen.has(match[1])) {
        throw new Error("duplicate tag: " + match[1]);
      }
      seen.add(match[1]);
      index.push(`- [${match[1]}] ${match[2]}`);
    }
  }
  return replaceSection(text, "Index", index.join("\n").trimEnd());
}

function tags(text: string): string {
  return headings(text)
    .map((line) => SECTION.exec(line))
    .filter((match) => match !== null)
    .map((match) => `[${match![1]}]`)
    .join(" ");
}

/** The workflow README text with each `path -> file text` entry catalogued. */
export function withCatalogue(text: string, entries: Map<string, string>): string {
  const body = [...entries.keys()]
    .sort()
    .map((path) => `- \`${path}\`: ${tags(entries.get(path)!)}`)
    .join("\n");
  return replaceSection(text, "Catalogue", body);
}

function domainReadmes(root: string, config: Manifest): string[] {
  return config.docRoots.flatMap((folder) =>
    markdownUnder(join(root, folder)).filter((path) => path.endsWith(README) && basename(path) === README),
  );
}

function basename(path: string): string {
  return path.split(/[\\/]/).pop() ?? path;
}

function indexedFiles(root: string, config: Manifest): string[] {
  const workflow = markdownUnder(join(root, WORKFLOW)).filter((path) => basename(path) !== TEMPLATE);
  return [...workflow, ...domainReadmes(root, config)];
}

/** The expected content of every generated file. */
export function expected(root: string, config: Manifest): Map<string, string> {
  const result = new Map<string, string>();
  for (const path of indexedFiles(root, config)) {
    try {
      result.set(path, withIndex(read(path)));
    } catch (error) {
      throw new Error(`${rel(root, path)}: ${(error as Error).message}`);
    }
  }
  const workflow = join(root, WORKFLOW);
  const readme = join(workflow, README);
  const entries = new Map<string, string>();
  for (const [path, text] of result) {
    if (path.startsWith(workflow) && path !== readme) {
      entries.set(rel(workflow, path), text);
    }
  }
  if (result.has(readme)) {
    result.set(readme, withCatalogue(result.get(readme)!, entries));
  }
  return result;
}

function candidates(reference: string, bases: string[]): string[] {
  return bases.map((base) => resolve(base, reference)).filter((path) => existsSync(path));
}

function brokenReferences(label: string, text: string, bases: string[]): string[] {
  const problems: string[] = [];
  for (const match of text.matchAll(DOC_PATH)) {
    if (candidates(match[1], bases).length === 0) {
      problems.push(`${label}: broken reference ${match[1]}`);
    }
  }
  for (const match of text.matchAll(TAG_REFERENCE)) {
    const heading = `\n## [${match[1]}] `;
    const found = candidates(match[2], bases).some((path) => read(path).includes(heading));
    if (!found) {
      problems.push(`${label}: broken reference [${match[1]}] in ${match[2]}`);
    }
  }
  return problems;
}

function technologyFolderProblems(workflow: string): string[] {
  const concerns = new Set(
    directories(workflow)
      .map(basename)
      .filter((name) => !TECHNOLOGY_CATEGORIES.includes(name)),
  );
  const problems: string[] = [];
  for (const category of TECHNOLOGY_CATEGORIES) {
    for (const technology of directories(join(workflow, category))) {
      for (const concern of directories(technology)) {
        if (!concerns.has(basename(concern))) {
          problems.push(`${category}/${basename(technology)}/${basename(concern)}: no top-level`);
        }
      }
    }
  }
  return problems;
}

/**
 * True when the text names the path as a whole: `languages/java` or `languages/java/...`, but
 * not `languages/javascript`.
 */
export function namesPath(text: string, path: string): boolean {
  const escaped = path.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  return new RegExp(`(?<![A-Za-z0-9_./-])${escaped}(?![A-Za-z0-9_-])`).test(text);
}

/** Every way the workflow and the docs break the rules. */
export function structureProblems(root: string, config: Manifest): string[] {
  const problems: string[] = [];
  const workflow = join(root, WORKFLOW);
  problems.push(...technologyFolderProblems(workflow));
  for (const path of markdownUnder(workflow)) {
    const relative = rel(workflow, path);
    if (relative === TEMPLATE) {
      continue;
    }
    const text = read(path);
    if (relative !== README && !text.includes("\nApplies when: ")) {
      problems.push(`${relative}: missing 'Applies when:'`);
    }
    if (isTechnologyFile(relative) && !text.includes("\nBuilds on: ")) {
      problems.push(`${relative}: missing 'Builds on:'`);
    }
    problems.push(...brokenReferences(relative, text, [workflow, root]));
  }
  const router = join(root, ROUTER);
  if (existsSync(router)) {
    const text = read(router);
    problems.push(...brokenReferences(ROUTER, text, [workflow, root]));
    for (const technology of config.technologies) {
      if (!isDirectory(join(workflow, technology))) {
        problems.push(`manifest: technology ${technology} is not a workflow folder`);
      }
      if (!namesPath(text, technology)) {
        problems.push(`${ROUTER}: does not name the technology folder ${technology}`);
      }
    }
  }
  for (const readme of domainReadmes(root, config)) {
    const folder = dirname(readme);
    const bases = [folder, join(folder, ".."), root, workflow];
    problems.push(...brokenReferences(rel(root, readme), read(readme), bases));
  }
  const emDashScope = [
    ...markdownUnder(workflow),
    ...domainReadmes(root, config),
    ...ROOT_DOCS.map((name) => join(root, name)).filter((path) => existsSync(path)),
  ];
  for (const path of emDashScope) {
    if (read(path).includes(EM_DASH)) {
      problems.push(`${rel(root, path)}: contains an em dash`);
    }
  }
  return problems;
}

function main(): void {
  const args = process.argv.slice(2);
  const check = args.includes("--check");
  const root = process.cwd();
  if (!isDirectory(join(root, WORKFLOW))) {
    console.log(`run from the project root: ${WORKFLOW} not found`);
    process.exit(1);
  }
  const config = settings(root, args);
  let failed = false;
  for (const [path, text] of expected(root, config)) {
    if (read(path) !== text) {
      if (check) {
        console.log(`stale index: ${rel(root, path)}`);
        failed = true;
      } else {
        console.log(`updated index: ${rel(root, path)}`);
        write(path, text);
      }
    }
  }
  const problems = structureProblems(root, config);
  problems.forEach((problem) => console.log(problem));
  process.exit(failed || problems.length > 0 ? 1 : 0);
}

if (import.meta.main) {
  main();
}
