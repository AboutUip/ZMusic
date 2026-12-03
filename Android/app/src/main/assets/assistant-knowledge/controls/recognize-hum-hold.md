# recognize-hum-hold

- id: recognize-hum-hold
- screen: 哼歌识曲
- reach: 功能 → 识曲 → 哼歌识别。
- region: 页面正中大圆
- place: 标题「哼歌识曲」下面正中的大圆，图标是人像。圆下面字默认是「按住哼唱」。
- label: 按住哼唱
- when: 麦克风已允许。
- does: 按住开始哼，松手结束。太短提示「再哼长一点」；没认出提示「没认出，再试一次」或「这次没听成」；识别中圆下是「正在猜」。
