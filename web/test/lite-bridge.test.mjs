import test from 'node:test';
import assert from 'node:assert/strict';
import { createLiteBridge } from '../src/lite-bridge.mjs';

test('Lite adapter keeps existing Electron API and browser behavior', () => {
  const electron = { launch() {} };
  assert.equal(createLiteBridge({ mmineLite: electron }), electron);
  assert.equal(createLiteBridge({}), null);
});

test('Android adapter converts memory, versions, mods and rejects unsafe launch memory', async () => {
  let launch;
  const host = {
    confirm: () => true,
    AndroidBridge: {
      getDeviceRamMb: () => 4096,
      getInstalledVersions: () => JSON.stringify([{ version: '1.20.1' }, '1.19.4']),
      getInstanceMods: () => JSON.stringify(['x.jar', 'y.jar.disabled']),
      toggleMod: () => true,
      launchGame: (s) => {
        launch = JSON.parse(s);
      },
    },
  };
  const api = createLiteBridge(host);
  assert.equal(await api.systemMemory(), 4096 * 1024 ** 2);
  assert.deepEqual(await api.versions(), ['1.20.1', '1.19.4']);
  assert.equal((await api.listMods({ loader: 'fabric', version: '1.20.1' }))[1].enabled, false);
  await api.launch({ memory: 3 });
  assert.equal(launch.memoryMb, 3072);
  await assert.rejects(api.launch({ memory: 4 }), /75%/);
  await assert.rejects(api.chooseJava(), /не подключена/);
});

test('Android versions prefer the remote manifest and fall back to installed', async () => {
  const host = {
    AndroidBridge: {
      getDeviceRamMb: () => 4096,
      fetchLatestVersions: () => JSON.stringify(['1.21.4', '1.21.1']),
      getInstalledVersions: () => JSON.stringify(['1.20.1']),
    },
  };
  assert.deepEqual(await createLiteBridge(host).versions(), ['1.21.4', '1.21.1']);

  const offline = {
    AndroidBridge: {
      getDeviceRamMb: () => 4096,
      fetchLatestVersions: () => {
        throw new Error('offline');
      },
      getInstalledVersions: () => JSON.stringify(['1.20.1']),
    },
  };
  assert.deepEqual(await createLiteBridge(offline).versions(), ['1.20.1']);
});

test('Android adapter exposes profiles, templates, renderers and cache', async () => {
  const calls = [];
  const host = {
    AndroidBridge: {
      getDeviceRamMb: () => 8192,
      getProfiles: () => JSON.stringify([{ name: 'Player', uuid: 'uuid', type: 'offline' }]),
      saveProfile: (s) => {
        calls.push(['saveProfile', JSON.parse(s)]);
        return true;
      },
      getTemplates: () => JSON.stringify([{ name: 'T' }]),
      saveTemplates: (s) => {
        calls.push(['saveTemplates', JSON.parse(s)]);
        return true;
      },
      getRenderers: () => JSON.stringify([{ id: 'mobileglues', name: 'MobileGlues' }]),
      openControlEditor: () => {
        calls.push(['openControlEditor']);
      },
      clearCache: () => 1234,
      listWorlds: () => JSON.stringify(['My World']),
      maintenanceStats: () => JSON.stringify({ libraries: 1, logs: 2, crashes: 3 }),
      maintenanceClear: () => 42,
    },
  };
  const api = createLiteBridge(host);
  assert.deepEqual(await api.getProfiles(), [{ name: 'Player', uuid: 'uuid', type: 'offline' }]);
  await api.saveProfile({ name: 'Player' });
  assert.deepEqual(await api.getTemplates(), [{ name: 'T' }]);
  await api.saveTemplates([{ name: 'T' }]);
  assert.deepEqual(await api.getRenderers(), [{ id: 'mobileglues', name: 'MobileGlues' }]);
  await api.openControlEditor();
  assert.equal(await api.clearCache({ loader: 'vanilla', version: '1.20.1' }), 1234);
  assert.deepEqual(await api.listWorlds({ loader: 'vanilla', version: '1.20.1' }), ['My World']);
  assert.deepEqual(await api.maintenanceStats({ loader: 'vanilla', version: '1.20.1' }), { libraries: 1, logs: 2, crashes: 3 });
  assert.equal(await api.maintenanceClear({ loader: 'vanilla', version: '1.20.1' }, 'logs'), 42);
  assert.deepEqual(calls[0], ['saveProfile', { name: 'Player' }]);
  assert.deepEqual(calls[1], ['saveTemplates', [{ name: 'T' }]]);
  assert.deepEqual(calls[2], ['openControlEditor']);
});

test('Android events are parsed, unsubscribed and unknown or malformed data ignored', () => {
  const host = { AndroidBridge: {} };
  const api = createLiteBridge(host);
  const events = [];
  const off = api.onProgress((x) => events.push(x));
  host.onNativeEvent('bad');
  host.onNativeEvent(JSON.stringify({ type: 'DOWNLOAD_PROGRESS', stage: 'Загрузка', percent: 25 }));
  off();
  host.onNativeEvent({ type: 'DOWNLOAD_PROGRESS', stage: 'ignored' });
  assert.deepEqual(events, ['Загрузка · 25%']);
});
