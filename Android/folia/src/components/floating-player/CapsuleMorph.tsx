import React, { useEffect, useLayoutEffect, useRef, type ReactNode } from 'react';
import { animate, motion, useMotionValue, useTransform, type MotionValue } from 'framer-motion';

// src/components/floating-player/CapsuleMorph.tsx
// 底部胶囊的展开 / 收起。以前宽屏靠 framer 的 layout（整颗胶囊做缩放），进度条被拉扁，打断时缩放一撤就闪；
// 紧凑档靠 CSS 关键帧，from 是写死的，打断就从起点重放，进度条又在裁切区外面，先被切掉再换一颗。
// 收起和展开两套排布都留着，进度条只有一颗，位置和宽度在两个坑之间按同一条弹簧插值。
// 弹簧从当前值接着走到新目标，连着打断也不会跳回起点。

const SPRING = { type: 'spring' as const, stiffness: 280, damping: 32, mass: 1, restDelta: 0.001, restSpeed: 0.01 };

/** 0→1 的可打断弹簧。降级时直接落到目标。 */
export const useInterruptibleMotion = (target: number, reduced: boolean): MotionValue<number> => {
    const value = useMotionValue(target);
    useEffect(() => {
        if (reduced || Math.abs(value.get() - target) < 0.001) {
            value.set(target);
            return undefined;
        }
        const controls = animate(value, target, SPRING);
        return () => controls.stop();
    }, [reduced, target, value]);
    return value;
};

/** 进度条在这一形态里占的位置。本身不画条，真的那颗浮在两层上面。 */
export const ProgressSlot: React.FC<{ which: 'collapsed' | 'expanded'; line?: boolean }> = ({ which, line }) => (
    <div data-progress-slot={which} className={line ? 'h-[3px] w-full' : 'h-4 w-full'} />
);

const ancestorOpacity = (element: HTMLElement, stop: HTMLElement): number => {
    let opacity = 1;
    let node: HTMLElement | null = element;
    while (node && node !== stop) {
        const value = Number.parseFloat(getComputedStyle(node).opacity);
        if (!Number.isNaN(value)) opacity *= value;
        node = node.parentElement;
    }
    return opacity;
};

const pickSlot = (root: HTMLElement, which: 'collapsed' | 'expanded'): HTMLElement | null => {
    const slots = [...root.querySelectorAll(`[data-progress-slot="${which}"]`)] as HTMLElement[];
    if (slots.length === 0) return null;
    return slots.reduce((best, slot) => (
        ancestorOpacity(slot, root) > ancestorOpacity(best, root) ? slot : best
    ));
};

type CapsuleMorphProps = {
    /** 0 收起，1 展开。和胶囊宽度共用这一条，打断时两边一起回头。 */
    expand: MotionValue<number>;
    /** 宽度公式读这个元素上的 --capsule-expand。 */
    shellRef: { readonly current: HTMLElement | null };
    expanded: boolean;
    collapsed: ReactNode;
    expandedView: ReactNode;
    bar: ReactNode;
    /** 收起端是歌名下的细线：同一颗条缩成细线，并把时间数字收起来。 */
    fromLine?: boolean;
    /** 收起时不让这条接收拖动（点胶囊是去展开）。 */
    blockSeekWhenCollapsed?: boolean;
    onFrame?: () => void;
};

export const CapsuleMorph: React.FC<CapsuleMorphProps> = ({
    expand,
    shellRef,
    expanded,
    collapsed,
    expandedView,
    bar,
    fromLine = false,
    blockSeekWhenCollapsed = false,
    onFrame,
}) => {
    const rootRef = useRef<HTMLDivElement>(null);
    const barRef = useRef<HTMLDivElement>(null);
    const onFrameRef = useRef(onFrame);
    onFrameRef.current = onFrame;
    const collapsedOpacity = useTransform(expand, value => 1 - value);

    useLayoutEffect(() => {
        const root = rootRef.current;
        if (!root) return undefined;

        const apply = () => {
            const collapsedLayout = root.querySelector('[data-capsule-layout="collapsed"]');
            const expandedLayout = root.querySelector('[data-capsule-layout="expanded"]');
            const barElement = barRef.current;
            if (!collapsedLayout || !expandedLayout || !barElement) return;

            const t = expand.get();
            const encoded = t.toFixed(4);
            // 先写成这一帧的宽度和细线比例，再量。不然进度条还追着上一档的胶囊宽。
            shellRef.current?.style.setProperty('--capsule-expand', encoded);
            root.style.setProperty('--capsule-expand', encoded);

            const fromHeight = collapsedLayout.getBoundingClientRect().height;
            const toHeight = expandedLayout.getBoundingClientRect().height;
            root.style.height = `${fromHeight + (toHeight - fromHeight) * t}px`;

            const collapsedSlot = pickSlot(root, 'collapsed');
            const expandedSlot = pickSlot(root, 'expanded');
            if (!collapsedSlot || !expandedSlot) return;
            const rootBox = root.getBoundingClientRect();
            const from = collapsedSlot.getBoundingClientRect();
            const to = expandedSlot.getBoundingClientRect();
            const width = from.width + (to.width - from.width) * t;
            barElement.style.width = `${Math.max(0, width)}px`;
            const barHeight = barElement.offsetHeight;
            const fromCenter = from.top + from.height / 2;
            const toCenter = to.top + to.height / 2;
            const top = (fromCenter + (toCenter - fromCenter) * t) - rootBox.top - barHeight / 2;
            const left = (from.left + (to.left - from.left) * t) - rootBox.left;
            barElement.style.transform = `translate3d(${left}px, ${top}px, 0)`;
            barElement.style.pointerEvents = blockSeekWhenCollapsed && t < 0.85 ? 'none' : 'auto';
            onFrameRef.current?.();
        };

        apply();
        const stop = expand.on('change', apply);
        const observer = new ResizeObserver(apply);
        const collapsedLayout = root.querySelector('[data-capsule-layout="collapsed"]');
        const expandedLayout = root.querySelector('[data-capsule-layout="expanded"]');
        if (collapsedLayout) observer.observe(collapsedLayout);
        if (expandedLayout) observer.observe(expandedLayout);
        return () => {
            stop();
            observer.disconnect();
        };
    }, [blockSeekWhenCollapsed, expand, shellRef]);

    return (
        <div
            ref={rootRef}
            className={`capsule-morph relative w-full${fromLine ? ' is-from-line' : ''}`}
        >
            <motion.div
                data-capsule-layout="collapsed"
                aria-hidden={expanded}
                className="absolute inset-x-0 bottom-0"
                style={{ opacity: collapsedOpacity, pointerEvents: expanded ? 'none' : 'auto' }}
            >
                {collapsed}
            </motion.div>
            <motion.div
                data-capsule-layout="expanded"
                aria-hidden={!expanded}
                className="absolute inset-x-0 bottom-0"
                style={{ opacity: expand, pointerEvents: expanded ? 'auto' : 'none' }}
            >
                {expandedView}
            </motion.div>
            <div ref={barRef} className="absolute left-0 top-0 z-[2]">
                {bar}
            </div>
        </div>
    );
};

type CollapseYProps = {
    open: boolean;
    reduced: boolean;
    /** 父级 flex 的 gap。收起时用负外边距把它抵掉，避免空出一条缝。 */
    gapPx?: number;
    children: ReactNode;
};

/** 快捷行的高度。和胶囊同一套弹簧，打断时从当前高度折返。 */
export const CollapseY: React.FC<CollapseYProps> = ({ open, reduced, gapPx = 12, children }) => {
    const progress = useInterruptibleMotion(open ? 1 : 0, reduced);
    const held = useRef(children);
    if (open) held.current = children;
    const innerRef = useRef<HTMLDivElement>(null);
    const fullRef = useRef(0);
    const height = useMotionValue(0);
    const marginBottom = useTransform(progress, value => (value - 1) * gapPx);

    useLayoutEffect(() => {
        const inner = innerRef.current;
        if (!inner) return undefined;
        const publish = () => {
            const next = inner.scrollHeight;
            const target = progress.get() * next;
            if (Math.abs(next - fullRef.current) < 1 && Math.abs(height.get() - target) < 0.5) return;
            fullRef.current = next;
            height.set(target);
        };
        publish();
        const observer = new ResizeObserver(publish);
        observer.observe(inner);
        const stop = progress.on('change', publish);
        return () => {
            stop();
            observer.disconnect();
        };
    }, [children, height, open, progress]);

    return (
        <motion.div style={{ height, marginBottom, opacity: progress, overflow: 'hidden' }}>
            <div ref={innerRef}>{open ? children : held.current}</div>
        </motion.div>
    );
};

export default CapsuleMorph;
