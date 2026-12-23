#!/usr/bin/env node
// 릴리스 노트(AGENTS.md "릴리스" > "릴리스 노트", #109)를 저장소의 원본 파일로 만든다.
//
//   원본: docs/releases/<태그>.md. 시험판(vX.Y.Z-rc.N)은 그 태그의 파일이 없으면 정식판 파일(vX.Y.Z.md)을 쓴다.
//   원본에는 {{APK_SHA256}}과 {{CERT_SHA256}} 자리표시가 있어야 한다. 워크플로가 체크섬과 서명 인증서 지문으로 채운다.
//   GitHub이 만든 PR 목록(generate-notes)은 접은 절로 본문 뒤에 붙인다.
//
// 사용:
//   node scripts/release-notes.mjs check <태그>
//     원본 파일을 찾아 형식을 검사하고 path=<파일>을 출력한다($GITHUB_OUTPUT에 붙여 쓴다). 빌드 전에 돈다.
//   node scripts/release-notes.mjs build <태그> --apk-sha256 <파일> --signer <apksigner 출력 파일> --pr-list <파일> --out <파일>
//     자리표시를 채우고 PR 목록을 붙여 노트를 쓴다.
// 종료 코드: 0 통과, 1 규칙 위반, 2 사용법 오류.
//
// Node 내장 모듈만 쓴다. 자체 테스트는 scripts/release-notes.test.mjs다.

import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { parseTag, VersionError } from './release-version.mjs';

export const NOTES_DIR = 'docs/releases';
export const PLACEHOLDERS = ['{{APK_SHA256}}', '{{CERT_SHA256}}'];
// 노트에 꼭 있어야 하는 절. 기능·변경·버그 절의 이름은 릴리스마다 다를 수 있어 검사하지 않는다.
export const REQUIRED_HEADINGS = ['## 설치', '## 알려진 한계'];

export class NotesError extends Error {}

// 태그의 원본 파일 후보를 앞에서부터 돌려준다.
export function candidatePaths(tag, root = '.') {
  const v = parseTag(tag);
  const paths = [join(root, NOTES_DIR, `${tag}.md`)];
  if (v.prerelease) paths.push(join(root, NOTES_DIR, `v${v.major}.${v.minor}.${v.patch}.md`));
  return paths;
}

export function findNotes(tag, root = '.') {
  const paths = candidatePaths(tag, root);
  const found = paths.find((p) => existsSync(p));
  if (!found) {
    throw new NotesError(`릴리스 노트 원본이 없습니다: ${paths.join(' 또는 ')}. 릴리스 PR에 노트 파일을 함께 넣으세요(AGENTS.md "릴리스").`);
  }
  return found;
}

// 원본 형식을 검사한다. 틀린 것을 문장 목록으로 돌려준다.
export function checkSource(text) {
  const errors = [];
  if (!/^# \S/m.test(text)) errors.push('첫 제목(# …)이 없습니다.');
  for (const h of REQUIRED_HEADINGS) {
    if (!text.split(/\r?\n/).some((l) => l.trim() === h)) errors.push(`"${h}" 절이 없습니다.`);
  }
  for (const p of PLACEHOLDERS) {
    if (!text.includes(p)) errors.push(`자리표시 ${p}가 없습니다. 워크플로가 이 자리를 채웁니다.`);
  }
  const unknown = [...text.matchAll(/\{\{[^}]*\}\}/g)].map((m) => m[0]).filter((p) => !PLACEHOLDERS.includes(p));
  if (unknown.length) errors.push(`모르는 자리표시가 있습니다: ${[...new Set(unknown)].join(', ')}`);
  return errors;
}

// sha256sum 출력("<64자리 hex>  <파일>")에서 해시를 꺼낸다.
export function readSha256(text) {
  const m = /^([0-9a-f]{64})\b/m.exec(text.trim());
  if (!m) throw new NotesError(`SHA-256 체크섬을 읽지 못했습니다: ${text.trim().slice(0, 80)}`);
  return m[1];
}

// apksigner verify --print-certs 출력에서 서명 인증서 SHA-256을 꺼내 AA:BB:… 꼴로 돌려준다.
// 출력 꼴은 build-tools 버전마다 다르다. 예전 꼴은 `Signer #1 certificate SHA-256 digest: …`이고,
// build-tools 37은 서명 방식을 붙여 `V2 Signer: certificate SHA-256 digest: …`(V3, V3.1도 같은 꼴)로 낸다(#188).
// 서명 방식마다 같은 지문이 반복되면 하나로 본다. 지문이 없거나 서로 다른 지문이 있으면 거부한다.
const CERT_SHA256_RE = /^(?:Signer #\d+|V\d+(?:\.\d+)? Signer(?: #\d+)?:) certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$/gm;

export function readCertSha256(text) {
  const digests = [...text.matchAll(CERT_SHA256_RE)].map((m) => m[1]);
  const unique = [...new Set(digests.map((d) => d.toLowerCase()))];
  if (unique.length !== 1) {
    throw new NotesError(`서명 인증서 SHA-256을 하나만 찾아야 합니다(찾은 수: ${unique.length}).`);
  }
  return unique[0].toUpperCase().match(/../g).join(':');
}

// 원본에 값을 채우고 PR 목록을 접은 절로 붙인다.
export function buildNotes(source, { apkSha256, certSha256, prList }) {
  const errors = checkSource(source);
  if (errors.length) throw new NotesError(errors.join(' '));
  let body = source
    .replaceAll('{{APK_SHA256}}', apkSha256)
    .replaceAll('{{CERT_SHA256}}', certSha256)
    .trimEnd();
  const list = (prList ?? '').trim();
  if (list) {
    body += `\n\n---\n\n<details><summary>병합된 PR 전체 목록</summary>\n\n${list}\n\n</details>`;
  }
  return `${body}\n`;
}

function option(rest, name) {
  const i = rest.indexOf(name);
  return i >= 0 ? rest[i + 1] : undefined;
}

function main(argv) {
  const [command, tag, ...rest] = argv;
  try {
    if (command === 'check' && tag && rest.length === 0) {
      const path = findNotes(tag);
      const errors = checkSource(readFileSync(path, 'utf8'));
      if (errors.length) {
        for (const e of errors) console.log(`::error file=${path}::${e}`);
        return 1;
      }
      console.log(`path=${path}`);
      return 0;
    }
    const files = ['--apk-sha256', '--signer', '--pr-list', '--out'].map((n) => option(rest, n));
    if (command === 'build' && tag && rest.length === 8 && files.every(Boolean)) {
      const [shaFile, signerFile, prFile, out] = files;
      const notes = buildNotes(readFileSync(findNotes(tag), 'utf8'), {
        apkSha256: readSha256(readFileSync(shaFile, 'utf8')),
        certSha256: readCertSha256(readFileSync(signerFile, 'utf8')),
        prList: readFileSync(prFile, 'utf8'),
      });
      writeFileSync(out, notes);
      console.log(`릴리스 노트를 만들었습니다: ${out}`);
      return 0;
    }
  } catch (e) {
    if (e instanceof NotesError || e instanceof VersionError) {
      console.log(`::error::${e.message}`);
      return 1;
    }
    throw e;
  }
  console.error('사용: node scripts/release-notes.mjs check <태그> | build <태그> --apk-sha256 <파일> --signer <파일> --pr-list <파일> --out <파일>');
  return 2;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  process.exitCode = main(process.argv.slice(2));
}
