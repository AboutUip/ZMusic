# listen-seats-minus

- id: listen-seats-minus
- screen: 一起听面板
- reach: 已授权且还没开房，或已在房间里查看人数（房间里加减是禁用的）。
- region: 「听歌最大人数」那一行的右侧
- place: 数字左边的「−」。数字右边是「+」。
- label: −
- when: 未进房且当前人数大于 2 时可点。人数范围是 2 到 8。已在房间里这一行整体不可改。
- does: 把准备开启的人数减 1。
