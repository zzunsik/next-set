import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { ALLOWED_FILE, compare, parseAllowed, permissionsFromBadging, permissionsFromManifest } from './permissions.mjs';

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
