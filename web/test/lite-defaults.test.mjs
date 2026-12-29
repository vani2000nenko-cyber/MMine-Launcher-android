import test from 'node:test';
import assert from 'node:assert/strict';
import {
  FALLBACK_VERSIONS,
  isLiteVersion,
  readLiteSettings,
  applyStartup,
  safeMemory,
  needsMemoryWarning,
} from '../src/lite-defaults.mjs';
import { pickJava, requiredJava, mergeTemplate } from '../src/lite-java.mjs';

test('Lite versions: numeric releases from 1.7 onward', () => {
  for (const v of ['1.7', '1.7.2', '1.7.10', '1.8', '1.16.5', '1.21.1', '26.1', '26.1.2']) {
    assert.equal(isLiteVersion(v), true, v);
  }
  for (const v of ['1.6.4', '1.6.99', '1.0', '0.30', '1.7-pre1', '24w01a', '../1.20.1', '1.7.10/../../etc', '']) {
    assert.equal(isLiteVersion(v), false, v);
  }
  assert.ok(FALLBACK_VERSIONS.every(isLiteVersion));
});

test('fresh Lite defaults use Player and preserve existing settings', () => {
  const fresh = readLiteSettings(null);
  assert.equal(fresh.isNew, true);
  assert.equal(fresh.data.username, 'Player');
  assert.deepEqual(fresh.data.profiles, ['Player']);
  assert.notEqual(fresh.data.version, '1.7.10');

  const saved = {
    directory: 'android:app-storage',
    version: '1.16.5',
    memory: 1,
    username: 'Alex',
    profiles: ['Alex', 'Steve'],
    templates: [{ name: 'Old', version: '1.7.10' }],
    other: 'kept',
  };
  const existing = readLiteSettings(JSON.stringify(saved));
  assert.equal(existing.isNew, false);
  assert.deepEqual({ ...existing.data, ...saved }, existing.data);
  assert.deepEqual(applyStartup(existing.data, { directory: 'default', bytes: 8 * 1024 ** 3, latest: '26.2', isNew: false }), existing.data);

  const noProfiles = readLiteSettings(JSON.stringify({ username: 'Alex' }));
  assert.equal(noProfiles.data.username, 'Player');
  assert.deepEqual(noProfiles.data.profiles, ['Player']);
});

test('startup applies latest release and RAM only to untouched new-install preferences', () => {
  const d = readLiteSettings(null).data;
  assert.equal(safeMemory(8 * 1024 ** 3), 4);
  assert.equal(safeMemory(4 * 1024 ** 3), 2);
  assert.equal(safeMemory(2 * 1024 ** 3), 1);
  assert.equal(safeMemory(0), 2);
  assert.equal(applyStartup(d, { bytes: 8 * 1024 ** 3, isNew: true }).memory, 4);
  assert.equal(applyStartup(d, { latest: '26.2', isNew: true }).version, '26.2');
  assert.equal(applyStartup({ ...d, memory: 1 }, { bytes: 8 * 1024 ** 3, isNew: true, memoryTouched: true }).memory, 1);
  assert.equal(applyStartup({ ...d, version: '1.8.9' }, { latest: '26.2', isNew: true, versionTouched: true }).version, '1.8.9');
  assert.equal(applyStartup({ ...d, directory: 'manual' }, { directory: 'default' }).directory, 'manual');
  assert.equal(applyStartup(d, { latest: '26.2-snapshot', isNew: true }).version, d.version);
});

test('low-memory warning applies to modern releases', () => {
  for (const [version, ram, expected] of [
    ['1.17.1', 1, false],
    ['1.18', 1, true],
    ['1.21.4', 1, true],
    ['26.2', 1, true],
    ['26.2', 2, false],
    ['invalid', 1, false],
  ]) {
    assert.equal(needsMemoryWarning(version, ram), expected, version);
  }
});

test('auto Java selection and template overrides preserve explicit global settings', () => {
  const java = [
    { path: 'java21', major: 21 },
    { path: 'java8', major: 8 },
    { path: 'java17', major: 17 },
    { path: 'java25', major: 25 },
  ];
  assert.equal(requiredJava('1.16.5'), 8);
  assert.equal(requiredJava('1.17'), 17);
  assert.equal(requiredJava('1.20.4'), 17);
  assert.equal(requiredJava('1.20.5'), 21);
  assert.equal(requiredJava('26.2'), 25);
  assert.equal(pickJava(java, '1.16.5').path, 'java8');
  assert.equal(pickJava(java, '1.20.4').path, 'java17');
  assert.equal(pickJava(java, '1.20.5').path, 'java21');
  assert.equal(pickJava([], '1.20.1'), null);

  const data = { directory: '/old', memory: 3, launchSettings: { javaPath: 'java17', jvmArgs: '[]', gc: 'g1' } };
  const t = { directoryOverride: '/new', memoryOverride: 4, launchOverrides: { javaPath: 'java21', jvmArgs: '["-Dtest=true"]', afterLaunch: 'close' } };
  const result = mergeTemplate(data, t);
  assert.equal(result.directory, '/new');
  assert.equal(result.memory, 4);
  assert.equal(result.launchSettings.javaPath, 'java21');
  assert.equal(result.launchSettings.gc, 'g1');
  assert.equal(result.launchSettings.afterLaunch, undefined);
  assert.equal(mergeTemplate(data, {}).directory, '/old');
  assert.equal(data.launchSettings.javaPath, 'java17');
});
