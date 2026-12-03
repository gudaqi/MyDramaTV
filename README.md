# MyDramaTV（家庭自用短剧 + 电视直播/影视客户端）

基于 [`margbug01/MyDouyin`](https://github.com/margbug01/MyDouyin) 的纯 Go 协议与流媒体解密能力抽取改造，专为个人家庭自用打造。

## 目录结构

```text
MyDramaTV/
├── core/        # 共享 Go 核心引擎（红果短剧协议 + CENC 流式解密 + 电视直播/影视点播 + m3u8 广告过滤）
├── android/     # 安卓手机版（Kotlin + Jetpack Compose + Media3 ExoPlayer，复刻 MyDouyin 瓷白/黑洞双主题）
├── tv/          # 电视 TV 版（预留目录，后续直接复用 core/ 开发遥控器大屏版）
└── .github/     # GitHub Actions 免费云端自动打包配置
```

## 安卓版已实现功能
1. **红果短剧**：免登录免费看红果短剧与漫剧、支持发现推荐 / 热播榜单 / 搜索、3:4 竖版海报书架、分组选集、原生硬件解码自动连播、倍速切换、横竖屏全屏。
2. **电视直播**：支持导入纯文本 M3U / TXT 直播源（安全无脚本），支持频道分组切台、线路故障自动切换备用源、横屏全屏；设置页内置多个开源社区每日更新的央视/卫视公开源，一键选用。
3. **影视点播**：支持全站聚合搜片、多站点切换、多线路选集，并通过本地代理自动过滤 m3u8 插播广告；可在设置页导入纯 HTTP TVBox 订阅（自动跳过不安全的 T3 爬虫脚本）。
4. **视觉风格**：复刻 MyDouyin 电脑版顶栏品牌切换胶囊，支持「极净瓷白浅色」与「纯黑黑洞深色」双主题一键切换。

---

## 如何免费、私密地云端打包出 APK（零电脑环境折腾）

1. 登录你的 GitHub 账号，点击右上角 `+` → **New repository**。
2. 仓库名填 `MyDramaTV`，**可见性务必选择 `Private`（私有）**，点击 Create repository。
3. 将本文件夹（`D:\Desktop\gdq\MyDramaTV`）里的所有文件推送到你刚建好的私有仓库：
   ```bash
   cd D:\Desktop\gdq\MyDramaTV
   git init
   git add .
   git commit -m "init MyDramaTV android"
   git branch -M main
   git remote add origin https://github.com/<你的GitHub用户名>/MyDramaTV.git
   git push -u origin main
   ```
4. 打开仓库顶部的 **Actions** 标签页，等待约 4～6 分钟看到绿勾后，点进该次运行记录，在底部 **Artifacts** 里下载 `MyDramaTV-Android-APK`。
5. 解压得到 `app-debug.apk`，传到你的安卓手机上点击安装即可使用！

## 首次打开手机 App 怎么配电视直播？
1. 打开 App 后点击右上角 **齿轮（设置）** 图标。
2. 在 **「电视直播源（M3U / TXT）」** 卡片里，直接点下方任意一个开源公开源按钮（或者粘贴你自己的家庭 IPTV 直播源链接）。
3. 返回主界面，点击顶部胶囊切换到 **「电视直播」**，即可直接看央视、卫视和地方台！
