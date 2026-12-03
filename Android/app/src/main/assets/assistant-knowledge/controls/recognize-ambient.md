# recognize-ambient

- id: recognize-ambient
- screen: 怎么识对话框
- reach: 同上。
- region: 对话框第三按钮
- place: 主按钮「哼歌识别」之外的「听歌识别」。
- label: 听歌识别
- when: 对话框已出现。
- does: 已有悬浮窗权限则开始挂到其他应用上听。没有则提示「需要悬浮窗才能挂到其他应用上听」，并跳到系统悬浮窗权限页。
