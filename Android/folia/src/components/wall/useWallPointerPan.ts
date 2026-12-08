// src/components/wall/useWallPointerPan.ts

import { animate } from 'framer-motion';
import { useCallback, useEffect, useRef, type MutableRefObject, type PointerEvent, type MouseEvent, type RefObject } from 'react';
import type { Bounds } from './layout';
import type { LatticeCamera } from './useWallCameraPan';
import { createWallWheelClassifier, stepWallWheel, wallWheelDelta, WALL_PAN_INERTIA } from './wallPanMotion';

// Drag and wheel panning. Camera writes bypass React state; only the cull bounds are published.
// 鼠标滚轮平滑、触控板直接跟手（判别与参数见 wallPanMotion.ts）。平滑滚动占用共享的 animationRef，
// 所以 panTo / bravais 的补间、按下拖动、键盘输入一开始就会把它停在原地；降低动效时滚轮也一帧到位。

const DRAG_THRESHOLD_PX = 7;
const CULL_EDGE_MARGIN_PX = 180;
/** 捏合能到的倍数。下限仍能看清封面拼贴，上限放大后封面会换成更清晰的一档。 */
export const WALL_PINCH_SCALE_MIN = 0.34;
export const WALL_PINCH_SCALE_MAX = 1.85;
// 两下 wheel 之间隔得比这短就算同一次手势（触控板 / 惯性约 16ms 一下；停手再滚是新手势，按光标下面的东西重新算）。
const WHEEL_LATCH_MS = 160;
// 锁定期间光标挪开超过这么多才算换了目标（墙在光标下滑动时浏览器补发的 pointermove 坐标不变）。
const LATCH_MOVE_PX = 4;

type WallPointerPanOptions = {
    applyCamera: (camera: LatticeCamera, updateBounds?: boolean) => void;
    animationRef: MutableRefObject<{ stop: () => void } | null>;
    stopPan: () => void;
    containerRef: RefObject<HTMLDivElement | null>;
    reducedMotion: boolean | null;
    overscan: number;
    bounds: Bounds;
    cameraRef: MutableRefObject<LatticeCamera>;
    getWorldBounds: (camera: LatticeCamera, viewport: { width: number; height: number }) => Bounds;
    viewportRef: MutableRefObject<{ width: number; height: number }>;
    /** 用户捏合改过倍数。之后窗口尺寸变化不再把相机拉回默认档。 */
    onUserScale?: () => void;
    /** 捏合开始 / 结束。墙只在这段给变换层加 will-change，松手后按最终倍数重画一次。 */
    onPinchActive?: (active: boolean) => void;
    /**
     * 松手后由墙自己等新封面档解码完，再拿掉 will-change 并重画。
     * 没有这个回调时，松手立刻重画。
     */
    onPinchRelease?: () => void;
    /** 单指已经拖动，或双指捏合进行中。用来关掉手指下的封面 hover 滤镜。 */
    onPanActive?: (active: boolean) => void;
    /**
     * 拖动越过阈值、捏合开始时各一次。调用方把剔除范围一次铺开。
     * 手势进行中不再为了这个回调重新订阅监听：重新订阅会清掉正在按住的手指。
     */
    onGestureReserve?: (kind: 'pan' | 'pinch') => void;
    /**
     * 手指按住平移时不因靠近剔除边缘而 setState。松手（或惯性结束）再裁一次。
     * 边缘上的 setState 会让墙重渲染；若监听因此重挂，这次手势会被掐断。
     */
    deferCullWhileDragging?: boolean;
};

export const useWallPointerPan = ({
    applyCamera, animationRef, stopPan, containerRef, reducedMotion, overscan,
    bounds, cameraRef, getWorldBounds, viewportRef, onUserScale, onPinchActive,
    onPinchRelease, onPanActive, onGestureReserve, deferCullWhileDragging = false,
}: WallPointerPanOptions) => {
    const boundsRef = useRef(bounds);
    boundsRef.current = bounds;
    // 渲染期写入。监听 effect 只挂一次，手势回调一律读这里，避免每次渲染重挂监听并把手指清掉。
    const latestRef = useRef({
        applyCamera, stopPan, reducedMotion, overscan, getWorldBounds,
        onUserScale, onPinchActive, onPinchRelease, onPanActive, onGestureReserve, deferCullWhileDragging,
    });
    latestRef.current = {
        applyCamera, stopPan, reducedMotion, overscan, getWorldBounds,
        onUserScale, onPinchActive, onPinchRelease, onPanActive, onGestureReserve, deferCullWhileDragging,
    };
    // 手指还按着、并且已经过了拖动阈值。这段里推迟剔除。
    const fingerDragRef = useRef(false);
    const pointerRef = useRef<{
        id: number;
        start: { x: number; y: number };
        camera: { x: number; y: number };
        last: { x: number; y: number; time: number };
        vx: number;
        vy: number;
        dragged: boolean;
    } | null>(null);
    // Read by the poster click handler so a drag that ends on a card does not open it.
    const didDragRef = useRef(false);
    const pointersRef = useRef(new Map<number, { x: number; y: number }>());
    const pinchRef = useRef<{
        dist: number;
        scale: number;
        cameraX: number;
        cameraY: number;
        midX: number;
        midY: number;
    } | null>(null);

    const publishDeferredCull = useCallback(() => {
        if (!latestRef.current.deferCullWhileDragging) return;
        latestRef.current.applyCamera(cameraRef.current, true);
    }, [cameraRef]);

    // Republishing bounds is what triggers a re-cull, so only do it near the edge of what is culled.
    // 手指按住时（调用方要求推迟）只写 DOM，松手再裁。
    const updateCamera = useCallback((x: number, y: number) => {
        const next = { ...cameraRef.current, x, y };
        const latest = latestRef.current;
        if (latest.deferCullWhileDragging && fingerDragRef.current) {
            latest.applyCamera(next, false);
            return;
        }
        const visible = latest.getWorldBounds(next, viewportRef.current);
        const culled = boundsRef.current;
        const padding = latest.overscan - CULL_EDGE_MARGIN_PX;
        const nearCullEdge = visible.left < culled.left - padding
            || visible.right > culled.right + padding
            || visible.top < culled.top - padding
            || visible.bottom > culled.bottom + padding;
        latest.applyCamera(next, nearCullEdge);
    }, [cameraRef, viewportRef]);

    const interrupt = useCallback(() => {
        latestRef.current.stopPan();
    }, []);

    const beginPinch = useCallback((container: HTMLDivElement) => {
        // 已经在捏了就别重打基准：后到的 pointerdown 会把刚算出的倍数清掉，看起来像捏不动。
        if (pinchRef.current) return;
        const points = [...pointersRef.current.entries()];
        if (points.length < 2) return;
        const [first, second] = points;
        const midX = (first[1].x + second[1].x) / 2;
        const midY = (first[1].y + second[1].y) / 2;
        const camera = cameraRef.current;
        pointerRef.current = null;
        fingerDragRef.current = false;
        didDragRef.current = true;
        pinchRef.current = {
            dist: Math.max(1, Math.hypot(first[1].x - second[1].x, first[1].y - second[1].y)),
            scale: camera.scale,
            cameraX: camera.x,
            cameraY: camera.y,
            midX,
            midY,
        };
        const latest = latestRef.current;
        latest.onUserScale?.();
        latest.onPinchActive?.(true);
        latest.onPanActive?.(true);
        latest.onGestureReserve?.('pinch');
        for (const [id] of points) {
            try { container.setPointerCapture(id); } catch { /* 指针可能已经结束 */ }
        }
    }, [cameraRef]);

    const applyPinch = useCallback(() => {
        const pinch = pinchRef.current;
        const points = [...pointersRef.current.values()];
        if (!pinch || points.length < 2) return;
        const [first, second] = points;
        const midX = (first.x + second.x) / 2;
        const midY = (first.y + second.y) / 2;
        const dist = Math.max(1, Math.hypot(first.x - second.x, first.y - second.y));
        const scale = Math.min(WALL_PINCH_SCALE_MAX, Math.max(WALL_PINCH_SCALE_MIN, pinch.scale * dist / pinch.dist));
        const worldX = (pinch.midX - pinch.cameraX) / pinch.scale;
        const worldY = (pinch.midY - pinch.cameraY) / pinch.scale;
        // 捏合过程只改变换。剔除和封面清晰度留到松手，避免每帧 setState 把 will-change 拆掉重画。
        latestRef.current.applyCamera({
            x: midX - worldX * scale,
            y: midY - worldY * scale,
            scale,
        }, false);
    }, []);

    const onPointerDown = useCallback((event: PointerEvent<HTMLDivElement>) => {
        // 触屏第二根手指的 button 在部分 WebView 上不是 0。鼠标仍只认左键。
        if (event.pointerType === 'mouse' && event.button !== 0) return;
        const onControl = event.target instanceof Element
            && Boolean(event.target.closest('button, input, select, textarea, a, [contenteditable="true"], [role="slider"]'));
        if (onControl && pointersRef.current.size === 0) return;
        interrupt();
        pointersRef.current.set(event.pointerId, { x: event.clientX, y: event.clientY });
        if (pointersRef.current.size >= 2) {
            beginPinch(event.currentTarget);
            return;
        }
        didDragRef.current = false;
        pointerRef.current = {
            id: event.pointerId,
            start: { x: event.clientX, y: event.clientY },
            camera: { x: cameraRef.current.x, y: cameraRef.current.y },
            last: { x: event.clientX, y: event.clientY, time: event.timeStamp },
            vx: 0, vy: 0, dragged: false,
        };
    }, [beginPinch, cameraRef, interrupt]);

    const onPointerMove = useCallback((event: PointerEvent<HTMLDivElement>) => {
        const tracked = pointersRef.current.get(event.pointerId);
        if (tracked) {
            tracked.x = event.clientX;
            tracked.y = event.clientY;
        }
        if (pinchRef.current && pointersRef.current.size >= 2) {
            applyPinch();
            return;
        }
        const pointer = pointerRef.current;
        if (!pointer || pointer.id !== event.pointerId) return;
        const dx = event.clientX - pointer.start.x;
        const dy = event.clientY - pointer.start.y;
        if (!pointer.dragged && Math.hypot(dx, dy) > DRAG_THRESHOLD_PX) {
            pointer.dragged = true;
            didDragRef.current = true;
            fingerDragRef.current = true;
            latestRef.current.onPanActive?.(true);
            if (latestRef.current.deferCullWhileDragging) latestRef.current.onGestureReserve?.('pan');
            try { event.currentTarget.setPointerCapture(event.pointerId); } catch { /* 指针可能已经结束 */ }
        }
        const elapsed = event.timeStamp - pointer.last.time;
        if (elapsed > 0) {
            pointer.vx = (event.clientX - pointer.last.x) / elapsed * 1000;
            pointer.vy = (event.clientY - pointer.last.y) / elapsed * 1000;
        }
        pointer.last = { x: event.clientX, y: event.clientY, time: event.timeStamp };
        if (pointer.dragged) updateCamera(pointer.camera.x + dx, pointer.camera.y + dy);
    }, [applyPinch, updateCamera]);

    // Continue along the release velocity; stale samples and cancelled gestures never coast.
    const endPinch = useCallback(() => {
        if (!pinchRef.current) return;
        pinchRef.current = null;
        fingerDragRef.current = false;
        const latest = latestRef.current;
        if (latest.onPinchRelease) {
            // 捏合自己加过拖动标记。先清掉，松手后的重画才不会被当成“手指还按着”。
            latest.onPanActive?.(false);
            latest.onPinchRelease();
            return;
        }
        // 先放下 will-change 的标记，再按最终倍数裁一次、换封面清晰度。
        latest.onPinchActive?.(false);
        latest.onPanActive?.(false);
        latest.applyCamera(cameraRef.current, true);
    }, [cameraRef]);

    const onPointerUp = useCallback((event: PointerEvent<HTMLDivElement>) => {
        pointersRef.current.delete(event.pointerId);
        if (event.currentTarget.hasPointerCapture(event.pointerId)) event.currentTarget.releasePointerCapture(event.pointerId);
        if (pinchRef.current) {
            if (pointersRef.current.size < 2) endPinch();
            pointerRef.current = null;
            return;
        }
        const pointer = pointerRef.current;
        if (!pointer || pointer.id !== event.pointerId) return;
        pointerRef.current = null;
        const wasDragging = fingerDragRef.current;
        fingerDragRef.current = false;
        if (wasDragging) latestRef.current.onPanActive?.(false);
        const reduced = latestRef.current.reducedMotion;
        const coast = pointer.dragged && !reduced && event.timeStamp - pointer.last.time <= WALL_PAN_INERTIA.staleReleaseMs
            && Math.hypot(pointer.vx, pointer.vy) >= WALL_PAN_INERTIA.minSpeed;
        if (!coast) {
            if (wasDragging) publishDeferredCull();
            return;
        }
        const from = cameraRef.current;
        const speed = Math.hypot(pointer.vx, pointer.vy);
        const velocity = Math.min(speed, WALL_PAN_INERTIA.maxSpeed);
        animationRef.current = animate(0, velocity * WALL_PAN_INERTIA.power, {
            type: 'inertia', velocity, power: WALL_PAN_INERTIA.power, timeConstant: WALL_PAN_INERTIA.timeConstant,
            restDelta: WALL_PAN_INERTIA.restDelta,
            onUpdate: distance => updateCamera(from.x + distance * pointer.vx / speed, from.y + distance * pointer.vy / speed),
            onComplete: () => publishDeferredCull(),
        });
    }, [animationRef, cameraRef, endPinch, publishDeferredCull, updateCamera]);

    const onPointerCancel = useCallback((event: PointerEvent<HTMLDivElement>) => {
        // 第二根手指落下时，Android WebView 会取消第一根指针。捏合改由 touch 事件接着算，这里不收场。
        if (event.pointerType === 'touch' && (pinchRef.current || pointersRef.current.size >= 2)) {
            if (!pinchRef.current) beginPinch(event.currentTarget);
            return;
        }
        pointersRef.current.delete(event.pointerId);
        if (pinchRef.current && pointersRef.current.size < 2) endPinch();
        if (pointerRef.current?.id !== event.pointerId) return;
        pointerRef.current = null;
        const wasDragging = fingerDragRef.current;
        fingerDragRef.current = false;
        if (wasDragging) latestRef.current.onPanActive?.(false);
        interrupt();
        if (wasDragging) publishDeferredCull();
    }, [beginPinch, endPinch, interrupt, publishDeferredCull]);

    const onClickCapture = useCallback((event: MouseEvent<HTMLDivElement>) => {
        if (!didDragRef.current || event.detail === 0) return;
        didDragRef.current = false;
        event.preventDefault();
        event.stopPropagation();
    }, []);

    // 平滑滚轮的状态：还没走完的屏幕位移、下一帧、上一帧的时刻。运行时它的 handle 就挂在 animationRef 上。
    const wheelRef = useRef<{
        pending: { x: number; y: number };
        frame: number | null;
        lastTime: number | null;
        handle: { stop: () => void };
    } | null>(null);

    useEffect(() => {
        const container = containerRef.current;
        if (!container) return;
        // 两指缩放不交给浏览器。不 preventDefault 的话，WebView 会把这次手势收成系统缩放，
        // 指针被 pointercancel 截断，墙的倍数停在按下的那一帧。
        const syncTouches = (touches: TouchList) => {
            const live = new Set<number>();
            for (let index = 0; index < touches.length; index += 1) {
                const touch = touches.item(index);
                if (!touch) continue;
                live.add(touch.identifier);
                pointersRef.current.set(touch.identifier, { x: touch.clientX, y: touch.clientY });
            }
            if (!pinchRef.current) return;
            for (const id of [...pointersRef.current.keys()]) {
                if (!live.has(id)) pointersRef.current.delete(id);
            }
        };
        const onTouchStart = (event: TouchEvent) => {
            if (event.touches.length < 2) return;
            if (event.cancelable) event.preventDefault();
            syncTouches(event.touches);
            beginPinch(container);
        };
        const onTouchMove = (event: TouchEvent) => {
            const pinching = event.touches.length >= 2 || pinchRef.current !== null;
            const dragging = pointerRef.current?.dragged === true;
            if (!pinching && !dragging) return;
            if (event.cancelable) event.preventDefault();
            if (event.touches.length < 2) return;
            syncTouches(event.touches);
            if (!pinchRef.current) beginPinch(container);
            applyPinch();
        };
        const onTouchEnd = (event: TouchEvent) => {
            // 不管捏合有没有建立，都按还在屏幕上的触点清掉已经离开的 id。
            // 否则一次被取消的指针会留在表里，下一次单击会被当成第二根手指，点击打不开海报。
            const live = new Set<number>();
            for (let index = 0; index < event.touches.length; index += 1) {
                const touch = event.touches.item(index);
                if (touch) live.add(touch.identifier);
            }
            for (const id of [...pointersRef.current.keys()]) {
                if (!live.has(id)) pointersRef.current.delete(id);
            }
            if (!pinchRef.current || event.touches.length >= 2) return;
            endPinch();
        };
        container.addEventListener('touchstart', onTouchStart, { passive: false });
        container.addEventListener('touchmove', onTouchMove, { passive: false });
        container.addEventListener('touchend', onTouchEnd);
        container.addEventListener('touchcancel', onTouchEnd);
        const classify = createWallWheelClassifier();
        // 交接（翻牌到另一面墙）期间不接滚轮，正在平滑的也停下：交接要按此刻的相机量磁贴位置。
        const inHandoff = () => Boolean(container.closest('[data-wall-handoff]'));
        const stopWheel = () => {
            const wheel = wheelRef.current;
            if (!wheel) return;
            if (wheel.frame !== null) cancelAnimationFrame(wheel.frame);
            wheelRef.current = null;
            if (animationRef.current === wheel.handle) animationRef.current = null;
        };
        const tick = (now: number) => {
            const wheel = wheelRef.current;
            if (!wheel) return;
            wheel.frame = null;
            if (inHandoff()) {
                stopWheel();
                return;
            }
            const dt = wheel.lastTime === null ? 1000 / 60 : now - wheel.lastTime;
            wheel.lastTime = now;
            const { step, pending } = stepWallWheel(wheel.pending, dt);
            const from = cameraRef.current;
            const requested = { x: from.x + step.x, y: from.y + step.y };
            updateCamera(requested.x, requested.y);
            // 宿主钳制了相机（bravais 有限拼贴的边界）：这个轴上剩下的位移作废，免得反向滚动要先抵掉顶在边上的那段。
            const actual = cameraRef.current;
            wheel.pending = {
                x: Math.abs(actual.x - requested.x) > 0.5 ? 0 : pending.x,
                y: Math.abs(actual.y - requested.y) > 0.5 ? 0 : pending.y,
            };
            if (wheel.pending.x === 0 && wheel.pending.y === 0) {
                stopWheel();
                return;
            }
            wheel.frame = requestAnimationFrame(tick);
        };
        // 一次滚动手势锁定在墙上：触控板双指平移时光标不动、墙在动，叠在墙上的东西（bravais 的海报缝）会滑到光标下面，
        // 之后的 wheel 落到它身上、不再经过墙——上一下 wheel 不久之前还在推墙，就接着算墙的（同浏览器原生滚动的锁定）。
        // 锁定时才在 window 上挂监听（平时不拦整页的 wheel）；隔 WHEEL_LATCH_MS 没有 wheel 或光标真的挪开了就解开——
        // 惯性还没停时把光标移到缝里的列表上再滚，滚的是列表，不是墙。
        let latch: { timer: number; x: number; y: number } | null = null;
        const releaseLatch = () => {
            if (!latch) return;
            window.clearTimeout(latch.timer);
            latch = null;
            window.removeEventListener('wheel', onLatchedWheel, { capture: true });
            window.removeEventListener('pointermove', onLatchMove, true);
        };
        const holdLatch = (event: WheelEvent) => {
            if (!latch) {
                latch = { timer: 0, x: event.clientX, y: event.clientY };
                window.addEventListener('wheel', onLatchedWheel, { passive: false, capture: true });
                window.addEventListener('pointermove', onLatchMove, true);
            }
            window.clearTimeout(latch.timer);
            latch.timer = window.setTimeout(releaseLatch, WHEEL_LATCH_MS);
        };
        const onLatchMove = (event: globalThis.PointerEvent) => {
            if (latch && Math.hypot(event.clientX - latch.x, event.clientY - latch.y) > LATCH_MOVE_PX) releaseLatch();
        };
        const onLatchedWheel = (event: WheelEvent) => {
            if (event.target instanceof Node && container.contains(event.target)) return;
            event.stopPropagation();
            onWheel(event);
        };
        const onWheel = (event: WheelEvent) => {
            if (event.ctrlKey || event.metaKey) return;
            event.preventDefault();
            holdLatch(event);
            if (pointerRef.current || inHandoff()) return;
            const source = classify(event);
            const { dx, dy } = wallWheelDelta(event, viewportRef.current.height);
            let wheel = wheelRef.current;
            if (source === 'trackpad' || latestRef.current.reducedMotion) {
                // 直接跟手：把还没走完的平滑位移一并补上，当帧到位（滚动总量与输入一致）。
                const carry = wheel && animationRef.current === wheel.handle ? wheel.pending : { x: 0, y: 0 };
                const from = cameraRef.current;
                stopPan();
                stopWheel();
                updateCamera(from.x + carry.x - dx, from.y + carry.y - dy);
                return;
            }
            // 鼠标滚轮：位移叠加到剩余里，正在平滑就接着追；否则先停掉别的相机动画（补间、惯性）再起一段。
            if (!wheel || animationRef.current !== wheel.handle) {
                stopPan();
                stopWheel();
                const next = {
                    pending: { x: 0, y: 0 },
                    frame: null,
                    lastTime: null,
                    handle: { stop: () => { if (wheelRef.current === next) stopWheel(); } },
                };
                wheel = next;
                wheelRef.current = next;
                animationRef.current = next.handle;
            }
            wheel.pending = { x: wheel.pending.x - dx, y: wheel.pending.y - dy };
            if (wheel.frame === null) wheel.frame = requestAnimationFrame(tick);
        };
        const cancel = (publish: boolean) => {
            pointerRef.current = null;
            pointersRef.current.clear();
            fingerDragRef.current = false;
            latestRef.current.onPanActive?.(false);
            if (pinchRef.current) {
                pinchRef.current = null;
                latestRef.current.onPinchActive?.(false);
            }
            interrupt();
            // 卸掉监听时组件也在卸，不能再 setState。手势被键盘或失焦打断时，把裁剪收到最终相机。
            if (publish && latestRef.current.deferCullWhileDragging) {
                latestRef.current.applyCamera(cameraRef.current, true);
            }
        };
        // 只按修饰键（按住 Shift 横向滚动时 Shift 会自动重复 keydown）不算键盘输入，不打断平滑滚动。
        const onKeyDown = (event: KeyboardEvent) => {
            if (event.key === 'Shift' || event.key === 'Control' || event.key === 'Alt' || event.key === 'Meta') return;
            cancel(true);
        };
        const endOutside = (event: globalThis.PointerEvent) => {
            // 第二指落下时 WebView 会取消第一根指针。捏合还在，不能把整段手势清掉。
            if (event.type === 'pointercancel' && event.pointerType === 'touch'
                && (pinchRef.current || pointersRef.current.size >= 2)) return;
            // 落在墙里的抬起由 onPointerUp 收尾（含惯性）。这里只接墙外松开和真正的取消。
            if (event.type === 'pointerup' && event.target instanceof Node && container.contains(event.target)) return;
            if (pointerRef.current?.id === event.pointerId) cancel(true);
        };
        const onBlur = () => cancel(true);
        window.addEventListener('pointerup', endOutside);
        window.addEventListener('pointercancel', endOutside);
        container.addEventListener('wheel', onWheel, { passive: false });
        container.addEventListener('keydown', onKeyDown, true);
        window.addEventListener('blur', onBlur);
        return () => {
            container.removeEventListener('touchstart', onTouchStart);
            container.removeEventListener('touchmove', onTouchMove);
            container.removeEventListener('touchend', onTouchEnd);
            container.removeEventListener('touchcancel', onTouchEnd);
            container.removeEventListener('wheel', onWheel);
            releaseLatch();
            container.removeEventListener('keydown', onKeyDown, true);
            window.removeEventListener('blur', onBlur);
            window.removeEventListener('pointerup', endOutside);
            window.removeEventListener('pointercancel', endOutside);
            cancel(false);
            stopWheel();
        };
    }, [animationRef, applyPinch, beginPinch, cameraRef, containerRef, endPinch, interrupt, updateCamera, viewportRef]);

    return { didDragRef, onPointerDown, onPointerMove, onPointerUp, onPointerCancel, onClickCapture };
};
