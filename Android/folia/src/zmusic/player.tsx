import React, { useEffect, useMemo, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { useMotionValue } from 'framer-motion';
import { useTranslation } from 'react-i18next';
import '../i18n/config';
import '../index.css';
import { installNativeDragGuard } from '../utils/nativeDragGuard';
import { installGlobalVisualizerFrameRateLimiter } from '../utils/frameRateLimiter';
import SceneHost from '../components/scenes/engine/SceneHost';
import FloatingPlayerControls from '../components/FloatingPlayerControls';
import PanelHandle from '../components/panelTab/shell/PanelHandle';
import SceneWindow from '../components/scenes/settings/SceneWindow';
import VisPlayground from '../components/visualizer/window/VisPlayground';
import LandscapeSettingsDrawer, { type LandscapeSection } from './settings/LandscapeSettingsDrawer';
import LandscapePageSection from './settings/LandscapePageSection';
import LandscapeModsSection from './settings/LandscapeModsSection';
import { useSwipeDownDismiss } from './useSwipeDownDismiss';
import { installZmusicModsBridge } from './modsBridge';
import { initFoliumClients, onFoliumClientStarted } from '../mods/runtime/clientLoader';
import { restoreSavedFoliumSelections } from '../mods/runtime/missingEntries';
import { useVisualizerTunings } from '../components/visualizer/useVisualizerTunings';
import { useVisualizerBackgroundConfig } from '../components/visualizer/useVisualizerBackgroundConfig';
import { useAppViewStore } from '../stores/useAppViewStore';
import Lattice from '../components/app/lattice/Lattice';
import { getPlaybackSongKey } from '../utils/appPlaybackGuards';
import { useThemeSettingsStore } from '../stores/useThemeSettingsStore';
import { useTypographySettingsStore } from '../stores/useTypographySettingsStore';
import { useSceneSettingsStore } from '../components/scenes/settings/useSceneSettingsStore';
import { useVisualizerSettingsStore } from '../stores/useVisualizerSettingsStore';
import { useRandomVisualizerMode } from '../hooks/useRandomVisualizerMode';
import { liveBeatEffects } from '../components/visualizer/beatClockTargets';
import { beatEffectPartId, resolveBeatEffectPartStrength, resolveBeatEffectSetting, smartBeatActive } from '../services/beatFx/beatEffects';
import { PlayerState, type Line, type LyricData, type SongResult, type Theme, type Word } from '../types';
import { NO_LYRIC_LINES } from '../utils/lyrics/noLyricLines';
import { beginBeatFxTrack, setBeatFxEvents, setBeatFxIntensities, setBeatFxLiveEffects, tickBeatFxAt } from '../services/beatFx/beatFxLive';
import type { BeatFxEvent } from '../services/beatFx/clock';

installNativeDragGuard();
installGlobalVisualizerFrameRateLimiter();
installZmusicModsBridge();

const THEME: Theme = {
    name: 'ZMusic',
    backgroundColor: '#09090b',
    primaryColor: '#f4f4f5',
    accentColor: '#7dd3c7',
    secondaryColor: '#a1a1aa',
    fontStyle: 'sans',
    animationIntensity: 'normal',
};

type HostWord = { timeMs: number; durationMs: number; text: string };
type HostLine = { timeMs: number; text: string; words?: HostWord[] };
type HostConfig = {
    songKey: string;
    title: string;
    artist: string;
    album: string;
    coverUrl: string | null;
    lines: HostLine[];
};
type HostClock = {
    positionMs: number;
    durationMs: number;
    playing: boolean;
    playbackMode: string;
    /** 私人漫游或心动：不能随机，顺序播放也不绕回列表开头。 */
    radio: boolean;
    liked: boolean;
};
type HostAudio = {
    audioPower: number;
    bass: number;
    lowMid: number;
    mid: number;
    vocal: number;
    treble: number;
};

type HostTrack = {
    id: string;
    name: string;
    artist: string;
    album: string;
    coverUrl: string | null;
    durationMs: number;
};

type HostQueue = {
    index: number;
    tracks: HostTrack[];
};

type HostMessage =
    | { type: 'config'; payload: HostConfig }
    | { type: 'clock'; payload: HostClock }
    | { type: 'audio'; payload: HostAudio }
    | { type: 'beats'; payload: { songKey: string; events: BeatFxEvent[] } }
    | { type: 'queue'; payload: HostQueue }
    /** 宿主的返回手势：有关闭着的覆盖层就由它来关，而不是退出播放页。 */
    | { type: 'back' }
    /** 右上角沉浸开关。开时收起底栏和右下角按钮。 */
    | { type: 'immersive'; payload: { open: boolean } };

declare global {
    interface Window {
        foliaHost?: { push: (message: HostMessage) => void };
        foliaBench?: {
            setStage: (stage: 'lyric' | 'webgl' | 'cinema') => void;
            restore: () => void;
            gpu: () => string;
        };
        ZMusicFolia?: { postMessage: (raw: string) => void };
    }
}

const send = (message: object) => {
    window.ZMusicFolia?.postMessage(JSON.stringify(message));
};

/** 只登记读节拍表的效果。鼓点和人声分离没有数据，写进去会把那些画面从频谱上拉开。 */
const publishBeatStrengths = (pageTransparent: boolean) => {
    const state = useVisualizerSettingsStore.getState();
    const effects = liveBeatEffects({ ...state, pageTransparent }).filter(effect => effect.source === 'beats');
    const strengths: Record<string, number> = {};
    for (const effect of effects) {
        const setting = resolveBeatEffectSetting(state.smartBeat, effect.id);
        strengths[effect.id] = setting.strength;
        for (const part of effect.parts ?? []) {
            strengths[beatEffectPartId(effect.id, part.key)] = resolveBeatEffectPartStrength(setting, part.key);
        }
    }
    setBeatFxLiveEffects(strengths);
    const scale = effects.length > 0 ? resolveBeatEffectSetting(state.smartBeat, effects[0].id).strength : 0;
    setBeatFxIntensities(scale, scale);
};

/** 进度条和歌词点选共用。先把本地时钟放到落点，再告诉宿主，避免过期时钟把进度弹回去。 */
const SEEK_GUARD_MS = 2000;

const toLines = (raw: HostLine[]): Line[] => {
    if (raw.length === 0) return NO_LYRIC_LINES;
    return raw.map((line, index) => {
        const start = line.timeMs / 1000;
        const next = raw[index + 1]?.timeMs;
        const end = next != null ? next / 1000 : start + 6;
        const words: Word[] = line.words && line.words.length > 0
            ? line.words.map(word => ({
                text: word.text,
                startTime: word.timeMs / 1000,
                endTime: (word.timeMs + Math.max(word.durationMs, 1)) / 1000,
            }))
            : [{ text: line.text, startTime: start, endTime: end }];
        return {
            words,
            startTime: start,
            endTime: end,
            fullText: line.text,
        };
    });
};

const toQueueSong = (track: HostTrack): SongResult => ({
    id: track.id,
    name: track.name,
    artists: [{ id: 0, name: track.artist }],
    album: { id: 0, name: track.album, coverUrl: track.coverUrl || undefined },
    durationMs: track.durationMs,
    sourceRef: { kind: 'stage', mediaId: track.id },
});

const activeLine = (lines: Line[], time: number): number => {
    let index = -1;
    for (let i = 0; i < lines.length; i++) {
        if (lines[i].startTime <= time + 0.04) index = i;
        else break;
    }
    return index;
};

const loopOf = (mode: string, radio: boolean): 'off' | 'all' | 'one' => {
    if (mode === 'REPEAT_ONE') return 'one';
    if (mode === 'SHUFFLE' || radio) return 'off';
    return 'all';
};

const paintSpectrum = (bass: number, lowMid: number, mid: number, vocal: number, treble: number) => {
    const levels = [bass, bass, lowMid, lowMid, mid, mid, vocal, vocal, treble, treble];
    const bins = new Uint8Array(64);
    for (let i = 0; i < bins.length; i++) {
        const slot = (i / (bins.length - 1)) * (levels.length - 1);
        const left = Math.floor(slot);
        const right = Math.min(levels.length - 1, left + 1);
        const mix = levels[left] * (1 - (slot - left)) + levels[right] * (slot - left);
        bins[i] = Math.max(0, Math.min(255, Math.round(mix * 255)));
    }
    return bins;
};

const ZMusicFoliaPlayer: React.FC = () => {
    const { t } = useTranslation();
    const visualizerMode = useVisualizerSettingsStore(state => state.visualizerMode);
    const setVisualizerMode = useVisualizerSettingsStore(state => state.handleSetVisualizerMode);
    const randomVisualizerModePerSong = useVisualizerSettingsStore(state => state.randomVisualizerModePerSong);
    const randomVisualizerModes = useVisualizerSettingsStore(state => state.randomVisualizerModes);
    const visualizerTunings = useVisualizerTunings();
    const storedBackground = useVisualizerBackgroundConfig();
    const lyricsFontScale = useTypographySettingsStore(state => state.lyricsFontScale);
    const lyricsFontStyle = useTypographySettingsStore(state => state.lyricsFontStyle);
    const typeSettings = useTypographySettingsStore();
    const coverColor = useThemeSettingsStore(state => state.useCoverColorBg);
    const setCoverColor = useThemeSettingsStore(state => state.handleToggleCoverColorBg);
    const [theme, setTheme] = useState<Theme>(THEME);
    const [config, setConfig] = useState<HostConfig | null>(null);
    const [clock, setClock] = useState<HostClock>({
        positionMs: 0,
        durationMs: 0,
        playing: false,
        playbackMode: 'ORDER',
        radio: false,
        liked: false,
    });
    // The settings drawer: which section of its rail is open, and whether it is open at all.
    const [drawerOpen, setDrawerOpen] = useState(false);
    const [section, setSection] = useState<LandscapeSection>('visualizer');
    const [wallOpen, setWallOpen] = useState(false);
    const wallOpenRef = useRef(false);
    wallOpenRef.current = wallOpen;
    // 歌曲墙、设置抽屉展开时不把下滑当成退出。取手势按下那一帧，抽屉随后被点外侧关掉也不改判。
    const [immersive, setImmersive] = useState(false);
    const immersiveRef = useRef(false);
    immersiveRef.current = immersive;
    const dismissBlockedRef = useRef(false);
    dismissBlockedRef.current = wallOpen || drawerOpen;
    useSwipeDownDismiss(dismissBlockedRef, () => {
        if (immersiveRef.current) {
            send({ type: 'immersiveBlocked' });
            return;
        }
        send({ type: 'dismiss' });
    });
    useEffect(() => {
        if (!immersive) return;
        setDrawerOpen(false);
        setWallOpen(false);
    }, [immersive]);
    // 队列墙不画频谱场景。告诉宿主停掉这路，免得每 100ms 往这条主线程塞一次频谱。
    useEffect(() => {
        send({ type: 'wall', open: wallOpen });
    }, [wallOpen]);
    const [queueSongs, setQueueSongs] = useState<SongResult[]>([]);
    const [queueIndex, setQueueIndex] = useState(-1);
    const [transparent, setTransparent] = useState(false);
    const [lineIndex, setLineIndex] = useState(-1);
    const linesRef = useRef<Line[]>(NO_LYRIC_LINES);
    const clockRef = useRef(clock);
    clockRef.current = clock;
    const anchorRef = useRef({ positionMs: 0, at: performance.now(), playing: false });
    // 点进度后本地先停在落点。宿主还会再送一两帧跳转前的位置，接住就会闪一下回去。
    const seekGuardRef = useRef<{ targetMs: number; fromMs: number; until: number } | null>(null);
    const songKeyRef = useRef('');
    const currentTime = useMotionValue(0);
    const audioPower = useMotionValue(0);
    const bass = useMotionValue(0);
    const lowMid = useMotionValue(0);
    const mid = useMotionValue(0);
    const vocal = useMotionValue(0);
    const treble = useMotionValue(0);
    const spectrum = useMotionValue(new Uint8Array(0));
    const audioBands = useMemo(() => ({ bass, lowMid, mid, vocal, treble, spectrum }), [bass, lowMid, mid, spectrum, treble, vocal]);
    // 切句只改行号。这里如果每次渲染都新建数组，模组舞台会把它当成换歌，拆掉 iframe 从头再画。
    const lines = useMemo(
        () => (config ? toLines(config.lines) : NO_LYRIC_LINES),
        [config],
    );
    linesRef.current = lines;

    const seekPlayback = (seconds: number) => {
        const targetMs = Math.max(0, Math.round(seconds * 1000));
        const anchor = anchorRef.current;
        const fromMs = anchor.positionMs + (anchor.playing ? performance.now() - anchor.at : 0);
        anchorRef.current = {
            positionMs: targetMs,
            at: performance.now(),
            playing: anchor.playing,
        };
        currentTime.set(targetMs / 1000);
        seekGuardRef.current = { targetMs, fromMs, until: performance.now() + SEEK_GUARD_MS };
        send({ type: 'seek', ms: targetMs });
    };

    const hostBeatsRef = useRef<{ songKey: string; events: BeatFxEvent[] } | null>(null);
    const applyHostBeats = () => {
        const held = hostBeatsRef.current;
        if (!held) return;
        const play = smartBeatActive(useVisualizerSettingsStore.getState().smartBeat);
        beginBeatFxTrack(held.songKey);
        setBeatFxEvents(held.songKey, play ? held.events : [], 'beat_this');
    };
    const applyHostBeatsRef = useRef(applyHostBeats);
    applyHostBeatsRef.current = applyHostBeats;

    useEffect(() => {
        // 页面重新打开时，存着的模组动画还没登记，读取会先落到内置样式。
        // 模组登记完再装回去，ZMusic 这边切歌后回到横屏才还是刚才选的那个。
        const restore = () => restoreSavedFoliumSelections();
        const stop = onFoliumClientStarted(restore);
        void initFoliumClients().finally(restore);
        return stop;
    }, []);

    useEffect(() => {
        let mode = useVisualizerSettingsStore.getState().smartBeat.mode;
        const publish = () => {
            publishBeatStrengths(transparent);
            const next = useVisualizerSettingsStore.getState().smartBeat.mode;
            if (next === mode) return;
            mode = next;
            applyHostBeatsRef.current();
        };
        publishBeatStrengths(transparent);
        const unsubscribe = useVisualizerSettingsStore.subscribe(publish);
        return () => {
            unsubscribe();
            setBeatFxLiveEffects({});
            setBeatFxIntensities(0, 0);
        };
    }, [transparent]);

    useEffect(() => {
        let frames = 0;
        let frameId = 0;
        const tick = () => {
            const anchor = anchorRef.current;
            const elapsed = anchor.playing ? (performance.now() - anchor.at) / 1000 : 0;
            const seconds = anchor.positionMs / 1000 + elapsed;
            frames += 1;
            // 暂停时数值不变，MotionValue 不会再发 change，后挂上的词会停在 waiting。
            // 只往前补极小量。一帧加一帧减会被歌词当成往回拖，整句拆掉重画，看起来就在抽。
            const nudge = anchor.playing ? 0 : frames * 0.0000001;
            currentTime.set(seconds + nudge);
            if (!wallOpenRef.current) tickBeatFxAt(anchor.playing ? seconds : null);
            const nextLine = activeLine(linesRef.current, seconds);
            setLineIndex(prev => (prev === nextLine ? prev : nextLine));
            frameId = window.requestAnimationFrame(tick);
        };
        frameId = window.requestAnimationFrame(tick);
        return () => window.cancelAnimationFrame(frameId);
    }, [currentTime]);

    useEffect(() => {
        const push = (message: HostMessage) => {
            if (message.type === 'back') {
                setDrawerOpen(false);
                return;
            }
            if (message.type === 'immersive') {
                setImmersive(message.payload.open);
                return;
            }
            if (message.type === 'config') {
                const songChanged = message.payload.songKey !== songKeyRef.current;
                songKeyRef.current = message.payload.songKey;
                const anchor = anchorRef.current;
                // 配置比时钟先到。换歌时上一首的进度不能拿来对新词，否则会先闪出靠近结尾的一句。
                const seconds = songChanged
                    ? 0
                    : anchor.positionMs / 1000 + (anchor.playing ? (performance.now() - anchor.at) / 1000 : 0);
                if (songChanged) {
                    anchorRef.current = { positionMs: 0, at: performance.now(), playing: anchor.playing };
                }
                setConfig(message.payload);
                setLineIndex(activeLine(toLines(message.payload.lines), seconds));
                beginBeatFxTrack(message.payload.songKey);
                return;
            }
            if (message.type === 'clock') {
                const next = message.payload;
                const anchor = anchorRef.current;
                const guard = seekGuardRef.current;
                if (guard && performance.now() >= guard.until) {
                    seekGuardRef.current = null;
                } else if (guard) {
                    const distFrom = Math.abs(next.positionMs - guard.fromMs);
                    const distTarget = Math.abs(next.positionMs - guard.targetMs);
                    // 更靠近跳转前，说明播放器还没落到新位置。丢掉，否则进度条会弹回去再弹来。
                    if (distFrom + 120 < distTarget) {
                        anchor.playing = next.playing;
                        setClock(prev => (
                            prev.playing === next.playing
                            && prev.durationMs === next.durationMs
                            && prev.playbackMode === next.playbackMode
                            && prev.radio === next.radio
                            && prev.liked === next.liked
                                ? prev
                                : next
                        ));
                        return;
                    }
                }
                const predicted = anchor.positionMs + (anchor.playing ? performance.now() - anchor.at : 0);
                const jump = Math.abs(next.positionMs - predicted);
                if (!next.playing || !anchor.playing || jump > 400) {
                    anchorRef.current = {
                        positionMs: next.positionMs,
                        at: performance.now(),
                        playing: next.playing,
                    };
                } else if (jump > 0.5) {
                    // 小误差贴回去。400ms 才猛跳会让词和鼓一起晚一截，然后突然拽回。
                    anchorRef.current = {
                        positionMs: predicted + (next.positionMs - predicted) * 0.2,
                        at: performance.now(),
                        playing: next.playing,
                    };
                } else {
                    anchor.playing = next.playing;
                }
                setClock(prev => (
                    prev.playing === next.playing
                    && prev.durationMs === next.durationMs
                    && prev.playbackMode === next.playbackMode
                    && prev.radio === next.radio
                    && prev.liked === next.liked
                        ? prev
                        : next
                ));
                return;
            }
            if (message.type === 'audio') {
                const band = message.payload;
                audioPower.set(band.audioPower);
                bass.set(band.bass);
                lowMid.set(band.lowMid);
                mid.set(band.mid);
                vocal.set(band.vocal);
                treble.set(band.treble);
                spectrum.set(paintSpectrum(band.bass, band.lowMid, band.mid, band.vocal, band.treble));
                return;
            }
            if (message.type === 'beats') {
                hostBeatsRef.current = message.payload;
                applyHostBeatsRef.current();
                return;
            }
            if (message.type === 'queue') {
                setQueueSongs(message.payload.tracks.map(toQueueSong));
                setQueueIndex(message.payload.index);
            }
        };
        window.foliaHost = { push };
        const saved = {
            mode: useVisualizerSettingsStore.getState().visualizerMode,
            scene: useSceneSettingsStore.getState().sceneId,
        };
        window.foliaBench = {
            setStage: (stage) => {
                const settings = useVisualizerSettingsStore.getState();
                const scenes = useSceneSettingsStore.getState();
                if (stage === 'cinema') {
                    settings.handleSetVisualizerMode('classic');
                    scenes.setSceneId('cinema');
                } else if (stage === 'webgl') {
                    scenes.setSceneId(null);
                    settings.handleSetVisualizerMode('sonnet');
                } else {
                    scenes.setSceneId(null);
                    settings.handleSetVisualizerMode('classic');
                }
            },
            restore: () => {
                useVisualizerSettingsStore.getState().handleSetVisualizerMode(saved.mode);
                useSceneSettingsStore.getState().setSceneId(saved.scene);
            },
            gpu: () => {
                const canvas = document.createElement('canvas');
                const gl = canvas.getContext('webgl2') || canvas.getContext('webgl');
                if (!gl) return '';
                const ext = gl.getExtension('WEBGL_debug_renderer_info');
                if (!ext) return String(gl.getParameter(gl.RENDERER) ?? '');
                return `${gl.getParameter(ext.UNMASKED_VENDOR_WEBGL) ?? ''} ${gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) ?? ''}`.trim();
            },
        };
        send({ type: 'ready' });
        return () => {
            if (window.foliaHost?.push === push) delete window.foliaHost;
        };
    }, [audioPower, bass, lowMid, mid, treble, vocal, spectrum]);

    const songKey = config?.songKey ?? '';
    const playing = clock.playing;
    const currentQueueSong = useMemo(() => (
        queueSongs.find(song => String(song.id) === songKey) ?? queueSongs[queueIndex] ?? null
    ), [queueIndex, queueSongs, songKey]);
    // 桌面在 App 里按切歌重抽歌词动画。这页不走 App，只打开随机开关不会换样式。
    useRandomVisualizerMode({
        currentSong: currentQueueSong,
        enabled: randomVisualizerModePerSong,
        modes: randomVisualizerModes,
        visualizerMode,
        setVisualizerMode,
    });
    const lyrics: LyricData = useMemo(() => ({ lines }), [lines]);
    const playQueueSong = (song: SongResult) => {
        const index = queueSongs.findIndex(item => getPlaybackSongKey(item) === getPlaybackSongKey(song));
        if (index >= 0) send({ type: 'play', index });
    };
    const openWall = () => {
        const view = useAppViewStore.getState();
        view.setLatticeSource('queue');
        view.setView('lattice');
        setDrawerOpen(false);
        setWallOpen(true);
    };
    const paletteRequest = useAppViewStore(state => state.commandPaletteRequest);
    const paletteSeen = useRef(paletteRequest.seq);
    useEffect(() => {
        if (paletteSeen.current === paletteRequest.seq) return;
        paletteSeen.current = paletteRequest.seq;
        if (paletteRequest.kind === 'root') openWall();
    }, [paletteRequest]);
    const closeWall = () => {
        useAppViewStore.getState().setView('player');
        setWallOpen(false);
    };
    const shuffling = clock.playbackMode === 'SHUFFLE';
    const loopMode = loopOf(clock.playbackMode, clock.radio);
    const latticeControls = useMemo(() => ({
        playback: {
            prev: () => send({ type: 'prev' }),
            next: () => send({ type: 'next' }),
            toggleLoop: () => send({ type: 'loop' }),
            shuffleQueue: () => send({ type: 'shuffle' }),
            toggleSongLike: () => { send({ type: 'like' }); },
            isSongLiked: clock.liked,
            isFmMode: clock.radio,
        },
        loopMode,
        shuffleActive: shuffling,
        invokeCommandById: () => undefined,
        canInvokeCommandById: () => false,
        fmDislike: () => undefined,
        // 舞台接管会把随机判成不可用。这里的队列就是 ZMusic 自己的，随机要能点。
        isStageActive: false,
    }), [clock.liked, clock.radio, loopMode, shuffling]);

    // The five sections the lyric style workbench owns; the drawer keeps it mounted while one of them
    // is open, so switching between them does not lose what was being edited.
    const isVisualizerSection = section !== 'scene' && section !== 'page' && section !== 'mods';

    return (
        <div style={{ position: 'absolute', left: 0, top: 0, width: 'var(--zmusic-w, 100%)', height: 'var(--zmusic-h, 100%)', overflow: 'hidden', background: '#09090b', color: '#f4f4f5' }}>
            {/* 抽屉开着时整块舞台左移半个抽屉宽：歌词落在左边空地的正中，改设置时看得见结果。 */}
            <div
                className="zl-stage-shift"
                data-drawer-open={drawerOpen || undefined}
                style={wallOpen ? { visibility: 'hidden', contentVisibility: 'hidden' } : undefined}
            >
            <SceneHost
                mode={visualizerMode}
                animateStyleSwitch
                styleSwitchBlur={false}
                suspended={wallOpen}
                currentTime={currentTime}
                duration={clock.durationMs / 1000}
                currentLineIndex={lineIndex}
                lines={lines}
                theme={{ ...theme, fontStyle: lyricsFontStyle }}
                isDaylight={false}
                audioPower={audioPower}
                audioBands={audioBands}
                songTitle={config?.title}
                songArtist={config?.artist}
                songAlbum={config?.album}
                coverUrl={config?.coverUrl}
                showText
                lyricsFontScale={lyricsFontScale}
                subtitleFontScale={typeSettings.subtitleFontScale}
                subtitleOverlayOpacity={typeSettings.subtitleOverlayOpacity}
                subtitleOverlayBackground={typeSettings.subtitleOverlayBackground}
                subtitleUpcomingLyricsBlur={typeSettings.subtitleUpcomingLyricsBlur}
                showHarmonySubtitle={typeSettings.showHarmonySubtitle}
                harmonySubtitleBackground={typeSettings.harmonySubtitleBackground}
                hideTranslationSubtitle={typeSettings.hidePlayerTranslationSubtitle}
                showSubtitleTranslation={typeSettings.showSubtitleTranslation}
                subtitleContentMode={typeSettings.subtitleContentMode}
                subtitleOverlayLayout={typeSettings.subtitleOverlayLayout}
                visualizerTunings={visualizerTunings}
                seed={songKey || 'zmusic'}
                staticMode={false}
                paused={!playing}
                background={{ ...storedBackground, transparent }}
                onBack={() => send({ type: 'dismiss' })}
                onLyricLineSeek={seekPlayback}
            />
            {!wallOpen && <FloatingPlayerControls
                currentSong={config ? { name: config.title } : null}
                playerState={playing ? PlayerState.PLAYING : PlayerState.PAUSED}
                currentTime={currentTime}
                lyricCurrentTime={currentTime}
                duration={clock.durationMs / 1000}
                loopMode={loopMode}
                currentView="player"
                audioSrc={songKey ? 'zmusic://live' : null}
                canTogglePlay
                lyrics={{ lines }}
                onSeek={seekPlayback}
                seekOnlyWhenExpanded
                onTogglePlay={() => send({ type: 'toggle' })}
                onToggleLoop={() => send({ type: 'loop' })}
                onNavigateToPlayer={() => undefined}
                theme={theme}
                isDaylight={false}
                primaryColor={theme.primaryColor}
                secondaryColor={theme.secondaryColor}
                trackNavigation={{
                    currentTrackKey: songKey,
                    onPrev: () => send({ type: 'prev' }),
                    onNext: () => send({ type: 'next' }),
                    canPrev: true,
                    canNext: true,
                    prevTitle: null,
                    nextTitle: null,
                    prevLabel: '上一首',
                    nextLabel: '下一首',
                }}
                slotPrimary="like"
                slotSecondary="shuffle"
                slotContext={{
                    onShuffle: () => send({ type: 'cycle' }),
                    canShuffle: !clock.radio,
                    shuffleActive: shuffling,
                    zmusicPlaybackMode: clock.playbackMode === 'REPEAT_ONE' || clock.playbackMode === 'SHUFFLE'
                        ? clock.playbackMode
                        : 'ORDER',
                    zmusicRadio: clock.radio,
                    onCycleZmusicMode: () => send({ type: 'cycle' }),
                    onLike: () => send({ type: 'like' }),
                    isLiked: clock.liked,
                    likeDisabled: false,
                    invokeCommandById: () => setDrawerOpen(true),
                    canInvokeCommandById: () => false,
                }}
                onCommitBottomBarOffset={() => undefined}
                isHidden={immersive}
            />}
            </div>
            <LandscapeSettingsDrawer
                isOpen={drawerOpen}
                onClose={() => setDrawerOpen(false)}
                theme={theme}
                isDaylight={false}
                section={section}
                onSectionChange={setSection}
            >
                {section === 'scene' && (
                    <SceneWindow isDaylight={false} theme={theme} onClose={() => setDrawerOpen(false)} layout="embedded" />
                )}
                {isVisualizerSection && (
                    <VisPlayground
                        layout="embedded"
                        activeSection={section}
                        onActiveSectionChange={setSection}
                        hideSectionTabs
                        showShelf={section === 'visualizer'}
                        theme={theme}
                        isDaylight={false}
                        visualizerMode={visualizerMode}
                        backgroundConfig={storedBackground}
                        backgroundActions={{
                            onModeChange: mode => useVisualizerSettingsStore.getState().handleSetVisualizerBackgroundMode(mode),
                            common: { onCoverColorChange: setCoverColor },
                        }}
                        fontStyle={typeSettings.lyricsFontStyle}
                        fontScale={typeSettings.lyricsFontScale}
                        subtitleFontScale={typeSettings.subtitleFontScale}
                        fontWeight={typeSettings.lyricsFontWeight}
                        customFontFamily={typeSettings.lyricsCustomFont?.family ?? null}
                        customFontLabel={typeSettings.lyricsCustomFont?.label ?? null}
                        fontFallbackFamilies={typeSettings.lyricsFontFallbackFamilies}
                        subtitleFontInheritsLyrics={typeSettings.subtitleFontInheritsLyrics}
                        subtitleFontStyle={typeSettings.subtitleFontStyle}
                        subtitleFontWeight={typeSettings.subtitleFontWeight}
                        subtitleFontFamily={typeSettings.subtitleFontFamily}
                        subtitleFontFallbackFamilies={typeSettings.subtitleFontFallbackFamilies}
                        hideTranslationSubtitle={typeSettings.hidePlayerTranslationSubtitle}
                        showSubtitleTranslation={typeSettings.showSubtitleTranslation}
                        subtitleContentMode={typeSettings.subtitleContentMode}
                        subtitleOverlayLayout={typeSettings.subtitleOverlayLayout}
                        subtitleOverlayOpacity={typeSettings.subtitleOverlayOpacity}
                        subtitleOverlayBackground={typeSettings.subtitleOverlayBackground}
                        subtitleUpcomingLyricsBlur={typeSettings.subtitleUpcomingLyricsBlur}
                        showHarmonySubtitle={typeSettings.showHarmonySubtitle}
                        harmonySubtitleBackground={typeSettings.harmonySubtitleBackground}
                        onFontStyleChange={typeSettings.handleSetLyricsFontStyle}
                        onFontScaleChange={typeSettings.handleSetLyricsFontScale}
                        onSubtitleFontScaleChange={typeSettings.handleSetSubtitleFontScale}
                        onFontWeightChange={typeSettings.handleSetLyricsFontWeight}
                        onCustomFontChange={typeSettings.handleSetLyricsCustomFont}
                        onUploadCustomFont={typeSettings.handleUploadLyricsCustomFont}
                        onFontFallbackFamiliesChange={typeSettings.handleSetLyricsFontFallbackFamilies}
                        onSubtitleFontInheritsLyricsChange={typeSettings.handleSetSubtitleFontInheritsLyrics}
                        onSubtitleFontStyleChange={typeSettings.handleSetSubtitleFontStyle}
                        onSubtitleFontWeightChange={typeSettings.handleSetSubtitleFontWeight}
                        onSubtitleFontFamilyChange={typeSettings.handleSetSubtitleFontFamily}
                        onSubtitleFontFallbackFamiliesChange={typeSettings.handleSetSubtitleFontFallbackFamilies}
                        onVisualizerModeChange={setVisualizerMode}
                        onToggleHideTranslationSubtitle={typeSettings.handleToggleHidePlayerTranslationSubtitle}
                        onToggleShowSubtitleTranslation={typeSettings.handleToggleShowSubtitleTranslation}
                        onSubtitleContentModeChange={typeSettings.handleSetSubtitleContentMode}
                        onSubtitleOverlayLayoutChange={typeSettings.handleSetSubtitleOverlayLayout}
                        onSubtitleOverlayOpacityChange={typeSettings.handleSetSubtitleOverlayOpacity}
                        onToggleSubtitleOverlayBackground={typeSettings.handleToggleSubtitleOverlayBackground}
                        onToggleSubtitleUpcomingLyricsBlur={typeSettings.handleToggleSubtitleUpcomingLyricsBlur}
                        onToggleShowHarmonySubtitle={typeSettings.handleToggleShowHarmonySubtitle}
                        onToggleHarmonySubtitleBackground={typeSettings.handleToggleHarmonySubtitleBackground}
                        onClose={() => setDrawerOpen(false)}
                    />
                )}
                {section === 'page' && (
                    <LandscapePageSection
                        transparentPlayerBackground={transparent}
                        onToggleTransparentPlayerBackground={setTransparent}
                        onOpenLattice={openWall}
                    />
                )}
                {section === 'mods' && <LandscapeModsSection />}
            </LandscapeSettingsDrawer>
            {wallOpen && (
                <div className="fixed inset-0 z-[70]">
                    <Lattice
                        controls={latticeControls}
                        lyrics={lyrics}
                        lyricSource={{
                            currentTime,
                            currentLineIndex: lineIndex,
                            lines,
                            theme,
                            showSubtitleTranslation: typeSettings.showSubtitleTranslation,
                            hideTranslationSubtitle: typeSettings.hidePlayerTranslationSubtitle,
                            subtitleContentMode: typeSettings.subtitleContentMode,
                            showHarmonySubtitle: typeSettings.showHarmonySubtitle,
                            harmonySubtitleBackground: typeSettings.harmonySubtitleBackground,
                            paused: !playing,
                            staticMode: false,
                        }}
                        lyricKeywordColoringEnabled={visualizerTunings.monet.keywordColoringEnabled}
                        currentSong={currentQueueSong}
                        playerState={playing ? PlayerState.PLAYING : PlayerState.PAUSED}
                        currentTime={currentTime}
                        lyricCurrentTime={currentTime}
                        playbackDuration={clock.durationMs / 1000}
                        canTogglePlayback
                        queue={queueSongs}
                        isDaylight={false}
                        onBack={closeWall}
                        onOpenPlayer={closeWall}
                        onPlaySong={song => playQueueSong(song)}
                        onTogglePlayback={() => send({ type: 'toggle' })}
                        onSeek={seekPlayback}
                    />
                </div>
            )}
            <PanelHandle
                isOpen={drawerOpen}
                onToggle={() => setDrawerOpen(open => !open)}
                theme={theme}
                isDaylight={false}
                // 抽屉自己带关闭键：开着的时候这个圆钮收起来，免得两个关闭叠在一起。
                showOpenPanelCloseButton={false}
                isPanelGuideHotspotActive={false}
                hideToggleButton={drawerOpen || immersive}
                onOpenCommandPalette={() => setDrawerOpen(true)}
                isCommandPaletteOpen={false}
            />
        </div>
    );
};

export default ZMusicFoliaPlayer;

const rootElement = document.getElementById('root');
if (rootElement) createRoot(rootElement).render(<ZMusicFoliaPlayer />);
