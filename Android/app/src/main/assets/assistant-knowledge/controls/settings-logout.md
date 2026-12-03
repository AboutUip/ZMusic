# settings-logout

- id: settings-logout
- screen: 设置总页
- reach: 竖屏：主页右上角齿轮。横屏：左侧栏底部「设置」。
- region: 设置列表 · 账号
- place: 账号组唯一一行，设置列表最底
- label: 退出登录
- when: 音乐模式且已有账号组。播客不显示账号组。
- does: 先弹出确认框，确认按钮是「退出」。确认后当前账号退出，播放停止。
