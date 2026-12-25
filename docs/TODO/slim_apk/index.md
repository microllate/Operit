---
fork: https://github.com/microllate/Operit
---
# 精简 arm64 Release

以手机上的 202626919 字节 APK 为基线，目标小于 100 MB。保持聊天、工作区、记忆、工具、语音、OCR 和文件处理流程。先拆分 Ubuntu 镜像，去掉重复的模板工具和无引用的桌面安装包，再裁剪未使用的依赖和资源。记录 Release 大小及需要人工验证的项目。

已安装终端以原有的 .operit_installed_ok 或 etc/issue.net 为准。首次初始化没有本地环境及有效缓存时，从固定提交获取镜像。离线用户可事先将 terminal/src/main/assets/ubuntu-noble-aarch64-pd-v4.18.0.tar.xz 放入手机 Android/data/com.ai.assistance.operit/files/。两种来源均验证 64133552 字节和 SHA-256 91acaa786b8e2fbba56a9fd0f8a1188cee482b5c7baeed707b29ddaa9a294daa，完成后原子移入私有目录。源文件损坏时需移除或更换离线文件。

从全新检出目录构建前，初始化 terminal 子模块，从仓库根目录执行以下命令一次。CI 已包含该步骤。

```sh
git -C terminal apply ../ci/script/hidden-terminal-startup.patch ../ci/script/terminal-archive.patch ../ci/script/terminal-provider.patch
```

Release 开启 R8 和资源裁剪，保留类名、应用反射入口、动态图标和原生接口。按基线 ZIP 条目估算，移除 Ubuntu、desktop.apk 及重复 AAPT2 后约 124.4 MiB，最终大小看 Android Build 的任务摘要。人工验证覆盖安装后已有终端与隐藏命令、首次离线初始化、登录和聊天续传、工作区总结、插件、语音、OCR、附件及 Flutter 模板。

execute_shell 仍检查命令非空，移除对整段文本中 format 和 rm -rf 的子串拒绝。工具授权仍由原权限流程处理，授予 Root 后真实删除命令也可执行。

## R8 优化范围

启用 AGP 8.13 的代码与资源联合裁剪，允许方法内联和删除不可达代码。保留名称以支持脚本调用。按入口保护页面构造器、Gson 数据、数据库、Tasker、JNI、QuickJS、公式宏和现有插件。额度插件还通过返回值反射调用 CodexUsageWindow 及 kotlin.Result。新增插件若通过字符串调用之前未使用的接口，须同步核对保留规则。

Android Build 摘要按 APK 内压缩字节列出 DEX、原生库、assets 和资源。检查报告中的 usage.txt 与 configuration.txt，确认删除项和依赖自带的保留规则。发布前需在 Release 上验证额度、记忆检索、页面跳转、终端、数学公式和插件调用。

## #523 安装后的修正

终端初始化保留 Android 的 BC 提供者，应用签名显式指定私有 PKCS12 提供者。R8 保留按名称加载的提供者实现。复查启动终端后模型目录、额度、聊天 HTTPS、SSH 及 APK 签名。Root exec 的两个输出线程使用 FutureTask 将管道中断交还命令调用方，需复查超时、正常输出和下一次命令。
