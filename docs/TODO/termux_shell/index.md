---
fork: https://github.com/microllate/Operit
---
# Termux 命令环境

从 Operit 切换用户后继承应用缓存路径会使 mktemp 和 Git 临时索引失败。给 execute_shell 增加显式 environment=termux。默认 Android 命令和隐藏终端保持独立。

```json
{"environment":"termux","workdir":"项目/operit-codex-session-fix","requires":"git,mktemp","command":"git status -sb"}
```

仅在已配置 Root 且 su 支持 -M、-g、-G 和数字用户时使用。读取当前 Android 用户安装的 com.termux 身份和网络组。使用 Termux Bash，默认目录为 HOME，workdir 可填相对 HOME 的路径或绝对路径。requires 是逗号或空格分隔的程序名，检查在用户脚本开始前完成。不要在命令中包含口令或令牌，命令会进入聊天记录。Git 使用已有的凭据配置，禁止交互式密码提示。此环境不读取或迁移其他应用的凭据，不安装程序。

验收时检查 id、pwd、HOME、TMPDIR、临时索引及 git ls-remote。核对缺少程序、不可写目录、含空格和引号的路径、带 here-document 的脚本、非零退出码和普通 Android Shell。无可用身份或环境时直接报错。
