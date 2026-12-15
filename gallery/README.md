# Shaft VR · Quest 3 观画指南

此分支基于 [CeuiLiSA/Pixiv-Shaft 的 classic 版本 4.9.14](https://github.com/CeuiLiSA/Pixiv-Shaft/tree/1f9d92bb1c870b373bdb25cb521b027d64c7ab44) 改造。不是 Meta 或 pixiv 的官方产品。

## 从哪里进入

- **Shaft VR 完整版**：打开静态作品，在详情页右上角「更多」选「VR 画廊 · AI 立体」。平板布局使用同一入口。全屏看图时也可点 AI 菜单进入，保留当前页；本地快照请从其大图 AI 菜单进入。
- **已登录看本地图片**：关于页面 →「VR 画廊 · 离线体验」。测试版不自动查找上游 APK；「Shaft VR 发布页」只打开本分支仓库的 GitHub Releases 页面，页面可能暂时没有正式版本。
- **未登录**：登录页右上角「更多」→「VR 画廊 · 离线体验」，或使用下面的独立版。这里不授予任何 Pixiv 账户、登录或受限内容权限。
- **Shaft VR · Gallery 独立版**：与完整应用共用同一组画廊源码，启动即有三张程序绘制的风景。只看样片及系统选择器中选取的照片，不含 Pixiv 客户端，没有网络、相机、存储或追踪权限。两个包可以并存。

在已允许开发者侧载并已授权调试的 Quest 3 上，使用系统的 APK 安装方式或 `adb install -r 路径/文件.apk`。测试包的签名不同于上游，且完整测试版与独立版包名不同。不同机器或 CI 批次的调试密钥可能不同；出现签名冲突不要直接卸载有数据的应用。

## 建议先这样试

1. 先看样片「晚风来信 · 灯塔」。切换「原图」和「AI 立体」，分别点画面中的灯塔和树，让被点物体贴近屏幕平面。景深按钮循环 1、2、3 档，若有重影先用 1 档。
2. 把面板拉宽。打开「选项 → 三联展台」，在作品中间页可直接点击两侧相邻页。选「向左翻页」可改成日漫顺序。左右预览只来自当前作品或主动选择的本地相册，不会串入推荐图；标记敏感的作品不预取相邻预览。长作品每次最多载入当前页附近 121 页，其他页可从原作切入。
3. 长按拖动可临时放大。点「鉴赏镜」依次切换 2×、4×、关闭；放大的是已解码原图，不是 AI 渲染低分辨率图。双击或点「净屏」隐藏界面，轻点空白处退出。
4. 现成左右眼立体照片才用 **SBS**。根据片源选全幅或半幅，必要时交换左右眼。请勿把普通单图强行拆成两眼。如果是漫画文字、细发、玻璃或非常长的图，优先保留原图。
5. 若系统把手柄事件送给 Android 窗口，L1/R1 或 Page Up/Down 翻页、X 切 AI/平面、Y 净屏、B 返回。界面提供等效点击入口，不依赖特定控制器映射。

## 立体显示的边界

这是一块可调整尺寸的 **Android 画廊面板**，不是 OpenXR 房间，不会读取头部位置、眼动或透视摄像头。支持 [Meta VR OS SDK 207 以上的双目 Surface](https://developers.meta.com/vr/documentation/android-apps/stereo-surface-composition/) 时，程序请求两个眼睛分别看不同画面。系统 SDK 版本与 Android API 级别并不相同；不能仅凭设备型号断定可用。合成接口或缓冲区不符合要求时只显示普通单图：AI 模式左右拖动看单目视差，SBS 可单独看一只眼。系统/模拟器截图不证明头显已分别送达左右眼。若眼睛不适，请立即切回「原图」或暂停。

单图效果是**相对深度估计和视差重投影**，不是真实双摄、不是还原完整三维物体，也不是 Facebook 的私有算法。随包模型在设备 CPU 运行，保留比例、长边上限 518、14 对齐；预览投影最多约 170 万像素，双眼最大总视差限制为画面宽度约 1.6%。遮挡区以较远一侧补画，文字和复杂轮廓仍可能出错。加载或估深失败会显示原图或可重试提示。普通单图不会送去云端估深；完整版浏览 Pixiv、系统文件选择器读取云盘文件仍可能联网。

## 构建与检查

JDK 17，Linux，Android SDK Platform 36、Build Tools 36.0.0。完整上游应用还需要 Gradle、Android NDK 和 CMake 3.22.1。以下在仓库根目录运行：

```bash
# 完整版，独立应用 ID io.xenon.shaftvr.debug，不需要原作者的 Firebase 文件或密钥。
bash gradlew --max-workers=3 :app:assembleGithubDebug
# 已有模型时可附加 -PSHAFT_VR_MODEL=/absolute/path/model_q4.onnx

# 独立版，io.xenon.shaftvr.gallery。APK 在 gallery/build 目录。
bash gallery/tools/build-preview.sh

# 在桌面 CPU 上用相同 Java 算法验证估深和双目像素，并输出 depth-*.png / stereo-*.png。
bash gallery/tools/test-core.sh

# 已经启动一次性、英文、横屏的 x86_64 模拟器后：
VR_ABI=x86_64 bash gallery/tools/build-preview.sh
ANDROID_SERIAL=emulator-5554 python3 gallery/tools/smoke.py gallery/build/Shaft-VR-Gallery-x86_64.apk
```

APK 编译、桌面算法测试、Android 模拟器交互检查和 Quest 3 真机验收是四件不同的事。最后一项应在头显测试：初次进入和旋转、相同项目在左右眼的相对位移、前后景是否反向、焦点、净屏与返回、换图打断估深、4× 细节、长时间发热及内存、图库导入和控制器输入。不要用动作脚本替代真机验收。

### 模型选择与回退

独立版 0.1.1 和此分支采用 Q4 权重。0.1.0 的 uint8 文件在一台 AMD EPYC 测试机上能估深，但在另一台 Xeon 测试机上给出常数；切换 ONNX Runtime 图优化级别没有解决。用相同的三张样片和完整断言对比后，Q4 和 FP32 均通过两台机器上的测试。选择 Q4 可减少约 72 MB 的模型体积。这只说明两个桌面 CPU 上的结果，不代表 Quest 实测。若估深图为常数或动态范围过小，应用会保留原图并说明没有可用景深。

## 依赖与许可

- 应用与新增画廊源码适用仓库中的 [GPL v2](../LICENSE)。本目录是修改版本，包含专用控制栏、解码、估深、双目合成、三幅原创测试画及测试程序。
- [Depth Anything V2 Small](https://github.com/DepthAnything/Depth-Anything-V2)，独立数据文件，Apache 2.0。[ONNX 社区固定版本](https://huggingface.co/onnx-community/depth-anything-v2-small/tree/f7421df0cc30f121782ab050d42f0a423291dcde/onnx) 的 `model_q4.onnx`，27,404,416 字节；SHA-256 `5d55b02762e1907589158af3e366bd61ddf648155852a07bbf5e3a074639fcf8`。构建时校验，首次运行在应用私有代码缓存中校验再加载。
- [Microsoft ONNX Runtime 1.24.3](https://github.com/microsoft/onnxruntime/tree/v1.24.3)：统一替换原 OCR 精简版，避免重复类和本机库；许可证在 [assets/licenses](assets/licenses)。
- [Meta VR OS 207 Java SDK](https://developers.meta.com/vr/documentation/android-apps/metavr-os-jsdk-integration-guide/) 仅用于编译 Android 系统接口，不将 stub 库打包进应用。另见 [Meta 的系统版本说明](https://developers.meta.com/vr/documentation/android-apps/metavr-os-sdk-versioning/)。
