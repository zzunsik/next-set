#!/usr/bin/env node
// 앱이 요청하는 권한이 config/allowed-permissions.txt와 정확히 같은지 본다(DATA-02).
// 단위 테스트(ManifestPermissionTest)는 디버그 매니페스트를 보고, 이 스크립트는 CI와 릴리스 워크플로에서
// 릴리스 매니페스트와 만든 APK를 본다. 허용 목록은 한 파일에만 둔다.
//
// 사용:
//   node scripts/permissions.mjs manifest <병합된 AndroidManifest.xml>
//   node scripts/permissions.mjs badging <aapt2 dump badging 출력 파일>
// 종료 코드: 0 같음, 1 다름, 2 사용법 오류.
//
// Node 내장 모듈만 쓴다. 자체 테스트는 scripts/permissions.test.mjs다.

import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
export const ALLOWED_FILE = join(ROOT, 'config', 'allowed-permissions.txt');

// 허용 목록 파일을 읽는다. 빈 줄과 #로 시작하는 줄은 건너뛴다.
export function parseAllowed(text) {
  return text
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) => l && !l.startsWith('#'));
}

// 허용 목록의 ${applicationId}를 검사하는 빌드의 패키지 이름으로 바꾼다(#176). 디버그 빌드는 패키지 이름이 달라서
// 앱 전용 권한(<패키지>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION)의 이름도 다르다.
export const APPLICATION_ID_PLACEHOLDER = '${applicationId}';
export function resolveAllowed(allowed, applicationId) {
  if (allowed.some((p) => p.includes(APPLICATION_ID_PLACEHOLDER)) && !applicationId) {
    throw new Error('허용 목록에 ${applicationId}가 있는데 패키지 이름을 읽지 못했습니다.');
  }
  return allowed.map((p) => p.split(APPLICATION_ID_PLACEHOLDER).join(applicationId));
}

// 병합된 매니페스트의 <manifest package="...">.
export function packageFromManifest(xml) {
  return xml.match(/<manifest\s[^>]*\bpackage="([^"]+)"/)?.[1];
}

// aapt2 dump badging 출력의 package: name='...'.
export function packageFromBadging(text) {
  return text.match(/^package: name='([^']+)'/m)?.[1];
}

// 병합된 매니페스트의 <uses-permission>과 <uses-permission-sdk-23>의 android:name. 둘 다 요청하는 권한이다.
export function permissionsFromManifest(xml) {
  return [...xml.matchAll(/<uses-permission(?:-sdk-23)?\s[^>]*\bandroid:name="([^"]+)"/g)].map((m) => m[1]);
}

// aapt2 dump badging 출력의 uses-permission: name='...' 이름들. uses-implied-permission은 요청한 권한이 아니라 뺀다.
export function permissionsFromBadging(text) {
  return [...text.matchAll(/^uses-permission: name='([^']+)'/gm)].map((m) => m[1]);
}

// 둘을 견준다. 빠진 것과 더 있는 것을 돌려준다.
export function compare(actual, allowed) {
  const a = new Set(actual);
  const b = new Set(allowed);
  return {
    extra: [...a].filter((p) => !b.has(p)).sort(),
    missing: [...b].filter((p) => !a.has(p)).sort(),
  };
}

function main(argv) {
  const [kind, file] = argv;
  if (!file || (kind !== 'manifest' && kind !== 'badging')) {
    console.error('사용: node scripts/permissions.mjs manifest|badging <파일>');
    return 2;
  }
  const text = readFileSync(file, 'utf8');
  const actual = kind === 'manifest' ? permissionsFromManifest(text) : permissionsFromBadging(text);
  const applicationId = kind === 'manifest' ? packageFromManifest(text) : packageFromBadging(text);
  const allowed = resolveAllowed(parseAllowed(readFileSync(ALLOWED_FILE, 'utf8')), applicationId);
  const { extra, missing } = compare(actual, allowed);
  console.log(`요청 권한: ${[...new Set(actual)].sort().join(', ')}`);
  if (extra.length || missing.length) {
    if (extra.length) console.error(`허용 목록에 없는 권한: ${extra.join(', ')}`);
    if (missing.length) console.error(`허용 목록에 있지만 요청하지 않는 권한: ${missing.join(', ')}`);
    console.error('권한을 바꿨으면 config/allowed-permissions.txt를 함께 고치고 PR에 이유를 적습니다(DATA-02).');
    return 1;
  }
  return 0;
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exit(main(process.argv.slice(2)));
}
