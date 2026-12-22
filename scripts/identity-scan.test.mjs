// identity-scan.mjs의 자체 테스트. 실행: node --test scripts/identity-scan.test.mjs
// 임시 git 저장소에 지어낸 단어를 넣고 판정과 로그를 확인한다.

import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

import { maskPath, parseTerms } from './identity-scan.mjs';

const SCRIPT = fileURLToPath(new URL('./identity-scan.mjs', import.meta.url));

function run(files, terms, { links = {}, untracked = {}, removed = [] } = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'identity-scan-'));
  const put = (entries) => {
    for (const [path, data] of Object.entries(entries)) {
      mkdirSync(dirname(join(dir, path)), { recursive: true });
      writeFileSync(join(dir, path), data);
    }
  };
  try {
    execFileSync('git', ['init', '-q'], { cwd: dir });
    put(files);
    for (const [path, target] of Object.entries(links)) symlinkSync(target, join(dir, path));
    execFileSync('git', ['add', '.'], { cwd: dir });
    put(untracked);
    for (const path of removed) rmSync(join(dir, path));
    const summaryPath = join(dir, '.git', 'summary.md');
    writeFileSync(summaryPath, '');
    const env = { ...process.env, GITHUB_STEP_SUMMARY: summaryPath };
    delete env.IDENTITY_SCAN_TERMS;
    if (terms !== undefined) env.IDENTITY_SCAN_TERMS = terms;
    const r = spawnSync(process.execPath, [SCRIPT], { cwd: dir, env, encoding: 'utf8' });
    return { status: r.status, out: r.stdout + r.stderr, summary: readFileSync(summaryPath, 'utf8') };
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

test('금지어가 있으면 파일:줄만 찍고 실패한다', () => {
  const r = run({ 'docs/a.md': '첫 줄\n담당은 ZebraCorp 입니다\n', 'b.txt': '깨끗함\n' }, 'zebracorp\n');
  assert.equal(r.status, 1);
  assert.match(r.out, /- docs\/a\.md:2$/m);
  assert.doesNotMatch(r.out, /b\.txt/);
  for (const text of [r.out, r.summary]) {
    assert.doesNotMatch(text, /zebracorp/i);
    assert.doesNotMatch(text, /담당은/);
  }
  assert.match(r.summary, /docs\/a\.md:2/);
});

test('목록이 없거나 비어 있으면 건너뜀으로 표시하고 통과한다', () => {
  for (const terms of [undefined, '', ' \n\n']) {
    const r = run({ 'a.md': 'zebracorp\n' }, terms);
    assert.equal(r.status, 0);
    assert.match(r.out, /^::notice title=identity-scan 건너뜀::/);
    assert.match(r.summary, /건너뜀/);
  }
});

test('금지어가 없으면 통과하고 건너뜀이라고 적지 않는다', () => {
  const r = run({ 'a.md': '깨끗함\n' }, 'zebracorp');
  assert.equal(r.status, 0);
  assert.doesNotMatch(r.out, /건너뜀/);
});

test('경로에 있는 금지어는 가려서 찍는다', () => {
  const r = run({ 'docs/ZebraCorp-plan.md': 'zebracorp\n' }, 'zebracorp');
  assert.equal(r.status, 1);
  assert.match(r.out, /- docs\/\*\*\*-plan\.md \(경로\)$/m);
  assert.match(r.out, /- docs\/\*\*\*-plan\.md:1$/m);
  assert.doesNotMatch(r.out, /zebracorp/i);
});

test('겹치는 금지어는 긴 것부터 가린다', () => {
  assert.equal(maskPath('zebra-corp.md', ['zebra', 'zebra-corp']), '***.md');
  assert.equal(maskPath('a\n::error::x', ['zebra']), 'a?::error::x');
});

test('정규식 기호가 든 금지어를 글자 그대로 찾는다', () => {
  const r = run({ 'a.md': 'zebraXcorp\n', 'b.md': 'zebra.corp\n' }, 'zebra.corp');
  assert.match(r.out, /- b\.md:1$/m);
  assert.doesNotMatch(r.out, /a\.md/);
});

test('한글 자모가 풀린 글자(NFD)와 CRLF 목록도 찾는다', () => {
  const r = run({ 'a.md': `${'얼룩말상사'.normalize('NFD')}\n` }, '다른말\r\n얼룩말상사\r\n');
  assert.equal(r.status, 1);
  assert.match(r.out, /- a\.md:1$/m);
});

test('바이너리는 내용을 보지 않고 심볼릭 링크는 가리키는 경로를 본다', () => {
  const r = run({ 'a.bin': Buffer.from('zebracorp\0') }, 'zebracorp', { links: { link: 'zebracorp/none' } });
  assert.equal(r.status, 1);
  assert.match(r.out, /- link:1$/m);
  assert.doesNotMatch(r.out, /a\.bin/);
});

test('추적하지 않는 파일은 보지 않는다', () => {
  assert.equal(run({ 'a.md': 'x\n' }, 'zebracorp', { untracked: { 'local.txt': 'zebracorp\n' } }).status, 0);
});

test('읽지 못한 추적 파일은 경로를 가리고 실패한다', () => {
  const r = run({ 'zebracorp-gone.md': 'x\n' }, 'zebracorp', { removed: ['zebracorp-gone.md'] });
  assert.equal(r.status, 2);
  assert.match(r.out, /\(ENOENT\): \*\*\*-gone\.md/);
  assert.doesNotMatch(r.out, /zebracorp/i);
});

test('너무 짧은 금지어는 단어를 찍지 않고 줄 번호로 알린다', () => {
  assert.deepEqual(parseTerms('Zebra\nzebra\n\n'), ['zebra']);
  const r = run({ 'a.md': 'x\n' }, 'zebracorp\nq');
  assert.equal(r.status, 2);
  assert.match(r.out, /2번째 줄/);
  assert.doesNotMatch(r.out, /zebracorp|'q'/);
});
