#!/usr/bin/env node
// identity-scan: 저장소에 올리면 안 되는 식별 정보(금지어)가 추적 파일에 있는지 본다(#175).
//
// 사용: node scripts/identity-scan.mjs
//   금지어 목록은 환경 변수 IDENTITY_SCAN_TERMS로만 받는다. 한 줄에 하나씩 적고 빈 줄은 무시한다.
//   대소문자를 가리지 않고 부분 일치로 찾는다. 파일 내용과 파일 경로를 함께 본다.
//   로그가 공개되므로 `파일:줄`만 찍는다. 단어, 그 줄의 내용, 몇 번째 단어인지는 찍지 않는다.
//   경로에 금지어가 있으면 그 부분을 ***로 가린다.
// 종료 코드: 0 통과 또는 건너뜀(목록이 없음), 1 금지어 발견, 2 목록 형식·git·파일 읽기 오류.
//
// 바이너리 파일(NUL 바이트가 있는 파일)은 경로만 본다.
// Node 내장 모듈만 쓴다. 자체 테스트는 scripts/identity-scan.test.mjs다.

import { execFileSync } from 'node:child_process';
import { appendFileSync, lstatSync, readFileSync, readlinkSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

export const TERMS_ENV = 'IDENTITY_SCAN_TERMS';
// 한 글자는 거의 모든 파일에 걸리므로 받지 않는다.
const MIN_TERM_LENGTH = 2;

export class TermsError extends Error {}

const normalize = (text) => text.normalize('NFC').toLowerCase();

/** 목록을 읽는다. 오류 메시지에는 단어를 넣지 않고 줄 번호만 적는다. */
export function parseTerms(text) {
  const terms = [];
  String(text ?? '').split(/\r?\n/).forEach((line, i) => {
    const term = normalize(line.trim());
    if (!term) return;
    if ([...term].length < MIN_TERM_LENGTH) {
      throw new TermsError(`${TERMS_ENV}의 ${i + 1}번째 줄이 너무 짧습니다. ${MIN_TERM_LENGTH}글자 이상으로 적으세요.`);
    }
    terms.push(term);
  });
  return [...new Set(terms)];
}

/** 금지어가 있는 줄 번호(1부터). */
export function matchingLines(text, terms) {
  const found = [];
  text.split('\n').forEach((line, i) => {
    const target = normalize(line);
    if (terms.some((t) => target.includes(t))) found.push(i + 1);
  });
  return found;
}

/** 로그에 찍을 경로. 금지어를 가리고 제어 문자를 지운다. 긴 단어부터 가려 겹친 단어의 나머지가 남지 않게 한다. */
export function maskPath(path, terms) {
  let shown = path.normalize('NFC');
  for (const term of [...terms].sort((a, b) => b.length - a.length)) {
    const escaped = term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    shown = shown.replace(new RegExp(escaped, 'giu'), '***');
  }
  // 소문자로 바꾸면 길이가 달라지는 글자 때문에 위에서 못 가렸으면 통째로 가린다.
  if (terms.some((t) => normalize(shown).includes(t))) shown = '***';
  return shown.replace(/\p{Cc}/gu, '?');
}

function readTracked(cwd, path) {
  const full = join(cwd, path);
  const stat = lstatSync(full);
  if (stat.isSymbolicLink()) return Buffer.from(readlinkSync(full));
  return stat.isFile() ? readFileSync(full) : null;
}

/** 추적 파일을 모두 보고 `파일:줄`(경로에 있으면 `파일 (경로)`) 목록을 돌려준다. */
export function scan({ cwd = process.cwd(), terms }) {
  const files = execFileSync('git', ['ls-files', '-z'], { cwd, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 })
    .split('\0').filter(Boolean);
  const hits = [];
  for (const path of files) {
    const shown = maskPath(path, terms);
    const target = normalize(path);
    if (terms.some((t) => target.includes(t))) hits.push(`${shown} (경로)`);
    let data;
    try {
      data = readTracked(cwd, path);
    } catch (e) {
      // 원래 오류 메시지에는 가리지 않은 경로가 들어 있어 쓰지 않는다. 못 본 파일을 통과로 치지 않는다.
      throw new Error(`추적 파일을 읽지 못했습니다(${e.code}): ${shown}`);
    }
    if (!data || data.includes(0)) continue;
    for (const line of matchingLines(data.toString('utf8'), terms)) hits.push(`${shown}:${line}`);
  }
  return { fileCount: files.length, hits };
}

function report(lines, env) {
  console.log(lines.join('\n'));
  if (!env.GITHUB_STEP_SUMMARY) return;
  try {
    const summary = lines.map((l) => l.replace(/^::\w+[^:]*::/, '')).join('\n');
    appendFileSync(env.GITHUB_STEP_SUMMARY, `### identity-scan\n\n\`\`\`\n${summary}\n\`\`\`\n`);
  } catch {
    // 요약은 보조 출력이다.
  }
}

export function main(env = process.env, cwd = process.cwd()) {
  let result;
  try {
    const terms = parseTerms(env[TERMS_ENV]);
    if (terms.length === 0) {
      report([`::notice title=identity-scan 건너뜀::건너뜀: ${TERMS_ENV}를 읽을 수 없어 스캔하지 않았습니다(포크·Dependabot PR이거나 시크릿이 등록되지 않음). 시크릿이 있으면 머지 뒤 push CI가 봅니다.`], env);
      return 0;
    }
    result = scan({ cwd, terms });
  } catch (e) {
    // git 오류 메시지에는 금지어가 들어가지 않는다. 금지어는 git에 넘기지 않는다.
    console.log(`::error title=identity-scan::${e.message}`);
    return 2;
  }
  if (result.hits.length === 0) {
    report([`금지어가 없습니다(파일 ${result.fileCount}개).`], env);
    return 0;
  }
  report([
    `::error title=identity-scan::금지어가 있는 곳 ${result.hits.length}건. 단어는 찍지 않습니다. 아래 줄을 열어 지우세요(AGENTS.md "공개 저장소에서 지킬 것").`,
    ...result.hits.map((h) => `  - ${h}`),
  ], env);
  return 1;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  process.exitCode = main();
}
