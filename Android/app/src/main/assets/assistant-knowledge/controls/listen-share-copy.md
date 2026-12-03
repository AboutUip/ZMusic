# listen-share-copy

- id: listen-share-copy
- screen: 一起听分享条
- reach: 房主点「分享一起听」，等邀请卡出来。
- region: 底部分享条，横向一排
- place: 从左到右第 4 个：微信朋友圈、微信好友、QQ好友、仅复制链接。再右边是「保存到相册」。
- label: 仅复制链接
- when: 分享条已打开。
- does: 把邀请码复制到剪贴板，提示「已复制邀请码」。没有可复制文本时提示「复制失败」。
