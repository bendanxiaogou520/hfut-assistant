# 贡献指南 / Contributing to HFUT Assistant

感谢关注 **工大助手（HFUT Assistant）**！欢迎提交 Issue 反馈问题、提出只读查询建议，或直接发起 Pull Request。

Thank you for your interest in **HFUT Assistant**! Bug reports, read-only feature ideas, and pull requests are always welcome.

---

## 核心原则 / Core Principles

1. **严格只读（Strictly Read-Only）**：不引入选课、退课、评教、充值、挂失等任何校内写操作。
2. **零隐私泄露（Zero Personal Data）**：提交代码、日志或截图前，请务必移除真实学号、姓名、密码、Cookie、Token 及个人本地绝对路径。
3. **轻量化与 Apple iOS HIG 风格**：尽量不引入重型第三方依赖，UI 遵循默认浅色（`#F2F2F7` + 纯白无框卡 + `#007AFF`）与手动深浅切换规范。

## 本地验证 / Local Verification

发起 PR 前，请确认以下检查通过（GitHub Actions CI 也会自动执行）：

```bash
# 使用 JDK 17 + Gradle 8.7+ 构建验证（无 keystore.properties 时自动回退 debug 签名）
gradle assembleRelease --no-daemon
```

## 提交规范 / Commit Style

建议使用清晰的 Conventional Commits 前缀：`feat:`、`fix:`、`docs:`、`ci:`、`chore:`。
