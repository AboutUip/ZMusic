Xuan.runtime.register(Xuan.runtime.State.Initializing);
Xuan.runtime.register(Xuan.runtime.State.Running);

Xuan.ui.page.define("tune", {
  title: "调试",
  root: {
    type: "scroll",
    children: [
      { type: "text", text: "日志搜集在宿主调试页。", style: "body" }
    ]
  }
});
