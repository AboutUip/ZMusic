# classic-rotate

- id: classic-rotate
- screen: 竖屏经典播放页
- reach: 打开竖屏经典播放页。设置里「横屏模式」要开着，这颗按钮才会画出来。
- region: 顶栏右侧
- place: 顶栏最右。私人漫游时它左边还有漫游按钮。图标是旋转或锁。
- label: 旋转或锁定（无文字）
- when: 设置 → 应用 →「横屏模式」已开启。系统方向被锁死时，这颗会强制转到横屏；系统允许自动旋转时，它切换本次会话的方向锁。
- does: 转到横屏，或锁定/解开当前方向。横屏播放页是另一套按钮，见 screen-player-landscape。
