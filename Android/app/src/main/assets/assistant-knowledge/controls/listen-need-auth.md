# listen-need-auth

- id: listen-need-auth
- screen: 一起听面板
- reach: 点「一起听」（more-listen-together）。未授权时面板仍会在登录流程里出现；未登录状态下面板顶部主按钮就是这项。
- region: 面板上部主按钮
- place: 说明文字下面第一颗实心按钮。它下面还有一颗线框按钮「扫描一起听邀请」。
- label: 授权后开启
- when: 创意工坊未登录（workshop 会话为空）。网易云是否已登录不够，这里要的是创意工坊授权。
- does: 打开创意工坊登录。登录成功后回到并打开一起听面板。
