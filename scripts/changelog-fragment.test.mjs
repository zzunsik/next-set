// changelog-fragment.mjs의 자체 테스트. 실행: node --test scripts/changelog-fragment.test.mjs
// 임시 git 저장소에 PR 모양의 커밋을 만들어 명령을 그대로 돌린다.

import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { afterEach, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';

import { mergeIntoNotes, needsFragment, parseFragment } from './changelog-fragment.mjs';
import { checkSource } from './release-notes.mjs';

const SCRIPT = fileURLToPath(new URL('./changelog-fragment.mjs', import.meta.url));
const FEATURE = '## 바뀐 기능\n- **새 것** — 설명.\n';
const BUG = '## 고친 버그\n- 어긋나던 문제.\n';

let dir;
let base;

const git = (...args) => execFileSync('git', ['-c', 'user.name=t', '-c', 'user.email=t@example.com', ...args], { cwd: dir, encoding: 'utf8' }).trim();

function write(files) {
  for (const [path, text] of Object.entries(files)) {
    mkdirSync(dirname(join(dir, path)), { recursive: true });
    writeFileSync(join(dir, path), text);
  }
}

function commit(files) {
  write(files);
  git('add', '.');
  git('commit', '-q', '--allow-empty', '-m', 'x');
  return git('rev-parse', 'HEAD');
}

function run(args, env = {}) {
  const r = spawnSync(process.execPath, [SCRIPT, ...args], { cwd: dir, env: { ...process.env, ...env }, encoding: 'utf8' });
  return { status: r.status, out: r.stdout + r.stderr };
}

const check = (title, head) => run(['check', '--base', base, '--head', head], { PR_TITLE: title });

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), 'changelog-'));
  git('init', '-q');
  base = commit({ 'changelog.d/README.md': '# 안내\n', 'changelog.d/5-old.md': BUG, 'docs/releases/v0.1.0.md': '# 옛 노트\n' });
});

afterEach(() => rmSync(dir, { recursive: true, force: true }));

test('조각 없는 feat·fix PR은 실패하고 나머지 종류는 통과한다', () => {
  const head = commit({ 'a.kt': 'x' });
  for (const title of ['feat: 새 화면 (#7)', 'fix: 고침 (#7)', 'feat(ui): 새 화면', 'fix!: 고침', 'Feat: 새 화면']) {
    const r = check(title, head);
    assert.equal(r.status, 1, title);
    assert.match(r.out, /새 조각이 있어야 합니다/);
  }
  for (const title of ['chore: 설정', 'docs: 문서', 'test: 추가', 'refactor: 정리', 'chore: bump x', 'release: v0.3.0', 'feature 설명']) {
    assert.equal(check(title, head).status, 0, title);
  }
});

test('새 조각을 더한 feat PR은 통과하고, 있던 조각만 고치면 실패한다', () => {
  assert.equal(check('feat: 새 화면', commit({ 'changelog.d/5-old.md': FEATURE })).status, 1);
  assert.equal(check('feat: 새 화면', commit({ 'changelog.d/7-새-화면.md': FEATURE })).status, 0);
});

test('base가 앞서 가며 더한 조각은 이 PR의 조각으로 세지 않는다', () => {
  const head = commit({ 'a.kt': 'x' });
  git('checkout', '-q', '-b', 'newer', base);
  base = commit({ 'changelog.d/8-other.md': FEATURE });
  assert.equal(check('feat: 새 화면', head).status, 1);
});

test('릴리스 노트 원본을 새로 더한 fix PR(핫픽스)은 조각이 없어도 된다', () => {
  assert.equal(check('fix: 고침', commit({ 'docs/releases/v0.1.0.md': '# 고침\n' })).status, 1);
  assert.equal(check('fix: 고침', commit({ 'docs/releases/v0.1.1.md': '# 새 노트\n' })).status, 0);
});

test('PR 제목은 API의 현재 값을 먼저 쓴다', () => {
  const head = commit({ 'a.kt': 'x' });
  const json = join(dir, '.git', 'pr.json');
  writeFileSync(json, JSON.stringify({ title: 'chore: 설정' }));
  assert.equal(run(['check', '--base', base, '--head', head, '--pr-json', json], { PR_TITLE: 'feat: 새 화면' }).status, 0);
});

test('형식이 틀린 조각은 chore PR에서도 실패한다', () => {
  assert.equal(run(['lint']).status, 0);
  const r = check('chore: 설정', commit({ 'changelog.d/no-number.md': FEATURE }));
  assert.equal(r.status, 1);
  assert.match(r.out, /changelog\.d\/no-number\.md: 이름은/);
});

test('조각 형식: 두 절과 목록만 받는다', () => {
  assert.deepEqual(parseFragment(`${FEATURE}  - 하위\n\n${BUG}`).errors, []);
  for (const bad of ['', '그냥 글\n', '## 바뀐 기능\n', '## 바뀐 기능\n문장\n', '## 기타\n- x\n', `머리말\n${BUG}`, `${BUG}${BUG}`]) {
    assert.notDeepEqual(parseFragment(bad).errors, [], JSON.stringify(bad));
  }
  assert.equal(needsFragment(undefined), false);
});

test('collect는 새 노트를 만들고 조각만 지운다', () => {
  write({ 'changelog.d/12-b.md': `${FEATURE}\n${BUG}`, 'changelog.d/9-a.md': '## 바뀐 기능\n- 먼저.\n  - 하위.\n' });
  assert.equal(run(['collect', 'v0.3.0']).status, 0);
  assert.deepEqual(readdirSync(join(dir, 'changelog.d')), ['README.md']);
  const notes = readFileSync(join(dir, 'docs/releases/v0.3.0.md'), 'utf8');
  assert.ok(notes.includes('## 바뀐 기능\n- 먼저.\n  - 하위.\n- **새 것** — 설명.\n\n## 고친 버그\n- 어긋나던 문제.\n- 어긋나던 문제.\n\n## 알려진 한계\n'), notes);
  // 손으로 채울 자리가 남아 있으면 노트 형식 검사가 막고, 채우면 통과한다.
  assert.match(checkSource(notes).join(), /모르는 자리표시/);
  assert.deepEqual(checkSource(notes.replaceAll(/\{\{(?!APK_|CERT_)[^}]*\}\}/g, '채움')), []);
});

test('시험판 뒤에 다시 모으면 같은 정식판 노트의 절 끝에 더한다', () => {
  assert.equal(run(['collect', 'v0.3.0-rc.1']).status, 0);
  assert.equal(existsSync(join(dir, 'docs/releases/v0.3.0-rc.1.md')), false);
  write({ 'changelog.d/13-c.md': `${FEATURE}${BUG.replace('어긋나던', '늦던')}` });
  assert.equal(run(['collect', 'v0.3.0']).status, 0);
  const notes = readFileSync(join(dir, 'docs/releases/v0.3.0.md'), 'utf8');
  assert.ok(notes.includes('## 바뀐 기능\n- **새 것** — 설명.\n\n## 고친 버그\n- 어긋나던 문제.\n- 늦던 문제.\n\n## 알려진 한계\n'), notes);
});

test('collect는 틀린 조각, 틀린 태그, 넣을 자리가 없는 노트에서 아무것도 바꾸지 않는다', () => {
  assert.equal(run(['collect', '0.3.0']).status, 1);
  write({ 'docs/releases/v0.4.0.md': '# 한계 절 없음\n' });
  assert.equal(run(['collect', 'v0.4.0']).status, 1);
  assert.equal(readFileSync(join(dir, 'docs/releases/v0.4.0.md'), 'utf8'), '# 한계 절 없음\n');
  write({ 'changelog.d/14-d.md': '문장\n' });
  assert.equal(run(['collect', 'v0.3.0']).status, 1);
  assert.equal(existsSync(join(dir, 'docs/releases/v0.3.0.md')), false);
  assert.deepEqual(readdirSync(join(dir, 'changelog.d')).sort(), ['14-d.md', '5-old.md', 'README.md']);
});

test('조각이 없으면 collect가 실패한다', () => {
  rmSync(join(dir, 'changelog.d/5-old.md'));
  assert.equal(run(['collect', 'v0.3.0']).status, 1);
});

test('마지막 절에 더할 때도 자리를 지킨다', () => {
  const merged = mergeIntoNotes('# x\n\n## 알려진 한계\n- a\n\n## 고친 버그\n- b\n', new Map([['## 고친 버그', ['- c']]]));
  assert.equal(merged, '# x\n\n## 알려진 한계\n- a\n\n## 고친 버그\n- b\n- c\n');
});

test('절 안 코드 블록의 # 줄을 제목으로 보지 않는다', () => {
  for (const code of ['  ```bash\n# note\n  ```', '~~~\n# note\n```\n~~~', '````\n```\n# note\n````', '```한 줄```']) {
    const block = `## 고친 버그\n- b\n\n${code}\n`;
    const merged = mergeIntoNotes(`# x\n\n${block}\n## 알려진 한계\n- a\n`, new Map([['## 고친 버그', ['- c']]]));
    assert.equal(merged, `# x\n\n${block}- c\n\n## 알려진 한계\n- a\n`, code);
  }
});

test('사용법이 틀리거나 커밋을 못 찾으면 2로 끝난다', () => {
  assert.equal(run([]).status, 2);
  assert.equal(run(['check', '--base', base]).status, 2);
  assert.equal(run(['check', '--base', base, '--head', 'nope'], { PR_TITLE: 'feat: x' }).status, 2);
});
