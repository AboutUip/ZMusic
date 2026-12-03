# listen-seats-plus

- id: listen-seats-plus
- screen: 一起听面板
- reach: 与 listen-seats-minus 相同。
- region: 「听歌最大人数」行右侧
- place: 数字右边的「+」。
- label: +
- when: 未进房且当前人数小于 8。已在房间里不可点。
- does: 把准备开启的人数加 1。开启后副标题写明「默认 2 人，开启后不可再改」。
