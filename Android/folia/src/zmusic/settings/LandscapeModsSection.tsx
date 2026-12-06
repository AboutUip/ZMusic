import React, { useEffect, useRef, useState } from 'react';
import { listMods, setModEnabled, subscribeModsState, uninstallMod } from '../../mods/ipc';
import type { ModRuntimeInfo } from '../../mods/types';
import { confirmZmusicMod, installZmusicModBytes } from '../modsBridge';

// src/zmusic/settings/LandscapeModsSection.tsx
// 横屏抽屉里的模组栏。安装 zip 之后必须按当前文件摘要确认一次才会加载 client。

const LandscapeModsSection: React.FC = () => {
    const [mods, setMods] = useState<ModRuntimeInfo[]>([]);
    const [message, setMessage] = useState('');
    const inputRef = useRef<HTMLInputElement>(null);

    useEffect(() => {
        let alive = true;
        const refresh = () => {
            void listMods().then(payload => {
                if (alive) setMods(payload.mods);
            });
        };
        refresh();
        const unsubscribe = subscribeModsState(next => {
            if (alive) setMods(next);
        });
        const onInstalled = (event: Event) => {
            const result = (event as CustomEvent<{ ok?: boolean; error?: string }>).detail;
            if (!alive) return;
            setMessage(result?.ok ? '已安装。确认后才会运行。' : `安装失败：${result?.error ?? ''}`);
        };
        window.addEventListener('zmusic-mod-install', onInstalled);
        return () => {
            alive = false;
            unsubscribe();
            window.removeEventListener('zmusic-mod-install', onInstalled);
        };
    }, []);

    const install = async (file: File | undefined) => {
        if (!file) return;
        setMessage('正在安装…');
        const bytes = new Uint8Array(await file.arrayBuffer());
        const result = installZmusicModBytes(bytes);
        setMessage(result.ok ? '已安装。确认后才会运行。' : `安装失败：${result.error ?? ''}`);
        if (inputRef.current) inputRef.current.value = '';
    };

    return (
        <div className="zl-embedded">
            <div className="zl-embedded-scroll st-scroll px-4 pt-2 pb-4">
                <button
                    type="button"
                    onClick={() => {
                        window.ZMusicFoliaMods?.beginZipInstall?.();
                        inputRef.current?.click();
                    }}
                    className="st-t-fast flex min-h-14 w-full items-center rounded-xl px-3 text-left text-sm active:bg-[var(--st-fill)]"
                >
                    安装模组压缩包
                </button>
                <input
                    ref={inputRef}
                    type="file"
                    accept=".zip,application/zip"
                    className="hidden"
                    onChange={event => { void install(event.target.files?.[0]); }}
                />
                {message && <p className="px-3 pt-2 text-xs text-white/60">{message}</p>}
                <ul className="mt-2 flex flex-col gap-2">
                    {mods.map(mod => {
                        const running = mod.status === 'loaded';
                        return (
                            <li key={mod.id} className="rounded-xl px-3 py-3 text-sm">
                                <div className="flex items-center gap-3">
                                    <span className="min-w-0 flex-1 truncate">{mod.name}</span>
                                    {running ? (
                                        <button
                                            type="button"
                                            className="shrink-0 text-xs text-white/70"
                                            onClick={() => { void setModEnabled(mod.id, false); setMessage(''); }}
                                        >
                                            关闭
                                        </button>
                                    ) : mod.approved && !mod.trustStale && !mod.error ? (
                                        <button
                                            type="button"
                                            className="shrink-0 text-xs"
                                            onClick={() => {
                                                void setModEnabled(mod.id, true).then(result => {
                                                    setMessage(result.ok ? '已启用。' : `无法启用：${result.error ?? ''}`);
                                                });
                                            }}
                                        >
                                            启用
                                        </button>
                                    ) : (
                                        <button
                                            type="button"
                                            className="shrink-0 text-xs"
                                            onClick={() => {
                                                const result = confirmZmusicMod(mod.id);
                                                setMessage(result.ok ? '已确认并启用。' : `无法启用：${result.error ?? ''}`);
                                            }}
                                        >
                                            确认并启用
                                        </button>
                                    )}
                                    <button
                                        type="button"
                                        className="shrink-0 text-xs text-white/45"
                                        onClick={() => {
                                            if (!window.confirm(`移除「${mod.name}」？它的数据会一起删掉。`)) return;
                                            void uninstallMod(mod.id).then(result => {
                                                setMessage(result.ok ? '已移除。' : `无法移除：${result.error ?? ''}`);
                                            });
                                        }}
                                    >
                                        移除
                                    </button>
                                </div>
                                <p className="mt-1 truncate text-xs text-white/45">{mod.id}{mod.version ? ` · ${mod.version}` : ''}</p>
                                {mod.trustStale && <p className="mt-1 text-xs text-white/70">文件已变化，需要重新确认。</p>}
                                {mod.error && <p className="mt-1 text-xs text-white/70">{mod.error}</p>}
                            </li>
                        );
                    })}
                </ul>
                {mods.length === 0 && <p className="px-3 pt-3 text-xs text-white/45">还没有模组。</p>}
            </div>
        </div>
    );
};

export default LandscapeModsSection;
