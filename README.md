# Xpan-Mode-CN（汉化版）

基于 [minhdat5122010-dev/Xpan-Mode](https://github.com/minhdat5122010-dev/Xpan-Mode)（fork 至 [Bai-2008/Xpan-Mode](https://github.com/Bai-2008/Xpan-Mode)）的 Android 原生相机实验项目，界面为超广角画幅 X-Pan 取景、两套 UI 皮肤，并用 Camera2 读取镜头信息。

本仓库是**纯中文汉化分支**：界面文案只保留中文，包名加 `.cn` 后缀，使用本仓库生成的自有证书签名，可与上游版本同时安装。

## 与上游的差异

| 项目 | 上游 | 本仓库 |
| --- | --- | --- |
| 界面语言 | 越南语 | 仅中文（`app/src/main/res/values/strings.xml`） |
| 包名 | `com.xpanmode.camera` | `com.xpanmode.camera.cn` |
| 桌面名称 | Xpan-Mode | Xpan-Mode-CN |
| 签名 | CI debug 签名 | 自有 release 证书（v2 + v3，不入库） |
| 相册目录 | `DCIM/Xpan-Mode` | `DCIM/Xpan-Mode-CN`（避免与上游成片混在一起） |
| 应用图标 | 无 | 2.39:1 取景框自适应图标 |
| 镜头信息字段 | 越南语标签 + 英文常量 | 中文标签，硬件级别 / 能力改为「完整（FULL）」这类中文括注 |
| 代码注释 | 越南语 / 英语 | 中文 |

品牌字标 `H A S S E L B L A D`、`XPAN / MODE` 作为视觉标识保留英文；`JPEG`、`2.39:1`、`Camera2`、`X-PAN` 属于格式名与产品标记，没有对应的中文规范译法，保持原样。镜头信息里的 Camera2 常量一律写成「中文（常量）」括注形式，既全中文又方便对照系统文档。

## 功能

- 横屏取景、大快门按钮、X-Pan 2.39:1 画幅取景框。
- 左上角按钮切换两套皮肤：Classic 与 XPAN / Mode。
- 拍照后色彩处理：自然、经典、鲜艳、明亮。这些是本项目自定义的色彩曲线，不是 Hasselblad、Leica、ZEISS 的 LUT 或独占色彩算法。
- 从当前相机 HAL 公布的最大分辨率流拍 JPEG，`JPEG_QUALITY=100`。
- 读取相机 ID、逻辑相机下属物理相机 ID、焦距、光圈、传感器尺寸、对焦范围与部分公开 capability。
- 可在 Android 公布的相机之间切换；物理相机属于逻辑相机时，按 Camera2 API 把 physical ID 挂到输出流。
- 照片保存到 `DCIM/Xpan-Mode-CN`；开启裁切或非“自然”滤镜时，额外保存一张 `_ORIGINAL.jpg` 原图。

## 重要限制

Camera2 只能读取和使用 ROM、Camera HAL 与厂商向第三方应用公开的相机与元数据。部分机型只给第三方应用看逻辑相机，或限制 tele 相机开流，因此无法保证任意机型的所有长焦都能打开。

色彩配置目前只是对 JPEG 的后期处理，不是原生相机的计算摄影管线。本版没有 RAW/DNG、多帧 HDR、电子防抖、多帧降噪、手动 ISO/快门/白平衡，也不在渲染后写完整 EXIF。X-Pan 模式是拍后裁切，成片纵向像素比原图少，属于画幅裁切而不是全景拼接。

想保留传感器原始细节，请关闭裁切并选择“自然”。

## 目录结构

- `app/src/main/java/com/xpanmode/camera/cn/MainActivity.kt`：界面、预览、拍照与保存。
- `app/src/main/java/com/xpanmode/camera/cn/LensInfo.kt`：枚举相机、读取镜头信息。
- `app/src/main/res/values/strings.xml`：全部中文文案，改词只改这里。
- `app/build.gradle.kts`：Android / Kotlin 与签名配置。

## 构建

工具链：Android Gradle Plugin 8.7.3、Kotlin 2.0.21、JDK 17+、compileSdk 35、Gradle 8.9。

```bash
# local.properties 里写 sdk.dir；JDK 17 以上
./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

> 国内网络拉 `services.gradle.org` 可能超时，可把 `gradle/wrapper/gradle-wrapper.properties` 里的
> `distributionUrl` 临时换成 `https\://mirrors.cloud.tencent.com/gradle/gradle-8.9-bin.zip`（只影响本机，不影响 CI）。

签名材料放在项目根目录（两者都已 `.gitignore`，不会入库）：

```
keystore/xpan-mode-cn.jks
keystore.properties
```

`keystore.properties` 格式：

```properties
storeFile=keystore/xpan-mode-cn.jks
storePassword=********
keyAlias=xpan-mode-cn
keyPassword=********
```

没有 `keystore.properties` 时 Gradle 只出未签名包，方便别人 clone 后直接编译。

## 签名

- 证书主体：`CN=Xpan-Mode-CN, OU=Personal, O=XpanMode, C=CN`
- 算法：RSA 4096 / SHA384withRSA，有效期 25 年
- 签名方案：仅 v2 + v3（minSdk 28，Android 7 以下不需要）
- 该证书只属于本项目，与上游作者无关；换签名会导致已安装版本无法覆盖升级。

证书指纹（用于核对 APK 是否由本仓库签名）：

```
SHA-1:   CF:CE:B9:28:4A:B6:08:D4:21:CF:94:3C:78:5E:4C:CE:2C:2D:62:84
SHA-256: E4:E0:27:29:24:67:22:D2:2F:C6:5B:7A:E1:2B:E0:BD:03:92:33:D2:4D:54:B3:A1:7A:11:A1:17:05:B0:EC:42
```

核对命令：

```bash
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
apksigner verify -v --min-sdk-version 24 --max-sdk-version 27 app-release.apk  # 显示 v2 通过
apksigner verify -v app-release.apk                                            # 显示 v3 通过
```

apksigner 会按目标 SDK 只报"最高可用方案"：Android 9+ 走 v3，Android 7.0–7.1 走 v2，所以两条命令看到的方案不同不代表缺签。

## 更新日志

### 1.0.1

修的就是"只有界面框架、预览漆黑"这个真机问题：

- 相机打开与会话创建全部改到主线程，会话用 `SessionConfiguration` + 主线程 Executor 派发；不再在没有 Looper 的线程上用 `createCaptureSession(..., null)`（上游写法会直接抛异常，预览永远起不来）
- 预览按"填满画面"缩放，不再被屏幕拉伸；拍照方向按传感器方向与屏幕旋转自动计算
- 会话失败时逐级降级：物理相机流不可用 → 退回逻辑相机；分辨率过高 → 降到 12MP；最后才报错
- 相机错误直接显示在左下角镜头标签上，不再只有一闪而过的 Toast；4 秒内收不到预览帧会提示"预览没有画面"
- Android 9 及以下写相册改用传统路径 + 媒体扫描（`RELATIVE_PATH` 是 API 29 才有的列）
- 相机会话建立/失败、相机打开失败都会写 logcat，`adb logcat -s XpanMode` 可查

### 1.0.0

首个汉化版：全中文界面、包名 `com.xpanmode.camera.cn`、自有证书签名、X-Pan 裁切与四套色彩滤镜。

## 声明

本项目与 Hasselblad、Leica、ZEISS 无任何关联。名称中的 X-Pan、Hasselblad 等字样仅用于描述画幅与界面风格，相关商标归其各自权利人所有。
