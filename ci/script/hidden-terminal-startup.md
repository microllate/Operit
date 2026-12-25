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
