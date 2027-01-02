# 隐藏终端启动清理

终端子模块在收到就绪标记后才登记进程。补丁确保启动失败或取消时也能释放尚未登记的进程、读取协程和通道。

Android 构建、测试和 PR 工作流在初始化固定版本的 terminal 后应用同一份补丁。全新检出时在仓库根目录执行一次以下命令。

```sh
git submodule update --init --recursive terminal
git -C terminal apply ../ci/script/hidden-terminal-startup.patch
```

已应用时，父仓库状态会显示 terminal 内有本地修改。可通过以下命令确认补丁已存在。

```sh
git -C terminal apply --reverse --check ../ci/script/hidden-terminal-startup.patch
```

## 父进程退出联动

隐藏终端通过 exec 替换登录 Bash。PRoot 退出时，Linux 通过父进程死亡信号结束常驻 Bash。命令启动时 fork 会清除这个信号，所以每个 setsid 命令也单独设置一次。两个阶段都会核对父 PID，避免在信号生效前父进程已经退出。只有常驻 Bash 确认父 PID 后才发出隐藏终端专用就绪标记。

需要 Ubuntu 中的 util-linux 提供支持 --pdeathsig 的 /usr/bin/setpriv。该机制无需轮询，仅覆盖上述两层直接父子关系，不保证清理用户脚本自行派生的独立后台服务。可见终端和 Termux 命令环境不变。
