# OpenAI 合成连接探测服务（开发测试）
 
仅用于全合成固定文本探测，不是通用聊天代理，不接收任何患者资料、自由文本或图片。需自行部署，尚未进行真实接口或临床验证。
 
1. 使用 Python 3，在受控服务端通过秘密管理器注入 OPENAI_API_KEY、OPENAI_MODEL（从本人账户验证真实 ID）、SHD_PROBE_TOKEN（独立随机令牌，可用 python3 -c "import secrets; print(secrets.token_urlsafe(32))" 生成）。勿将真实值提交 Git、贴入聊天或打包进 APK。OpenAI Key 仅服务器持有。
2. 在服务器运行 `python3 server/openai_probe.py`。服务只绑定 127.0.0.1:8787，不要直接开放该端口。
3. 使用有有效证书的自有 HTTPS 网关，将 POST /openai/probe 反向代理到上述本机地址。必须设置访问限制、速率限制、请求体上限 64 字节、超时和预算控制，关闭请求体及 Authorization 日志。未经安全审查不得向公网开放；令牌泄露时撤销/轮换。服务端固定调用 https://api.openai.com/v1/responses (443)，不转发客户端 URL，不跟随重定向。
4. App 解锁 → AI 助手 → 管理候选模型 → OpenAI 连接测试，输入该 HTTPS 完整地址与独立探测令牌，确认合成测试。成功仅证明配置的模型完成一次文本响应；不证明其他模型能力。
5. 单元测试（不需要网络或凭据）：`python3 -m unittest discover -s server`。Android CI 按原有 workflow 执行；设备、真实 API 与网关安全验证另行进行。
 
无自动重试、无患者数据外发、无模型路由、无持久化探测凭据。遇到 429/503 按服务端 Retry-After/账户状态人工重试。已发出的请求即使 App 取消等待也可能完成并计费。此示例不是可直接公开部署的生产服务。
