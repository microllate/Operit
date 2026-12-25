---
fork: https://github.com/microllate/Operit
---
# Codex 模型和推理强度

设置、聊天和请求使用同一份账号模型目录。登录后从 ChatGPT 的 Codex models 接口获取可见模型、档位、默认值、摘要和加速支持。client_version 对应已核对的 CLI 0.170.0 协议。缓存仅保留能力字段，有效期五分钟，设置页可以手动刷新。退出账号清空目录。刷新使用独立 GET 请求，不上传聊天内容。

模型默认档使用目录的 default_reasoning_level。目录缺失或不声明推理参数时省略对应字段。旧版不支持的选项按模型默认处理。Fast 仅列出目录标记可用的加速选项。Ultra 显示普通请求的实际档位，不启动多代理。摘要按照 supports_reasoning_summary_parameter 和 default_reasoning_summary 发送。默认值 none 时省略摘要参数。

本地静态检查不代表已在手机登录态下完成目录请求验证。

模型与参数配置页取消顶部默认配置卡片。管理配置菜单保留原有配置 ID、切换和编辑入口。主配置是原来的 default，仍供没有单独绑定的功能使用。Codex 页面隐藏固定端点，直接显示模型和推理强度。联网搜索直接显示。账号与额度、工具与请求选项可分别展开。限速和并发控制位于工具与请求选项中。Codex 隐藏规则编辑、模型参数、自定义请求头和独立高级设置，不清除已有参数。Gemini 保留原有入口。
