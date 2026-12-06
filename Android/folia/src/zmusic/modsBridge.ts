import type { ModRuntimeInfo } from '../mods/types';

// src/zmusic/modsBridge.ts
// 把宿主的 Folium 文件和确认接到 clientLoader 已经在用的模组桥。
// 不创建 window.electron：播放页里不少桌面调用只在 electron 为空时跳过，
// 塞一个只有 mods 的对象会把那些调用变成「不是函数」。
// main / rpc 还没接到内嵌 Node，调用返回 main-not-ready。

type ModsNative = {
    list: () => string;
    setEnabled: (id: string, enabled: string) => string;
    confirm: (id: string) => string;
    uninstall: (id: string) => string;
    installBase64: (encoded: string) => string;
    beginZipInstall?: () => void;
    storage: (id: string, op: string, key: string, value: string) => string;
};

type ModsResult = { ok?: boolean; error?: string; id?: string; mods?: ModRuntimeInfo[]; result?: unknown };

const listeners = new Set<(mods: ModRuntimeInfo[]) => void>();

const ffmpeg = { available: false, path: null, version: null, candidates: [] as string[] };

const native = (): ModsNative | null => window.ZMusicFoliaMods ?? null;

const parse = (raw: string): ModsResult => {
    try {
        return JSON.parse(raw) as ModsResult;
    } catch {
        return { ok: false, error: 'bad-response' };
    }
};

const publish = (result: ModsResult) => {
    if (!Array.isArray(result.mods)) return;
    listeners.forEach(listener => listener(result.mods as ModRuntimeInfo[]));
};

const listPayload = (mods: ModRuntimeInfo[]) => ({
    mods,
    ffmpeg,
    directories: [],
    startSkipped: false,
});

export const installZmusicModsBridge = () => {
    const api = native();
    if (!api || window.__zmusicFoliumMods) return;
    window.__zmusicDeliverInstall = (value: unknown) => {
        const result = value && typeof value === 'object' ? value as ModsResult : { ok: false, error: 'bad-response' };
        publish(result);
        window.dispatchEvent(new CustomEvent('zmusic-mod-install', { detail: result }));
    };
    window.__zmusicFoliumMods = {
            listMods: async () => {
                const result = parse(api.list());
                return listPayload(result.mods ?? []);
            },
            setModEnabled: async (modId, enabled) => {
                const result = parse(api.setEnabled(modId, enabled ? '1' : '0'));
                publish(result);
                return { ok: Boolean(result.ok), error: result.error, mods: result.mods ?? [] };
            },
            uninstallMod: async (modId) => {
                const result = parse(api.uninstall(modId));
                publish(result);
                return { ok: Boolean(result.ok), error: result.error, mods: result.mods ?? [] };
            },
            reloadMods: async () => {
                const result = parse(api.list());
                publish(result);
                return { mods: result.mods ?? [] };
            },
            cancelExport: async () => ({ ok: false }),
            invokeModRpc: async () => ({ ok: false, error: 'main-not-ready' }),
            invokeModStorage: async (modId, operation, key, value) => {
                const encoded = value === undefined ? '' : JSON.stringify(value);
                const result = parse(api.storage(modId, operation, key ?? '', encoded));
                return { ok: Boolean(result.ok), result: result.result, error: result.error };
            },
            invokeModSecrets: async () => ({ ok: false, error: 'secrets-not-ready' }),
            invokeModNetFetch: async () => ({ ok: false, error: 'net-not-ready' }),
            invokeModPickFile: async () => ({ ok: false, error: 'pick-not-ready' }),
            invokeModRestoreFile: async () => ({ ok: false, error: 'pick-not-ready' }),
            invokeModReleaseFile: async () => ({ ok: false, error: 'pick-not-ready' }),
            pushRuntimeSnapshot: async () => ({ ok: true }),
            getFfmpegStatus: async () => ({ ffmpeg }),
            openModsDirectory: async () => ({ ok: false, error: 'directory-not-ready' }),
            installModFromZip: async () => ({ ok: false, error: 'use-file-picker' }),
            getModStorageUsage: async () => ({ ok: false, error: 'usage-not-ready' }),
            clearModCache: async () => ({ ok: false, error: 'cache-not-ready' }),
            getModCallStats: async () => ({ stats: {} }),
            reportModsStartSettled: async () => ({ ok: true }),
            reportModsStartAlive: async () => ({ ok: true }),
            onModsStateChanged: (callback) => {
                listeners.add(callback);
                return () => listeners.delete(callback);
            },
            onExportProgress: () => () => {},
            onModLog: () => () => {},
            onModRpcMessage: () => () => {},
            onModSecretChanged: () => () => {},
    };
};

export const confirmZmusicMod = (modId: string): ModsResult => {
    const api = native();
    if (!api) return { ok: false, error: 'no-host' };
    const result = parse(api.confirm(modId));
    publish(result);
    return result;
};

export const installZmusicModBytes = (bytes: Uint8Array): ModsResult => {
    const api = native();
    if (!api) return { ok: false, error: 'no-host' };
    let binary = '';
    const chunk = 0x4000;
    for (let index = 0; index < bytes.length; index += chunk) {
        binary += String.fromCharCode(...bytes.subarray(index, index + chunk));
    }
    const result = parse(api.installBase64(btoa(binary)));
    publish(result);
    return result;
};

declare global {
    interface Window {
        ZMusicFoliaMods?: ModsNative;
        __zmusicFoliumMods?: NonNullable<Window['electron']>['mods'];
        __zmusicDeliverInstall?: (value: unknown) => void;
    }
}
