// Shared helpers for the context tools. Node built-ins only, so the tools run with plain
// `node <file>.ts` and need no install. Node 24.2 or later: it strips the types and has
// `import.meta.main`.

import { existsSync, readFileSync, readdirSync, writeFileSync } from "node:fs";
import { join, relative, sep } from "node:path";

export const WORKFLOW = "context/workflow";
export const TOOLS = "context/tools";
/** The paths the library owns in a project: sync replaces them, harvest reads them. */
export const MANAGED = [WORKFLOW, TOOLS];
export const MANIFEST = "context/workflow.json";
export const TECHNOLOGY_CATEGORIES = ["languages", "web-frameworks", "databases"];
export const TEMPLATE = "TEMPLATE.md";
export const README = "README.md";
export const ROUTER = "CLAUDE.md";
export const ROOT_DOCS = [ROUTER, README, "CONTRIBUTING.md"];
const SKIPPED = new Set([".git", "node_modules", "target", "dist", "build", "coverage"]);

export interface Manifest {
  /** The project's name, used for harvest branch names. */
  name: string;
  /** The library commit the project's managed paths came from. Sync and harvest diff against it. */
  base: string;
  /** Folders holding the project's domain READMEs, the map of project facts. */
  docRoots: string[];
  /** Words that name this project. None may appear in the workflow. */
  projectTerms: string[];
  /** Technology folders under the workflow that apply, such as `languages/typescript`. */
  technologies: string[];
}

/** Reads a text file with line endings normalised to LF. */
export function read(path: string): string {
  return readFileSync(path, "utf8").replace(/\r\n/g, "\n");
}

export function write(path: string, text: string): void {
  writeFileSync(path, text, "utf8");
}

export function posix(path: string): string {
  return path.split(sep).join("/");
}

export function rel(from: string, to: string): string {
  return posix(relative(from, to));
}

export function isDirectory(path: string): boolean {
  try {
    return readdirSync(path, { withFileTypes: false }) !== undefined;
  } catch {
    return false;
  }
}

/** Every file under a folder, recursively, sorted, skipping build and VCS folders. */
export function filesUnder(directory: string): string[] {
  if (!isDirectory(directory)) {
    return [];
  }
  const found: string[] = [];
  for (const entry of readdirSync(directory, { withFileTypes: true })) {
    if (SKIPPED.has(entry.name)) {
      continue;
    }
    const path = join(directory, entry.name);
    if (entry.isDirectory()) {
      found.push(...filesUnder(path));
    } else if (entry.isFile()) {
      found.push(path);
    }
  }
  return found.sort();
}

export function markdownUnder(directory: string): string[] {
  return filesUnder(directory).filter((path) => path.endsWith(".md"));
}

export function directories(directory: string): string[] {
  if (!isDirectory(directory)) {
    return [];
  }
  return readdirSync(directory, { withFileTypes: true })
    .filter((entry) => entry.isDirectory())
    .map((entry) => join(directory, entry.name))
    .sort();
}

export function isTechnologyFile(workflowRelative: string): boolean {
  return TECHNOLOGY_CATEGORIES.some((category) => workflowRelative.startsWith(category + "/"));
}

export function readManifest(root: string): Manifest | null {
  const path = join(root, MANIFEST);
  return existsSync(path) ? (JSON.parse(read(path)) as Manifest) : null;
}

/** Writes the manifest with its known fields only: no machine-specific path is ever committed. */
export function writeManifest(root: string, manifest: Manifest): void {
  const { name, base, docRoots, projectTerms, technologies } = manifest;
  const clean = { name, base, docRoots, projectTerms, technologies };
  write(join(root, MANIFEST), JSON.stringify(clean, null, 2) + "\n");
}

/**
 * The configuration a check runs with: the manifest, then command-line flags. Without a
 * manifest a check would pass while checking less, so it stops, unless `--no-manifest` asks
 * for the defaults explicitly (a project not yet installed).
 */
export function settings(root: string, args: string[]): Manifest {
  const found = readManifest(root);
  if (found === null && !args.includes("--no-manifest")) {
    fail(`${MANIFEST} not found: install first (ONBOARDING.md [install]), or pass --no-manifest`);
  }
  const manifest: Manifest = found ?? {
    name: "",
    base: "",
    docRoots: [],
    projectTerms: [],
    technologies: [],
  };
  const docRoots = flag(args, "--doc-roots");
  if (docRoots !== null) {
    manifest.docRoots = list(docRoots);
  }
  const terms = flag(args, "--project-terms");
  if (terms !== null) {
    manifest.projectTerms = list(terms);
  }
  return manifest;
}

export function flag(args: string[], name: string): string | null {
  const at = args.indexOf(name);
  return at >= 0 && at + 1 < args.length ? args[at + 1] : null;
}

function list(value: string): string[] {
  return value
    .split(",")
    .map((item) => item.trim())
    .filter((item) => item.length > 0);
}

export function fail(message: string): never {
  console.error(message);
  process.exit(2);
}
