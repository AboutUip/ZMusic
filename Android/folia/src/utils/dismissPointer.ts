// 横屏下滑退出和场景转头用的是同一根手指。退出手势从按下就占住指针，
// 场景在这根手指松开前不转头，沉浸里被拦住的下滑才不会把中间的画面带歪。

let claimedId: number | null = null;

export const claimDismissPointer = (id: number) => {
    claimedId = id;
};

export const releaseDismissPointer = (id: number) => {
    if (claimedId === id) claimedId = null;
};

export const isDismissPointer = (id: number) => claimedId === id;
