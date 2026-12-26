# Universal Translator Interface

Two-way live speech translation, on the phone: open the app and it is already
listening; each utterance is transcribed on-device, translated into the other
language, shown in big text for face-to-face conversation, read aloud, and —
optionally, switched on in settings — mirrored to Even Realities G1 glasses.
Chinese is shown with pinyin over each character, so a reader who cannot read
Mandarin can still follow it and learn the sounds.

- [`android/`](android/README.md) — the Android app (`applicationId`
  `com.universaltranslator.app`; sherpa-onnx speech models, ML Kit translation,
  G1 glasses).
- `web/`, `linux/` and `docs/` are the upstream VoicePad sources this fork was
  made from; they are not part of Universal and have not been changed.

## 下载与安装 / Download & Install (Universal zh-en)

### 中文

- **下载**: 打开 GitHub 最新版本页 <https://github.com/skomae/universal-translator-interface/releases/latest>,下载 `UniversalTranslator-<version>-zh-en.apk`(中英专用版)。文件约 1 GB,内置离线中英互译模型,安装后无需联网即可使用;建议在 Wi-Fi 下下载。
- **国内镜像**(GitHub 慢或打不开时): 固定链接 <https://universal.fr1.x0t.cc/latest-zh-en.apk>,始终是最新的 zh-en 版本;镜像站 <https://universal.fr1.x0t.cc/>。
- **安装**: 1) 在手机上打开下载好的 APK(在文件管理器或浏览器下载列表里点它);2) 如系统提示,允许来自该来源的应用(未知来源);3) 点「安装」;4) 桌面上会出现「Universal zh-en」。
- **说明**: 它是独立应用(包名 `com.universaltranslator.app.zhen`),与完整版 Universal Translator 并存,安装它不会替换或卸载任何已有应用。

### English

- **Download**: from <https://github.com/skomae/universal-translator-interface/releases/latest>, get `UniversalTranslator-<version>-zh-en.apk` (~1 GB). It bundles the offline Chinese<->English models and works without internet after install; Wi-Fi recommended.
- **Install**: open the APK on the phone, allow installs from that source (unknown sources) if asked, tap Install. It appears as "Universal zh-en" — a separate app (`com.universaltranslator.app.zhen`) that installs beside the full Universal Translator app; both coexist and nothing is replaced or uninstalled.
- **China mirror** (if GitHub is slow or unreachable): <https://universal.fr1.x0t.cc/latest-zh-en.apk> — always the newest zh-en build; mirror site <https://universal.fr1.x0t.cc/>.

如果这个项目帮到了你,欢迎在 Ko-fi 请作者喝一杯咖啡 / If this app helps you, support the author on Ko-fi: <https://ko-fi.com/stephenk25155>

- [`MANIFESTO.md`](MANIFESTO.md) — the upstream product's commitments.
