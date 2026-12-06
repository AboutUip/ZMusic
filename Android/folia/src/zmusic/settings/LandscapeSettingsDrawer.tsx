import React, { useEffect, useRef } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { useTranslation } from 'react-i18next';
import { Boxes, Clapperboard, Globe, Image as ImageIcon, LayoutGrid, Sparkles, Subtitles, Type, X } from 'lucide-react';
import type { Theme } from '../../types';
import { settingsTokens } from '../../components/modal/settings/kit/kitTheme';
import { kitMotionTokens, kitTransition, useKitReducedMotion } from '../../components/modal/settings/kit/motion';
import './landscapeDrawer.css';

// src/zmusic/settings/LandscapeSettingsDrawer.tsx
// 横屏播放页的设置抽屉：贴在右缘的一列，左边是分类栏，右边是当前分类的内容。
// 桌面那套 1240×780 的工作窗口在这个视口（914×411）里放不下，也不该放：这里不需要假预览，
// 抽屉左边的半个屏幕就是正在播放的页面，改什么都能立刻看见。
//
// 它只管外壳：分类怎么排、标题、关闭、把「有覆盖层开着」告诉宿主。内容由调用方按分类给，
// 每个分类自己带滚动层（.zl-embedded），所以分类里的子层能盖住整块内容区。

export type LandscapeSection = 'scene' | 'visualizer' | 'background' | 'common' | 'subtitle' | 'global' | 'page' | 'mods';

const RAIL: { id: LandscapeSection; labelKey: string; Icon: React.ComponentType<{ size?: number }> }[] = [
    { id: 'scene', labelKey: 'ui.scene', Icon: Clapperboard },
    { id: 'visualizer', labelKey: 'options.previewVisualizerSettings', Icon: Sparkles },
    { id: 'background', labelKey: 'options.previewBackgroundSettings', Icon: ImageIcon },
    { id: 'common', labelKey: 'options.previewCommonSettings', Icon: Type },
    { id: 'subtitle', labelKey: 'options.previewSubtitleSettings', Icon: Subtitles },
    { id: 'global', labelKey: 'options.previewGlobalSettings', Icon: Globe },
    { id: 'page', labelKey: 'options.settingsPagePlayer', Icon: LayoutGrid },
    { id: 'mods', labelKey: 'options.settingsPageMods', Icon: Boxes },
];

/** 展开后这么久没有任何点击、滑动或按键，抽屉自己收回。 */
const IDLE_CLOSE_MS = 10_000;

/**
 * 设置抽屉开着时计 10 秒。点击、滑动、滚轮、按键都把这 10 秒重新算过。
 * 到点调用 onClose，收回动画仍是抽屉自己的 exit。
 * 播放页会跟着歌词不断重绘，所以不把 onClose 放进依赖，免得计时被清掉重来。
 */
const useIdleClose = (isOpen: boolean, onClose: () => void) => {
    const onCloseRef = useRef(onClose);
    onCloseRef.current = onClose;
    useEffect(() => {
        if (!isOpen) return undefined;
        let timer = window.setTimeout(() => onCloseRef.current(), IDLE_CLOSE_MS);
        const refresh = () => {
            window.clearTimeout(timer);
            timer = window.setTimeout(() => onCloseRef.current(), IDLE_CLOSE_MS);
        };
        const names = ['pointerdown', 'pointermove', 'wheel', 'touchstart', 'touchmove', 'keydown'] as const;
        for (const name of names) {
            window.addEventListener(name, refresh, true);
        }
        return () => {
            window.clearTimeout(timer);
            for (const name of names) window.removeEventListener(name, refresh, true);
        };
    }, [isOpen]);
};

/** 宿主（Kotlin 侧）右上角的旋转按钮会压在抽屉的标题行上：开着的时候请它让开。 */
const tellHostOverlay = (open: boolean) => {
    const host = (window as unknown as { ZMusicFolia?: { postMessage: (raw: string) => void } }).ZMusicFolia;
    host?.postMessage(JSON.stringify({ type: 'overlay', open }));
};

/** 一次手势的走向：先动的那 6px 决定，之后不再改。 */
const AXIS_LOCK_PX = 6;

/**
 * 滑杆上的手势分流。一个 native range input 会把落在它上面的触摸整个吃掉：竖向滑动既不改数值
 * （数值只看横向位置）也不滚列表，手感就是「这里滑不动」；而分类里的滑杆常常正好横在内容的中间。
 * 这里把起点在滑杆上的手势按走向分开：横向原样交给滑杆，竖向取消它的默认行为并手动滚分类的
 * 内容区。抽屉里的滑杆因此只在自己该管的横向生效。
 */
const useSliderScrollForwarder = (rootRef: React.RefObject<HTMLElement | null>, enabled: boolean) => {
    useEffect(() => {
        const root = rootRef.current;
        if (!enabled || !root) return undefined;

        let gesture: { x: number; y: number; lastY: number; scroller: HTMLElement; axis: 'undecided' | 'x' | 'y' } | null = null;
        const scrollerOf = (target: EventTarget | null) => {
            const slider = target instanceof Element ? target.closest('.st-slider') : null;
            return slider?.closest<HTMLElement>('.zl-embedded-scroll') ?? null;
        };
        const onStart = (event: TouchEvent) => {
            const touch = event.touches[0];
            const scroller = touch ? scrollerOf(event.target) : null;
            gesture = scroller && touch
                ? { x: touch.clientX, y: touch.clientY, lastY: touch.clientY, scroller, axis: 'undecided' }
                : null;
        };
        const onMove = (event: TouchEvent) => {
            const touch = event.touches[0];
            if (!gesture || !touch) return;
            const dx = touch.clientX - gesture.x;
            const dy = touch.clientY - gesture.y;
            if (gesture.axis === 'undecided') {
                if (Math.abs(dx) < AXIS_LOCK_PX && Math.abs(dy) < AXIS_LOCK_PX) return;
                gesture.axis = Math.abs(dy) > Math.abs(dx) ? 'y' : 'x';
            }
            if (gesture.axis !== 'y') return;
            // 竖向：不让滑杆接手，也不让浏览器自己滚（它滚的是被滑杆挡住的这一段），由这里滚分类的滚动层。
            event.preventDefault();
            gesture.scroller.scrollTop -= touch.clientY - gesture.lastY;
            gesture.lastY = touch.clientY;
        };
        const onEnd = () => { gesture = null; };

        root.addEventListener('touchstart', onStart, { capture: true, passive: true });
        root.addEventListener('touchmove', onMove, { capture: true, passive: false });
        root.addEventListener('touchend', onEnd, { capture: true, passive: true });
        root.addEventListener('touchcancel', onEnd, { capture: true, passive: true });
        return () => {
            root.removeEventListener('touchstart', onStart, { capture: true });
            root.removeEventListener('touchmove', onMove, { capture: true });
            root.removeEventListener('touchend', onEnd, { capture: true });
            root.removeEventListener('touchcancel', onEnd, { capture: true });
        };
    }, [rootRef, enabled]);
};

type LandscapeSettingsDrawerProps = {
    isOpen: boolean;
    onClose: () => void;
    theme: Theme;
    isDaylight: boolean;
    section: LandscapeSection;
    onSectionChange: (section: LandscapeSection) => void;
    /** The open section's content. */
    children: React.ReactNode;
};

const LandscapeSettingsDrawer: React.FC<LandscapeSettingsDrawerProps> = ({
    isOpen,
    onClose,
    theme,
    isDaylight,
    section,
    onSectionChange,
    children,
}) => {
    const { t } = useTranslation();
    const reduced = useKitReducedMotion();
    const rootRef = useRef<HTMLElement | null>(null);
    const onCloseRef = useRef(onClose);
    onCloseRef.current = onClose;
    useSliderScrollForwarder(rootRef, isOpen);
    useIdleClose(isOpen, onClose);

    useEffect(() => {
        if (!isOpen) return undefined;
        const onPointerDown = (event: PointerEvent) => {
            const root = rootRef.current;
            const target = event.target;
            if (!(target instanceof Node) || root?.contains(target)) return;
            // 下拉菜单画在抽屉外面，点选项不能把抽屉一起收掉。
            if (target instanceof Element && target.closest('[role="listbox"], [role="menu"]')) return;
            onCloseRef.current();
            event.preventDefault();
            event.stopPropagation();
        };
        window.addEventListener('pointerdown', onPointerDown, true);
        return () => window.removeEventListener('pointerdown', onPointerDown, true);
    }, [isOpen]);

    useEffect(() => {
        if (!isOpen) return undefined;
        tellHostOverlay(true);
        const onKey = (event: KeyboardEvent) => {
            if (event.key === 'Escape' && !event.isComposing) {
                event.preventDefault();
                onClose();
            }
        };
        document.addEventListener('keydown', onKey);
        return () => {
            tellHostOverlay(false);
            document.removeEventListener('keydown', onKey);
        };
    }, [isOpen, onClose]);

    const title = t(RAIL.find(item => item.id === section)?.labelKey ?? 'ui.scene');

    return (
        <AnimatePresence>
            {isOpen && (
                <motion.aside
                    ref={rootRef}
                    role="dialog"
                    aria-modal="false"
                    aria-label={t('options.lyricsStyleSettings')}
                    data-testid="landscape-settings-drawer"
                    initial={{ x: 48, opacity: 0 }}
                    animate={{ x: 0, opacity: 1, transition: kitTransition('unfold', reduced) }}
                    exit={{ x: 48, opacity: 0, transition: kitTransition('move', reduced) }}
                    className="zl-drawer st-window"
                    style={{ ...settingsTokens(isDaylight, theme), ...kitMotionTokens(reduced) }}
                    onClick={event => event.stopPropagation()}
                >
                    <nav className="zl-rail" aria-label={t('options.lyricsStyleSettings')}>
                        {RAIL.map(({ id, labelKey, Icon }) => (
                            <button
                                key={id}
                                type="button"
                                aria-current={id === section}
                                onClick={() => onSectionChange(id)}
                                className="zl-rail-item"
                            >
                                <Icon size={20} />
                                <span>{t(labelKey)}</span>
                            </button>
                        ))}
                    </nav>

                    <div className="zl-detail">
                        <header className="zl-detail-head">
                            <h2 className="zl-detail-title">{title}</h2>
                            <button type="button" onClick={onClose} aria-label={t('ui.close')} className="zl-close">
                                <X size={20} />
                            </button>
                        </header>
                        <div className="zl-detail-content">{children}</div>
                    </div>
                </motion.aside>
            )}
        </AnimatePresence>
    );
};

export default LandscapeSettingsDrawer;
