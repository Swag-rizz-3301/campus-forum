# 校园论坛（Campus Forum）

一个不成熟、实验性的原生 Android 校园论坛纪念项目。它不是正式上线的校园服务，也没有接入云后端；主要用于本地模拟、界面练习和功能原型验证。

## 项目状态

- 原生 Java View 实现，无 WebView。
- 数据保存在手机本地 SQLite 中。
- 同一台手机可以切换多个本地账号，模拟帖子、评论、关注和私信互动。
- 不同手机之间不能互通；没有服务器、云数据库或实时同步。
- 语音/视频通话、实时位置共享等界面为本地演示，不能真正呼叫或共享位置。
- 许多动画、键盘、手势和细节仍可能有问题，保留这些不完美，作为迭代过程的纪念。

## 功能概览

- 首页、四类校园板块、帖子页、消息页和我的页
- 发帖、照片/视频、标签、地点、可见范围、编辑与删除
- 评论、楼中回复、置顶、点赞、收藏、转发和举报
- 关注体系、个人主页、搜索用户/帖子
- 本地私信、群聊代码进群、长按菜单、多选转发、生成长图
- 审核台、申诉、举报处理和用户管理演示
- 本地模拟开发者模式：输入 `LOCAL-DEMO` 后，可在本地调整帖子计数并生成模拟评论；该功能只影响本机数据，不应作为真实互动或正式运营功能使用

## 构建

需要 JDK 17 和 Android SDK（platform android-34、build-tools 34 或兼容版本）。

```bash
export ANDROID_HOME=/path/to/android-sdk
# 或 export ANDROID_SDK_ROOT=/path/to/android-sdk
./build.sh
```

构建产物输出到 `build/campus-forum-debug.apk`。脚本默认生成本地 debug 签名包，仅用于安装测试。

如需使用自己的发布签名，可通过环境变量传入 keystore 路径和密码；不要把 keystore 或密码提交到仓库：

```bash
KEYSTORE_PATH=/path/to/your.keystore \
KEYSTORE_PASSWORD='...' \
KEY_ALIAS='...' \
KEY_PASSWORD='...' \
./build.sh
```

此时产物输出到 `build/campus-forum-signed.apk`。

## 隐私说明

- 仓库不包含签名密钥、签名密码、本地数据库、真实聊天/帖子数据、照片或视频。
- 示例用户、示例帖子和示例评论均为虚构的本地演示数据。
- 模拟头像功能可能从公开图片服务加载图片并缓存到本机；正式使用前应核对图片来源的许可与隐私要求。
- 如果以后接入云后端，必须重新设计账号、权限、内容审核、数据保留和隐私政策，不能直接把本地模拟逻辑当作正式服务。

## 开发记录

脱敏后的迭代记录见 [docs/DEVELOPMENT_LOG.md](docs/DEVELOPMENT_LOG.md)。

## 开发者

Swag-rizz-3301

## 许可证

Copyright (C) 2026 campus-forum contributors

本项目采用 GNU General Public License v3.0 or later（GPL-3.0-or-later）发布，详见 [LICENSE](LICENSE)。
