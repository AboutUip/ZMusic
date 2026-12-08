// src/zmusic/useSwipeDownDismiss.ts
// 横屏播放页下滑退出。阈值对齐原生横屏（NowPlayingScreen 的 120dp，竖直要明显压过水平）。
// 不跟手：过线才通知宿主收起播放页。手势开始时歌曲墙开着，或右侧设置抽屉开着，整段手势都不认，
// 避免把墙上的拖动和抽屉里的滚动当成退出。

import { useEffect, useRef, type MutableRefObject } from 'react';
import { claimDismissPointer, releaseDismissPointer } from '../utils/dismissPointer';

/** 原生横屏 dismissSwipeThresholdPx = 120.dp。WebView 里 1 CSS 像素就是 1dp。 */
const DISMISS_PX = 120;
/** 与 nowPlayingBlankGestures 的 fireDown 相同：dy > abs(dx) * 1.6。 */
const VERTICAL_RATIO = 1.6;

export const useSwipeDownDismiss = (
    blockedRef: MutableRefObject<boolean>,
    onDismiss: () => void,
) => {
    const onDismissRef = useRef(onDismiss);
    onDismissRef.current = onDismiss;

    useEffect(() => {
        let pointerId = -1;
        let startX = 0;
        let startY = 0;
        let tracking = false;
        let fired = false;
        let swallowClick = false;

        const consume = (event: Event) => {
            event.preventDefault();
            event.stopPropagation();
        };

        const onDown = (event: PointerEvent) => {
            if (event.isPrimary === false) return;
            if (event.pointerType === 'mouse' && event.button !== 0) return;
            // 松手后的 click 若被浏览器吃掉，标记会留到下一次按下。这里清掉，避免误吞下一次点击。
            swallowClick = false;
            // 这一帧就要读到。抽屉的点外侧关闭也挂在 window 捕获，但它注册得更晚，这里先看到仍开着的抽屉。
            if (blockedRef.current) {
                pointerId = -1;
                tracking = false;
                return;
            }
            claimDismissPointer(event.pointerId);
            pointerId = event.pointerId;
            startX = event.clientX;
            startY = event.clientY;
            tracking = true;
            fired = false;
        };

        const onMove = (event: PointerEvent) => {
            if (!tracking || event.pointerId !== pointerId) return;
            if (fired) {
                consume(event);
                return;
            }
            const dx = event.clientX - startX;
            const dy = event.clientY - startY;
            const vertical = dy >= 4 && dy > Math.abs(dx) * VERTICAL_RATIO;
            const horizontal = Math.abs(dx) >= 8 && Math.abs(dx) > dy * VERTICAL_RATIO;
            if (horizontal) {
                releaseDismissPointer(pointerId);
                pointerId = -1;
                tracking = false;
                return;
            }
            if (!vertical) return;
            consume(event);
            if (dy < DISMISS_PX) return;
            fired = true;
            swallowClick = true;
            onDismissRef.current();
        };

        const onUp = (event: PointerEvent) => {
            if (event.pointerId !== pointerId) return;
            if (fired) consume(event);
            releaseDismissPointer(event.pointerId);
            pointerId = -1;
            tracking = false;
        };

        const onClick = (event: MouseEvent) => {
            if (!swallowClick) return;
            swallowClick = false;
            consume(event);
        };

        window.addEventListener('pointerdown', onDown, true);
        window.addEventListener('pointermove', onMove, true);
        window.addEventListener('pointerup', onUp, true);
        window.addEventListener('pointercancel', onUp, true);
        window.addEventListener('click', onClick, true);
        return () => {
            window.removeEventListener('pointerdown', onDown, true);
            window.removeEventListener('pointermove', onMove, true);
            window.removeEventListener('pointerup', onUp, true);
            window.removeEventListener('pointercancel', onUp, true);
            window.removeEventListener('click', onClick, true);
        };
    }, [blockedRef]);
};
