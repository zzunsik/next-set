#!/usr/bin/env node
// changelog 조각(AGENTS.md "릴리스" > "릴리스 노트", #175)을 검사하고 릴리스 노트로 모은다.
//
//   조각: changelog.d/<이슈번호>-<요약>.md. "## 바뀐 기능"과 "## 고친 버그" 가운데 해당하는 절과 목록만 적는다.
//
// 사용:
//   node scripts/changelog-fragment.mjs lint
//     changelog.d의 조각 이름과 형식을 검사한다.
//   node scripts/changelog-fragment.mjs check --base <sha> --head <sha> [--pr-json <파일>]
//     lint에 더해, 제목이 feat·fix인 PR이 새 조각을 더했는지 본다. 제목은 --pr-json(GitHub API의 PR JSON)에서 먼저 읽고,
//     없으면 환경 변수 PR_TITLE에서 읽는다. 릴리스 노트 원본(docs/releases/v*.md)을 새로 더한 PR은 조각이 없어도 된다.
//   node scripts/changelog-fragment.mjs collect <태그>
//     조각을 docs/releases/v<주.중간.끝>.md의 두 절로 모으고 조각을 지운다. 노트가 없으면 틀을 만든다.
//     틀의 {{…}} 자리는 손으로 채운다. 남아 있으면 release-notes.mjs의 형식 검사가 실패한다.
// 종료 코드: 0 통과, 1 규칙 위반, 2 사용법·git 오류.
//
// Node 내장 모듈만 쓴다. 자체 테스트는 scripts/changelog-fragment.test.mjs다.

import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { NOTES_DIR } from './release-notes.mjs';
import { parseTag, VersionError } from './release-version.mjs';

export const FRAGMENT_DIR = 'changelog.d';
export const SECTIONS = ['## 바뀐 기능', '## 고친 버그'];
const LIMITS_HEADING = '## 알려진 한계';
const FRAGMENT_NAME_RE = /^([1-9][0-9]*)-[^\s/]+\.md$/;
const NEEDS_FRAGMENT_RE = /^(feat|fix)(\([^)]*\))?!?:/i;

export class FragmentError extends Error {}

/** 조각을 절별 목록으로 읽는다. 형식이 틀리면 이유를 errors에 담는다. */
export function parseFragment(text) {
  const sections = new Map();
  const errors = [];
  let current = null;
  for (const line of text.split(/\r?\n/)) {
    if (SECTIONS.includes(line.trimEnd())) {
      current = line.trimEnd();
      if (sections.has(current)) errors.push(`"${current}" 절이 두 번 나옵니다.`);
      else sections.set(current, []);
    } else if (/^#/.test(line)) {
      errors.push(`쓸 수 있는 제목은 ${SECTIONS.map((s) => `"${s}"`).join(', ')}뿐입니다: ${line}`);
    } else if (line.trim() === '') {
      continue;
    } else if (!current) {
      errors.push(`절 제목보다 앞에 글이 있습니다: ${line}`);
    } else if (/^- \S/.test(line)) {
      sections.get(current).push(line.trimEnd());
    } else if (/^\s+\S/.test(line) && sections.get(current).length) {
      sections.get(current).push(line.trimEnd()); // 목록 항목의 이어진 줄이나 하위 목록
    } else {
      errors.push(`목록(- …)으로 적어야 합니다: ${line}`);
    }
  }
  if (sections.size === 0) errors.push(`${SECTIONS.map((s) => `"${s}"`).join('나 ')} 절이 없습니다.`);
  for (const [heading, items] of sections) if (!items.length) errors.push(`"${heading}" 절이 비어 있습니다.`);
  return { sections, errors };
}

/** changelog.d의 조각을 이슈 번호 순으로 읽는다. 안내 문서(README.md)는 뺀다. */
export function readFragments(root = '.') {
  const dir = join(root, FRAGMENT_DIR);
  const names = existsSync(dir) ? readdirSync(dir).filter((n) => n !== 'README.md') : [];
  return names
    .map((name) => {
      const path = `${FRAGMENT_DIR}/${name}`;
      const m = FRAGMENT_NAME_RE.exec(name);
      if (!m) return { path, issue: Infinity, sections: new Map(), errors: ['이름은 <이슈번호>-<요약>.md 꼴이어야 합니다.'] };
      return { path, issue: Number(m[1]), ...parseFragment(readFileSync(join(dir, name), 'utf8')) };
    })
    .sort((a, b) => a.issue - b.issue || (a.path < b.path ? -1 : 1));
}

export function needsFragment(title) {
  return NEEDS_FRAGMENT_RE.test(String(title ?? '').trim());
}

/** merge-base 뒤에 새로 더한 파일. */
function addedFiles(cwd, base, head) {
  const git = (...args) => execFileSync('git', ['-c', 'core.quotePath=false', ...args], {
    cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'],
  });
  const mergeBase = git('merge-base', base, head).trim();
  return git('diff', '--name-only', '--no-renames', '--diff-filter=A', '-z', mergeBase, head).split('\0').filter(Boolean);
}

/** PR이 조각 규칙을 지켰는지. 문제가 없으면 이유를, 있으면 오류를 돌려준다. */
export function checkPr({ cwd = '.', title, base, head }) {
  if (!needsFragment(title)) return { ok: true, message: '제목이 feat·fix가 아니라서 조각이 없어도 됩니다.' };
  const added = addedFiles(cwd, base, head);
  const fragment = added.find((p) => p.startsWith(`${FRAGMENT_DIR}/`) && FRAGMENT_NAME_RE.test(p.slice(FRAGMENT_DIR.length + 1)));
  if (fragment) return { ok: true, message: `조각: ${fragment}` };
  const notes = added.find((p) => p.startsWith(`${NOTES_DIR}/v`) && p.endsWith('.md'));
  if (notes) return { ok: true, message: `릴리스 노트 원본을 직접 더했습니다: ${notes}` };
  return {
    ok: false,
    message: `feat·fix PR에는 새 조각이 있어야 합니다. ${FRAGMENT_DIR}/<이슈번호>-<요약>.md를 더하세요(형식: ${FRAGMENT_DIR}/README.md).`,
  };
}

function skeleton(version) {
  return `# 다음 세트 ${version} — {{한 줄 제목}}

{{한 줄 소개}}

## 설치
1. 아래 **Assets**에서 \`next-set-${version}.apk\`를 받습니다. \`Source code\` zip/tar.gz는 소스 코드라 설치 파일이 아닙니다.
2. 휴대폰에서 파일을 열어 설치합니다. "출처를 알 수 없는 앱" 설치 허용을 물으면 허용합니다.
3. Android 8.0(API 26) 이상에서 동작합니다.

- 앞 버전을 쓰고 있으면 지우지 말고 그대로 설치합니다. 업데이트로 설치되고 기록과 설정이 남습니다. 그래도 설치 전에 설정 > 백업에서 백업 파일을 내보내 두기를 권합니다.
- 파일 확인: SHA-256 \`{{APK_SHA256}}\` (\`next-set-${version}.apk.sha256\`)
- 서명 인증서 SHA-256: \`{{CERT_SHA256}}\`

${LIMITS_HEADING}
- {{알려진 한계}}
`;
}

/** [at]번째 줄이 코드 블록 안인지. 닫는 줄은 여는 줄과 같은 기호이고 길이가 같거나 길어야 한다. */
function insideCodeBlock(lines, at) {
  let open = null;
  for (const line of lines.slice(0, at)) {
    const m = /^\s*(`{3,}|~{3,})(.*)$/.exec(line);
    if (!m) continue;
    const [, mark, rest] = m;
    if (!open) {
      // 백틱으로 연 줄에 백틱이 더 있으면 한 줄짜리 코드다.
      if (mark[0] === '~' || !rest.includes('`')) open = mark;
    } else if (mark[0] === open[0] && mark.length >= open.length && !rest.trim()) {
      open = null;
    }
  }
  return open !== null;
}

/** 노트의 절 끝에 항목을 더한다. 절이 없으면 정해진 순서로 "알려진 한계" 앞에 만든다. */
export function mergeIntoNotes(notes, itemsBySection) {
  const lines = notes.trimEnd().split(/\r?\n/);
  const isHeading = (at) => /^#{1,2} /.test(lines[at]) && !insideCodeBlock(lines, at);
  const find = (heading) => lines.findIndex((l, i) => l.trimEnd() === heading && isHeading(i));
  for (const heading of SECTIONS) {
    const items = itemsBySection.get(heading) ?? [];
    if (!items.length) continue;
    const at = find(heading);
    if (at >= 0) {
      let end = at + 1;
      while (end < lines.length && !isHeading(end)) end++;
      while (lines[end - 1].trim() === '') end--;
      lines.splice(end, 0, ...items);
      continue;
    }
    const after = SECTIONS.slice(SECTIONS.indexOf(heading) + 1).map(find).find((i) => i >= 0);
    const before = after ?? find(LIMITS_HEADING);
    if (before < 0) throw new FragmentError(`노트에 "${LIMITS_HEADING}" 절이 없어 넣을 자리를 정하지 못했습니다.`);
    lines.splice(before, 0, heading, ...items, '');
  }
  return `${lines.join('\n')}\n`;
}

/** 조각을 노트로 모으고 지운다. 검사가 모두 끝난 뒤에만 파일을 바꾼다. */
export function collect(tag, root = '.') {
  const v = parseTag(tag);
  const version = `v${v.major}.${v.minor}.${v.patch}`;
  const fragments = readFragments(root);
  const bad = fragments.filter((f) => f.errors.length);
  if (bad.length) throw new FragmentError(bad.map((f) => `${f.path}: ${f.errors.join(' ')}`).join('\n'));
  if (!fragments.length) throw new FragmentError(`${FRAGMENT_DIR}에 모을 조각이 없습니다.`);
  const items = new Map(SECTIONS.map((s) => [s, fragments.flatMap((f) => f.sections.get(s) ?? [])]));
  const path = `${NOTES_DIR}/${version}.md`;
  const full = join(root, path);
  const merged = mergeIntoNotes(existsSync(full) ? readFileSync(full, 'utf8') : skeleton(version), items);
  writeFileSync(full, merged);
  for (const f of fragments) rmSync(join(root, f.path));
  return { path, count: fragments.length };
}

function readTitle(prJson, env) {
  if (prJson && existsSync(prJson)) {
    try {
      return JSON.parse(readFileSync(prJson, 'utf8')).title ?? '';
    } catch (e) {
      console.log(`PR JSON을 읽지 못해 이벤트 값을 씁니다: ${e.message}`);
    }
  }
  return env.PR_TITLE ?? '';
}

function parseCheckArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i += 2) {
    const m = /^--(base|head|pr-json)$/.exec(argv[i]);
    if (!m || argv[i + 1] === undefined) return null;
    args[m[1]] = argv[i + 1];
  }
  return args.base && args.head ? args : null;
}

function lint() {
  const fragments = readFragments();
  const bad = fragments.filter((f) => f.errors.length);
  for (const f of bad) for (const e of f.errors) console.log(`${f.path}: ${e}`);
  if (!bad.length) console.log(`조각 ${fragments.length}개의 형식이 맞습니다.`);
  return bad.length === 0;
}

export function main(argv = process.argv.slice(2), env = process.env) {
  const [command, ...rest] = argv;
  try {
    if (command === 'lint' && rest.length === 0) return lint() ? 0 : 1;
    const args = command === 'check' ? parseCheckArgs(rest) : null;
    if (args) {
      const formatOk = lint();
      const result = checkPr({ title: readTitle(args['pr-json'], env), base: args.base, head: args.head });
      console.log(result.ok ? result.message : `::error title=changelog-fragment::${result.message}`);
      return formatOk && result.ok ? 0 : 1;
    }
    if (command === 'collect' && rest.length === 1) {
      const { path, count } = collect(rest[0]);
      console.log(`조각 ${count}개를 ${path}에 모으고 지웠습니다. {{…}} 자리와 문장을 손본 뒤 커밋하세요.`);
      return 0;
    }
  } catch (e) {
    console.error(e.message);
    return e instanceof FragmentError || e instanceof VersionError ? 1 : 2;
  }
  console.error('사용: node scripts/changelog-fragment.mjs lint | check --base <sha> --head <sha> [--pr-json <파일>] | collect <태그>');
  return 2;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  process.exitCode = main();
}
