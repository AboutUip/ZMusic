# wiki-album

- id: wiki-album
- screen: 歌曲百科
- reach: 打开百科后向下看「所属专辑」。
- region: 百科列表，歌名头下面
- place: 「所属专辑」那一块。有专辑 id 时整块可点。
- label: 所属专辑
- when: 百科加载成功，并且专辑 id 大于 0。没有百科数据、加载失败，或只有一个不能打开的专辑名时，这块不可点或不出现。
- does: 关闭百科并打开该专辑页。
