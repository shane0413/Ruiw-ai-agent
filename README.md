# Ruiw Agent（Android）

`ruiw_agent.py` 的 Kotlin 原生重写版：DeepSeek Function Calling + 手机文件管理 + DuckDuckGo 搜索 + 网页读取 + Shell（需确认）。

## 用 GitHub 构建 APK（不需要电脑）

1. 把整个项目推送到你自己的 GitHub 仓库（`main` 分支）。
   - 在 Codespaces 里：上传 zip → `unzip RuiwAgent.zip` → 把文件移到仓库根目录 → `git add . && git commit -m init && git push`
2. 打开仓库的 **Actions** 页面，等 `Build APK` 跑完（约 3–6 分钟）。
3. 点进这次运行，在底部 **Artifacts** 下载 `RuiwAgent-debug-apk`，解压得到 `app-debug.apk`，安装到手机。
   - 第一次安装需要允许「安装未知来源应用」。

之后每次 push 都会自动重新构建。也可以在 Actions 页面手动点 **Run workflow**。

## 第一次使用

1. 打开 App，输入 DeepSeek API Key（可在右上角「设置」里修改）。
2. 点顶部「去授权」，在系统页面打开「所有文件访问权限」，之后 AI 才能管理共享存储里的文件。
3. 直接输入任务。写入 / 复制 / 移动 / 删除文件和执行命令时会弹窗让你确认。

## 和 Python 版的差别

- 工作目录是手机共享存储根目录（`/storage/emulated/0`），不再依赖 `termux-setup-storage`。
- `run_shell` 用的是 Android 自带的 `/system/bin/sh`，只有基础命令，没有 Termux 里的 `pkg`、`python`、`git` 等。
- 写入文件的确认弹窗合并为一次，并显示内容预览。
- 搜索结果里的链接会还原成真实网址（原来是 DuckDuckGo 跳转链接）。
- 网页读取增加了 DNS 解析后的内网地址检查，防止被引导访问内网。
- 对话历史不会跨重启保存；退出 App 后重新开始。
- DuckDuckGo 在部分网络环境下无法直连，搜索失败时需要检查网络。

## 项目结构

```
app/src/main/java/com/ruiw/agent/
  MainActivity.kt      入口、存储权限
  AgentViewModel.kt    Agent 主循环、对话状态、确认弹窗
  DeepSeek.kt          DeepSeek API 调用
  Tools.kt             文件 / Shell / 搜索 / 网页工具
  ToolSchemas.kt       发给模型的工具定义
  Http.kt              OkHttp 客户端与内网地址检查
  ChatScreen.kt        聊天界面（Jetpack Compose）
  Theme.kt             主题
.github/workflows/build.yml   云端构建 APK
```
