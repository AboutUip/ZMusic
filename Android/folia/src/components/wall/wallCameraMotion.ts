// 墙的相机还在被手势或补间改写时，展开海报上的歌词画布停帧。
// 画布和整面墙抢同一块 GPU，拖动途中把 WebGL 上下文挤丢过。

type Listener = (moving: boolean) => void;

const listeners = new Set<Listener>();
let moving = false;
let timer: ReturnType<typeof setTimeout> | null = null;
const SETTLED_MS = 160;

const emit = (next: boolean) => {
    if (moving === next) return;
    moving = next;
    listeners.forEach(listener => listener(next));
};

export const isWallCameraMoving = () => moving;

/** 每次改写相机调一次。停手一小段后才算稳住。 */
export const noteWallCameraMotion = () => {
    emit(true);
    if (timer !== null) clearTimeout(timer);
    timer = setTimeout(() => {
        timer = null;
        emit(false);
    }, SETTLED_MS);
};

export const subscribeWallCameraMoving = (listener: Listener) => {
    listeners.add(listener);
    return () => { listeners.delete(listener); };
};
