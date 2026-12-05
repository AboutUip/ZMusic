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
import { useVisualizerTunings } from '../components/visualizer/useVisualizerTunings';
import { useVisualizerBackgroundConfig } from '../components/visualizer/useVisualizerBackgroundConfig';
import { useAppViewStore } from '../stores/useAppViewStore';
import Lattice from '../components/app/lattice/Lattice';
import { getPlaybackSongKey } from '../utils/appPlaybackGuards';
import { useThemeSettingsStore } from '../stores/useThemeSettingsStore';
import { useTypographySettingsStore } from '../stores/useTypographySettingsStore';
import { useSceneSettingsStore } from '../components/scenes/settings/useSceneSettingsStore';
import { useVisualizerSettingsStore } from '../stores/useVisualizerSettingsStore';
import { PlayerState, type Line, type LyricData, type SongResult, type Theme, type Word } from '../types';
import { NO_LYRIC_LINES } from '../utils/lyrics/noLyricLines';
import { beginBeatFxTrack, setBeatFxEvents, tickBeatFxAt } from '../services/beatFx/beatFxLive';
import type { BeatFxEvent } from '../services/beatFx/clock';

installNativeDragGuard();
installGlobalVisualizerFrameRateLimiter();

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
    | { type: 'back' };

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
    const [queueSongs, setQueueSongs] = useState<SongResult[]>([]);
    const [queueIndex, setQueueIndex] = useState(-1);
    const [transparent, setTransparent] = useState(false);
    const [lineIndex, setLineIndex] = useState(-1);
    const linesRef = useRef<Line[]>(NO_LYRIC_LINES);
    const clockRef = useRef(clock);
    clockRef.current = clock;
    const anchorRef = useRef({ positionMs: 0, at: performance.now(), playing: false });
    const currentTime = useMotionValue(0);
    const audioPower = useMotionValue(0);
    const bass = useMotionValue(0);
    const lowMid = useMotionValue(0);
    const mid = useMotionValue(0);
    const vocal = useMotionValue(0);
    const treble = useMotionValue(0);
    const spectrum = useMotionValue(new Uint8Array(0));
    const audioBands = useMemo(() => ({ bass, lowMid, mid, vocal, treble, spectrum }), [bass, lowMid, mid, spectrum, treble, vocal]);
    const lines = config ? toLines(config.lines) : NO_LYRIC_LINES;
    linesRef.current = lines;

    useEffect(() => {
        useVisualizerSettingsStore.getState().handleSetSmartBeat({ mode: 'on' });
    }, []);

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
            if (message.type === 'config') {
                setConfig(message.payload);
                setLineIndex(-1);
                beginBeatFxTrack(message.payload.songKey);
                return;
            }
            if (message.type === 'clock') {
                const next = message.payload;
                const anchor = anchorRef.current;
                const predicted = anchor.positionMs + (anchor.playing ? performance.now() - anchor.at : 0);
                const jump = Math.abs(next.positionMs - predicted);
                if (!next.playing || !anchor.playing || jump > 400) {
                    anchorRef.current = {
                        positionMs: next.positionMs,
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
                beginBeatFxTrack(message.payload.songKey);
                setBeatFxEvents(message.payload.songKey, message.payload.events, 'beat_this');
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
    const isVisualizerSection = section !== 'scene' && section !== 'page';

    return (
        <div style={{ position: 'absolute', left: 0, top: 0, width: 'var(--zmusic-w, 100%)', height: 'var(--zmusic-h, 100%)', overflow: 'hidden', background: '#09090b', color: '#f4f4f5' }}>
            {/* 抽屉开着时整块舞台左移半个抽屉宽：歌词落在左边空地的正中，改设置时看得见结果。 */}
            <div className="zl-stage-shift" data-drawer-open={drawerOpen || undefined}>
            {!wallOpen && <SceneHost
                mode={visualizerMode}
                animateStyleSwitch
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
                onLyricLineSeek={seconds => send({ type: 'seek', ms: Math.round(seconds * 1000) })}
            />}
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
                onSeek={seconds => send({ type: 'seek', ms: Math.round(seconds * 1000) })}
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
                    onShuffle: () => send({ type: 'shuffle' }),
                    canShuffle: !clock.radio,
                    shuffleActive: shuffling,
                    onLike: () => send({ type: 'like' }),
                    isLiked: clock.liked,
                    likeDisabled: false,
                    invokeCommandById: () => setDrawerOpen(true),
                    canInvokeCommandById: () => false,
                }}
                onCommitBottomBarOffset={() => undefined}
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
                        onSeek={seconds => send({ type: 'seek', ms: Math.round(seconds * 1000) })}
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
                hideToggleButton={drawerOpen}
                onOpenCommandPalette={() => setDrawerOpen(true)}
                isCommandPaletteOpen={false}
            />
        </div>
    );
};

export default ZMusicFoliaPlayer;

const rootElement = document.getElementById('root');
if (rootElement) createRoot(rootElement).render(<ZMusicFoliaPlayer />);
