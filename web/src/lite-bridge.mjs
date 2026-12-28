// Android WebView adapter for the Lite UI.
//
// The desktop build uses `window.mmineLite` (Electron preload). On Android the
// native side exposes `window.AndroidBridge` (see docs/BRIDGE-CONTRACT.md) and
// this adapter translates it to the same shape the UI expects. The bridge is
// only attached to the trusted local page served from app assets; the native
// side re-validates every argument, so this adapter is a convenience layer,
// not a security boundary.
export function createLiteBridge(host) {
  const native = host.AndroidBridge;
  if (!native) return host.mmineLite || null;
  const unsupported = async () => {
    throw new Error('Эта функция ещё не подключена в MMine Mobile.');
  };
  const call = (name, ...args) => {
    if (typeof native[name] !== 'function') throw new Error(`Android: функция ${name} не подключена.`);
    return native[name](...args);
  };
  const json = (name, ...args) => {
    const value = call(name, ...args);
    try {
      return JSON.parse(value);
    } catch {
      throw new Error(`Android: некорректный ответ ${name}.`);
    }
  };
  const success = (name, ...args) => {
    if (call(name, ...args) !== true) throw new Error(`Android: не удалось выполнить ${name}.`);
    return true;
  };
  const listeners = new Map();
  const old = host.onNativeEvent;
  const dispatch = (raw) => {
    let event = raw;
    if (typeof raw === 'string') {
      try {
        event = JSON.parse(raw);
      } catch {
        return;
      }
    }
    if (!event || typeof event !== 'object') return;
    for (const cb of listeners.get(event.type) || []) cb(event);
  };
  host.onNativeEvent = (raw) => {
    dispatch(raw);
    if (typeof old === 'function') old(raw);
  };
  const subscribe = (name, cb) => {
    if (!listeners.has(name)) listeners.set(name, new Set());
    listeners.get(name).add(cb);
    return () => listeners.get(name)?.delete(cb);
  };
  const ram = () => {
    const mb = Number(call('getDeviceRamMb'));
    if (!Number.isFinite(mb) || mb <= 0) throw new Error('Android: объём памяти неизвестен.');
    return mb;
  };
  const stringList = (value, name) => {
    if (!Array.isArray(value)) throw new Error(`Android: список недоступен (${name}).`);
    return value.map((x) => (typeof x === 'string' ? x : x?.version)).filter((x) => typeof x === 'string');
  };
  return {
    platform: 'android',
    systemMemory: async () => ram() * 1024 ** 2,
    scanJava: async () => ({ java: [], totalMemory: ram() / 1024 }),
    defaultDirectory: async () => 'android:app-storage',
    // Prefer the live Mojang manifest (native fetch); fall back to versions
    // already present in app storage when offline or when the native method
    // is unavailable. The UI filters to releases >= 1.7.
    versions: async () => {
      if (typeof native.fetchLatestVersions === 'function') {
        try {
          const remote = stringList(json('fetchLatestVersions'), 'fetchLatestVersions');
          if (remote.length) return remote;
        } catch {
          // Offline or manifest unavailable: use installed versions below.
        }
      }
      return stringList(json('getInstalledVersions'), 'getInstalledVersions');
    },
    listMods: async (o) => {
      const value = json('getInstanceMods', o.loader, o.version);
      if (!Array.isArray(value)) throw new Error('Android: список модов недоступен.');
      return value.map((x) => (typeof x === 'string' ? { name: x, enabled: !x.endsWith('.disabled') } : x));
    },
    toggleMod: async (o, name) => success('toggleMod', o.loader, o.version, name),
    deleteMod: async (o, name) => {
      if (!host.confirm(`Удалить ${name}? Это действие необратимо.`)) return false;
      return success('deleteMod', o.loader, o.version, name);
    },
    // Import is asynchronous on Android (SAF picker): the native side reports
    // the result through the FILE_IMPORTED event (see onFileImported).
    importMods: async (o) => {
      call('importFile', 'mod', o.loader, o.version);
      return null;
    },
    importWorld: async (o, type) => {
      if (type !== 'zip') throw new Error('Android: импорт мира доступен только из ZIP.');
      call('importFile', 'world', o.loader, o.version);
      return null;
    },
    launch: async (o) => {
      const mb = Number(o.memory) * 1024;
      if (!Number.isFinite(mb) || mb <= 0 || mb > ram() * 0.75)
        throw new Error('Память игры превышает 75% физической памяти устройства.');
      call('launchGame', JSON.stringify({ ...o, memoryMb: mb }));
      return true;
    },
    listWorlds: async (o) => stringList(json('listWorlds', o.loader, o.version), 'listWorlds'),
    maintenanceStats: async (o) => json('maintenanceStats', o.loader, o.version),
    maintenanceClear: async (o, kind) => {
      const bytes = Number(call('maintenanceClear', o.loader, o.version, kind));
      if (!Number.isFinite(bytes) || bytes < 0) throw new Error('Android: не удалось очистить данные.');
      return bytes;
    },
    // Spec §4.1–4.3: native profile/template storage, renderers, control
    // editor and one-shot cache clearing. The Lite UI still keeps its own
    // localStorage copy; these methods are the native source of truth used
    // by the Zalith integration (see docs/BRIDGE-CONTRACT.md).
    getProfiles: async () => json('getProfiles'),
    saveProfile: async (profile) => success('saveProfile', JSON.stringify(profile)),
    getTemplates: async () => json('getTemplates'),
    saveTemplates: async (templates) => success('saveTemplates', JSON.stringify(templates)),
    getRenderers: async () => json('getRenderers'),
    openControlEditor: async () => {
      call('openControlEditor');
      return true;
    },
    clearCache: async (o) => {
      const bytes = Number(call('clearCache', o.loader, o.version));
      if (!Number.isFinite(bytes) || bytes < 0) throw new Error('Android: не удалось очистить кэш.');
      return bytes;
    },
    onProgress: (cb) =>
      subscribe('DOWNLOAD_PROGRESS', (e) =>
        cb([e.stage, Number.isFinite(e.percent) ? `${e.percent}%` : null].filter(Boolean).join(' · ')),
      ),
    onCrash: (cb) =>
      subscribe('GAME_CRASHED', (e) =>
        cb({ summary: `Игра завершилась с кодом ${e.exitCode ?? '?'}`, excerpt: String(e.log || '') }),
      ),
    onFileImported: (cb) => subscribe('FILE_IMPORTED', cb),
    chooseDirectory: unsupported,
    chooseSkin: unsupported,
    chooseJava: unsupported,
    openInstance: unsupported,
    serverStatus: unsupported,
    exportTemplate: unsupported,
    importTemplate: unsupported,
    openLog: unsupported,
    disableCrashMod: unsupported,
    sync: unsupported,
  };
}
