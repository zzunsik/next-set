// scripts/release-notes.mjs 자체 테스트. node --test scripts/release-notes.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { spawnSync } from 'node:child_process';
import {
  buildNotes, checkSource, findNotes, NotesError, readCertSha256, readSha256,
} from './release-notes.mjs';
import { VersionError } from './release-version.mjs';

const script = new URL('./release-notes.mjs', import.meta.url).pathname;
const repoRoot = new URL('..', import.meta.url).pathname;

const SOURCE = `# 다음 세트 v9.9.9

지어낸 소개 문장.

## 설치
- 파일 확인: SHA-256 \`{{APK_SHA256}}\`
- 서명 인증서 SHA-256: \`{{CERT_SHA256}}\`

## 바뀐 기능
- 지어낸 변경.

## 알려진 한계
- 지어낸 한계.
`;

const SHA = 'a'.repeat(64);
const SIGNER = `Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Number of signers: 1
Signer #1 certificate DN: CN=Example
Signer #1 certificate SHA-256 digest: 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
Signer #1 certificate SHA-1 digest: 0123456789abcdef0123456789abcdef01234567
`;

function withRepo(files, fn) {
  const dir = mkdtempSync(join(tmpdir(), 'release-notes-'));
  try {
    mkdirSync(join(dir, 'docs/releases'), { recursive: true });
    for (const [name, text] of Object.entries(files)) writeFileSync(join(dir, 'docs/releases', name), text);
    return fn(dir);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

function run(args, cwd) {
  return spawnSync(process.execPath, [script, ...args], { cwd, encoding: 'utf8' });
}

test('태그의 원본 파일을 찾는다', () => {
  withRepo({ 'v9.9.9.md': SOURCE }, (dir) => {
    assert.equal(findNotes('v9.9.9', dir), join(dir, 'docs/releases/v9.9.9.md'));
  });
});

test('시험판은 자기 파일을 먼저 쓰고 없으면 정식판 파일을 쓴다', () => {
  withRepo({ 'v9.9.9.md': SOURCE }, (dir) => {
    assert.equal(findNotes('v9.9.9-rc.1', dir), join(dir, 'docs/releases/v9.9.9.md'));
  });
  withRepo({ 'v9.9.9.md': SOURCE, 'v9.9.9-rc.2.md': SOURCE }, (dir) => {
    assert.equal(findNotes('v9.9.9-rc.2', dir), join(dir, 'docs/releases/v9.9.9-rc.2.md'));
  });
});

test('원본 파일이 없으면 무엇이 빠졌는지 알리고 실패한다', () => {
  withRepo({ 'v9.9.8.md': SOURCE }, (dir) => {
    assert.throws(() => findNotes('v9.9.9', dir), (e) => e instanceof NotesError && e.message.includes('docs/releases/v9.9.9.md'));
    assert.throws(() => findNotes('v9.9.9-rc.1', dir), (e) => e instanceof NotesError && e.message.includes('v9.9.9.md'));
    const r = run(['check', 'v9.9.9'], dir);
    assert.equal(r.status, 1);
    assert.match(r.stdout, /::error::릴리스 노트 원본이 없습니다/);
  });
});

test('규칙에 맞지 않는 태그는 파일을 찾기 전에 거부한다', () => {
  assert.throws(() => findNotes('v0.1', '.'), VersionError);
});

test('형식 검사: 제목, 설치·한계 절, 자리표시', () => {
  assert.deepEqual(checkSource(SOURCE), []);
  assert.equal(checkSource(SOURCE.replace('# 다음 세트 v9.9.9', '다음 세트')).length, 1);
  assert.match(checkSource(SOURCE.replace('## 설치', '## 내려받기')).join(), /## 설치/);
  assert.match(checkSource(SOURCE.replace('## 알려진 한계', '## 한계')).join(), /## 알려진 한계/);
  assert.match(checkSource(SOURCE.replace('{{APK_SHA256}}', 'x')).join(), /\{\{APK_SHA256\}\}/);
  assert.match(checkSource(SOURCE.replace('{{CERT_SHA256}}', 'x')).join(), /\{\{CERT_SHA256\}\}/);
  assert.match(checkSource(`${SOURCE}{{VERSION}}\n`).join(), /모르는 자리표시.*\{\{VERSION\}\}/);
});

test('check는 형식이 틀리면 실패하고 맞으면 path를 출력한다', () => {
  withRepo({ 'v9.9.9.md': SOURCE.replace('## 설치', '## 받기') }, (dir) => {
    const r = run(['check', 'v9.9.9'], dir);
    assert.equal(r.status, 1);
    assert.match(r.stdout, /::error file=.*## 설치/);
  });
  withRepo({ 'v9.9.9.md': SOURCE }, (dir) => {
    const r = run(['check', 'v9.9.9'], dir);
    assert.equal(r.status, 0, r.stdout);
    assert.equal(r.stdout, 'path=docs/releases/v9.9.9.md\n');
  });
});

test('sha256sum 출력에서 해시를 읽는다', () => {
  assert.equal(readSha256(`${SHA}  next-set-v9.9.9.apk\n`), SHA);
  assert.throws(() => readSha256('없음'), NotesError);
});

test('apksigner 출력에서 인증서 지문을 콜론 꼴 대문자로 읽는다', () => {
  assert.equal(
    readCertSha256(SIGNER),
    '01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF',
  );
});

test('서명자 지문이 없거나 둘 이상이면 거부한다', () => {
  assert.throws(() => readCertSha256('Verifies\n'), NotesError);
  const two = `${SIGNER}Signer #2 certificate SHA-256 digest: ${'f'.repeat(64)}\n`;
  assert.throws(() => readCertSha256(two), NotesError);
});

// build-tools 37의 apksigner는 서명자 줄을 `V2 Signer: certificate …` 꼴로 낸다(#188).
const CERT = '0123456789abcdef'.repeat(4);
const CERT_COLON = '01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF';
const signerV = (scheme, digest = CERT) => `${scheme} Signer: certificate DN: CN=Example
${scheme} Signer: certificate SHA-256 digest: ${digest}
${scheme} Signer: certificate SHA-1 digest: ${'1'.repeat(40)}
${scheme} Signer: certificate MD5 digest: ${'2'.repeat(32)}
`;

test('서명 방식이 붙은 apksigner 출력(V2 Signer:)에서도 인증서 지문을 읽는다', () => {
  assert.equal(readCertSha256(signerV('V2')), CERT_COLON);
});

test('서명 방식마다 같은 지문이 나오면 하나로 본다', () => {
  assert.equal(readCertSha256(signerV('V2') + signerV('V3') + signerV('V3.1')), CERT_COLON);
});

test('서명 방식마다 지문이 다르면 거부한다', () => {
  assert.throws(() => readCertSha256(signerV('V2') + signerV('V3', 'f'.repeat(64))), NotesError);
});

test('SHA-1·MD5 줄만 있으면 거부한다', () => {
  const noSha256 = signerV('V2').split('\n').filter((line) => !line.includes('SHA-256')).join('\n');
  assert.throws(() => readCertSha256(noSha256), NotesError);
  const legacyNoSha256 = SIGNER.split('\n').filter((line) => !line.includes('SHA-256')).join('\n');
  assert.throws(() => readCertSha256(legacyNoSha256), NotesError);
});

test('자리표시를 채우고 PR 목록을 접은 절로 붙인다', () => {
  const notes = buildNotes(SOURCE, { apkSha256: SHA, certSha256: 'AA:BB', prList: "## What's Changed\n* 지어낸 PR\n" });
  assert.ok(notes.includes(`SHA-256 \`${SHA}\``));
  assert.ok(notes.includes('서명 인증서 SHA-256: `AA:BB`'));
  assert.ok(!notes.includes('{{'));
  assert.ok(notes.endsWith("<details><summary>병합된 PR 전체 목록</summary>\n\n## What's Changed\n* 지어낸 PR\n\n</details>\n"));
  assert.ok(notes.indexOf('## 알려진 한계') < notes.indexOf('<details>'));
});

test('PR 목록이 비면 접은 절을 붙이지 않는다', () => {
  const notes = buildNotes(SOURCE, { apkSha256: SHA, certSha256: 'AA:BB', prList: '\n' });
  assert.ok(!notes.includes('<details>'));
});

test('형식이 틀린 원본으로는 노트를 만들지 않는다', () => {
  assert.throws(() => buildNotes(SOURCE.replace('{{CERT_SHA256}}', ''), { apkSha256: SHA, certSha256: 'AA', prList: '' }), NotesError);
});

test('build 명령이 파일을 읽어 노트를 쓴다', () => {
  withRepo({ 'v9.9.9.md': SOURCE }, (dir) => {
    writeFileSync(join(dir, 'sha'), `${SHA}  next-set-v9.9.9.apk\n`);
    writeFileSync(join(dir, 'signer'), SIGNER);
    writeFileSync(join(dir, 'prs'), '* 지어낸 PR\n');
    const r = run(['build', 'v9.9.9', '--apk-sha256', 'sha', '--signer', 'signer', '--pr-list', 'prs', '--out', 'notes.md'], dir);
    assert.equal(r.status, 0, r.stdout + r.stderr);
    const notes = readFileSync(join(dir, 'notes.md'), 'utf8');
    assert.ok(notes.includes(SHA));
    assert.ok(notes.includes('01:23:45'));
    assert.ok(notes.includes('* 지어낸 PR'));
  });
});

test('사용법이 틀리면 2로 끝난다', () => {
  assert.equal(run(['build', 'v9.9.9'], repoRoot).status, 2);
  assert.equal(run([], repoRoot).status, 2);
});

test('저장소의 노트 원본은 모두 형식 검사를 통과한다', () => {
  const dir = join(repoRoot, 'docs/releases');
  const files = readdirSync(dir).filter((f) => f.endsWith('.md'));
  assert.ok(files.includes('v0.1.0.md'));
  for (const f of files) {
    assert.deepEqual(checkSource(readFileSync(join(dir, f), 'utf8')), [], f);
  }
});
