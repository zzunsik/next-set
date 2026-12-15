import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  ALLOWED_FILE,
  compare,
  packageFromBadging,
  packageFromManifest,
  parseAllowed,
  permissionsFromBadging,
  permissionsFromManifest,
  resolveAllowed,
} from './permissions.mjs';

test('허용 목록 파일은 주석과 빈 줄을 건너뛴다', () => {
  assert.deepEqual(parseAllowed('# 주석\n\nandroid.permission.A\n  android.permission.B  \n'), ['android.permission.A', 'android.permission.B']);
});

test('저장소의 허용 목록에 인터넷 권한이 있다', () => {
  assert.ok(parseAllowed(readFileSync(ALLOWED_FILE, 'utf8')).includes('android.permission.INTERNET'));
});

test('매니페스트에서 권한 이름을 읽는다', () => {
  const xml = `<manifest>
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission
        android:name="android.permission.VIBRATE" />
    <uses-permission-sdk-23 android:name="android.permission.CAMERA" />
    <permission android:name="x.y.OWN" />
  </manifest>`;
  assert.deepEqual(permissionsFromManifest(xml), ['android.permission.INTERNET', 'android.permission.VIBRATE', 'android.permission.CAMERA']);
});

test('badging에서 요청한 권한만 읽는다', () => {
  const text = [
    "package: name='io.github.zzunsik.nextset' versionCode='100' versionName='0.1.0'",
    "uses-permission: name='android.permission.INTERNET'",
    "uses-permission: name='android.permission.WAKE_LOCK' maxSdkVersion='30'",
    "uses-implied-permission: name='android.permission.READ_EXTERNAL_STORAGE' reason='x'",
  ].join('\n');
  assert.deepEqual(permissionsFromBadging(text), ['android.permission.INTERNET', 'android.permission.WAKE_LOCK']);
});

test('더 있거나 빠진 권한을 찾는다', () => {
  assert.deepEqual(compare(['a', 'b'], ['a', 'b']), { extra: [], missing: [] });
  assert.deepEqual(compare(['a', 'c'], ['a', 'b']), { extra: ['c'], missing: ['b'] });
});

test('허용 목록의 ${applicationId}를 빌드의 패키지 이름으로 바꾼다(#176)', () => {
  const allowed = ['android.permission.INTERNET', '${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'];
  assert.deepEqual(resolveAllowed(allowed, 'io.github.zzunsik.nextset'), [
    'android.permission.INTERNET',
    'io.github.zzunsik.nextset.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
  ]);
  assert.deepEqual(resolveAllowed(allowed, 'io.github.zzunsik.nextset.debug')[1], 'io.github.zzunsik.nextset.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION');
  assert.throws(() => resolveAllowed(allowed, undefined));
  assert.deepEqual(resolveAllowed(['android.permission.INTERNET'], undefined), ['android.permission.INTERNET']);
});

test('매니페스트와 badging에서 패키지 이름을 읽는다', () => {
  const xml = `<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="io.github.zzunsik.nextset"
    android:versionCode="100" >`;
  assert.equal(packageFromManifest(xml), 'io.github.zzunsik.nextset');
  assert.equal(packageFromBadging("package: name='io.github.zzunsik.nextset.debug' versionCode='100'\n"), 'io.github.zzunsik.nextset.debug');
});

test('저장소의 허용 목록에서 앱 전용 권한은 릴리스 패키지 이름으로 풀린다', () => {
  const allowed = resolveAllowed(parseAllowed(readFileSync(ALLOWED_FILE, 'utf8')), 'io.github.zzunsik.nextset');
  assert.ok(allowed.includes('io.github.zzunsik.nextset.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'));
});
