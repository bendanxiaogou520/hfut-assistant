<div align="center">

<img src="./assets/logo.svg" alt="工大助手 Logo" width="96" height="96" />

# 工大助手（HFUT Assistant）

**面向合肥工业大学（HFUT）学生的轻量只读校园助手 Android 应用**

Apple iOS HIG 极简风格 · R8 瘦身约 552 KB · 纯本地直连零中转

<p>
  <strong>简体中文</strong> · <a href="./README.en.md">English</a>
</p>

<p>
  <a href="https://github.com/bendanxiaogou520/hfut-assistant/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bendanxiaogou520/hfut-assistant/ci.yml?branch=main&style=flat-square&label=CI" alt="CI" /></a>
  <a href="https://github.com/bendanxiaogou520/hfut-assistant/releases/latest"><img src="https://img.shields.io/github/v/release/bendanxiaogou520/hfut-assistant?style=flat-square&color=007AFF&label=Release" alt="Release" /></a>
  <a href="./LICENSE"><img src="https://img.shields.io/github/license/bendanxiaogou520/hfut-assistant?style=flat-square&color=34C759" alt="License" /></a>
  <img src="https://img.shields.io/badge/APK-~552%20KB-5856D6?style=flat-square" alt="APK Size" />
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
</p>

</div>

---

## 核心功能

| 模块 | 主要特性 |
| :--- | :--- |
| **课程表 & 小组件 & 日历** | 自动定位当前学期与周次，左右滑切周，长按空白格/课程自由增删自定义日程；内置 **4×2「今日课表」桌面小组件**、一键同步至手机系统日历（自动去重与课前提醒）以及只读 `HubContentProvider` 本地接口 |
| **真·实时空教室** | 对接教务移动端（`jwglapp.hfut.edu.cn`）真实占用接口，自动复用教务会话免手填密码；支持翡翠湖 / 屯溪路 / 宣城三校区未来 7 天与节次筛选、「仅看空闲 / 全部教室」切换及全天占用明细 |
| **成绩 & GPA 模拟器 & 考试** | 自动计算加权 GPA 与已获学分，支持按学期筛选与成绩构成详情；内置 **GPA 模拟计算器** 实时预览增减/微调课程后的加权 GPA；考前倒计时区分待考与已结束科目 |
| **校园卡 & 寝室电费** | 支持新版安全键盘登录、浅色白钛金 / 深色黑钛金实体校园卡展示、流水搜索与月度消费柱状图；Apple Health 风格消费洞察；支持合肥校区寝室电费查询、趋势记录与预计可用天数预警（≤ 20 偏低 / ≤ 10 告急） |
| **个人档案 & 本机密码本** | 集中查看学籍院系信息与备忘 CAS / 校园卡 / 校园网 / 教务账号（默认掩码隐藏、点击复制，全部仅存本机） |
| **主题 & 双轨更新** | 默认浅色 Apple iOS HIG 风格，支持手动切换浅色 / 深色模式（不强制跟随系统）；支持网页秒级热更新与签名 APK 双轨更新 |

---

## 极简架构

```mermaid
flowchart LR
  UI["web/index.html<br/>单文件 Apple HIG 前端"] <--> Bridge["MainActivity.java<br/>零第三方网络库 WebView 壳"]
  Bridge --> Local["SharedPreferences<br/>纯本机缓存与密码本"]
  Bridge --> Widget["TodayScheduleWidget<br/>4x2 桌面小组件 & 系统日历"]
  Bridge -. "仅本机 HTTPS 直连（严格只读）" .-> Campus["HFUT 官方服务<br/>教务 / 移动端 / CAS / 门户 / 慧新易校"]
```

---

## 隐私与安全声明

- **严格只读**：不包含选课、退课、评教、充值、挂失等任何校内写操作。
- **纯本地直连**：所有请求直接由用户手机向学校教务（`jxglstu.hfut.edu.cn` / `jwglapp.hfut.edu.cn`）、统一认证（`cas.hfut.edu.cn`）、信息门户（`one.hfut.edu.cn`）与慧新易校发起；账号密码与缓存仅保存在本地 `SharedPreferences`，不经过任何第三方中转服务器。

---

## 下载安装

前往本仓库右侧 **[Releases](https://github.com/bendanxiaogou520/hfut-assistant/releases)** 页面下载最新签名 `.apk` 安装包（最低支持 Android 8.0 / API 26）。

---

## 本地构建

本工程采用轻量化单 WebView 壳（`MainActivity.java` 零第三方网络库依赖）+ 单文件前端（`web/index.html`），需 JDK 17 与 Gradle 8.7+：

```bash
# 克隆仓库
git clone https://github.com/bendanxiaogou520/hfut-assistant.git
cd hfut-assistant

# 配置 Android SDK 后直接打包 Release（无 release 私钥时自动回退 debug 签名）
gradle assembleRelease --no-daemon
```

编译产物位于 `app/build/outputs/apk/release/app-release.apk`。更多协作规范请参阅 [CONTRIBUTING.md](./CONTRIBUTING.md)。

---

## 开源致谢与协议

- 本项目在开发过程中参考了同校开源项目 **[聚在工大 (Chiu-xaH/HFUT-Schedule)](https://github.com/Chiu-xaH/HFUT-Schedule)** 公开的 `HfutApi.md` 接口文档及部分教务、校园卡、信息门户的只读接口设计，谨向原作者表示诚挚感谢！
- 本项目遵循 **[Apache License 2.0](./LICENSE)** 开源，仅作学习交流与校园只读查询使用，完全免费、非商用。
