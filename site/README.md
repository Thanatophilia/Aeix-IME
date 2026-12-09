# Aeix 项目官网

轻量静态单页，无框架、无第三方运行时、无在线字体或统计服务。

## 本地预览

在仓库根目录运行 `python3 -m http.server 8080 --directory site`，然后打开 http://localhost:8080/ 。也可以直接打开 `index.html`。

## 内容说明

- 顶部键盘为 HTML/CSS 交互示意，不是真实截图，也不接入 Rime。候选词固定；部分示意按键禁用。
- A 键帽为官网临时标识，不宣称是 Android 应用正式图标。
- 按 main 核对：主分支 v0.4.2、minSdk 23、librime 1.18.0；公开 Release 为 v0.2.3 的 debug APK。
- 页面不承诺稳定版或全机型验证；当前支持全拼与小鹤双拼，主题尚未提供。
- 不附加第三方素材，不改变项目许可证。

## 发布

官网：https://aeix-ning.vc.ci/

独立工作流 `.github/workflows/pages.yml` 在 main 分支的 `site/` 或工作流自身发生变更时，将 `site/` 上传并部署至 GitHub Pages；也支持手动触发。不改动现有 Android 构建工作流。

更新 Release 或源码版本后，请同步修改页面中的版本说明和下载地址。
