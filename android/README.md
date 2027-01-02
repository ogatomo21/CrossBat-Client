# CrossBat for Android

CrossBat は、Android 端末のバッテリー残量や充電状況を CrossBat サービスで確認するためのクライアントアプリです。このページでは Android 版のクライアントについて説明します。サーバーや Web アプリは含まれていません。

公式サービス: [crossbat.ogatomo.net](https://crossbat.ogatomo.net/)

## 主な機能

- バッテリー残量・充電状態・充電方式・温度の確認と同期
- Wi-Fi・モバイルネットワークの電波強度の同期（Android API で取得できる範囲）
- Google アカウントによるログイン
- WorkManager を利用したバックグラウンド同期（15分周期を要求。実行時刻は OS の制御に依存します）
- 公式 GitHub Releases からの更新確認・署名検証付きアップデート（[使い方](../docs/android-update.md)）
- Android Keystore を使用したセッション情報・送信待ちデータの暗号化
- Material 3 を採用した UI
- Shizuku を使った詳細な電池統計の取得（対応プラン・権限が必要）

## 動作環境

- Android 9（API 28）以降
- インターネット接続
- Google ログインを利用できる環境
- 詳細統計機能を使う場合のみ Shizuku の起動と利用許可が必要

## 開発・ビルド

JDK 17 互換の環境（使用する Gradle / Android Gradle Plugin が対応する JDK）、Android SDK（API 37.1）、Git を用意してください。Android Studio からプロジェクトを開くこともできます。

リポジトリの android/ ディレクトリから以下を実行します。

Windows (PowerShell):

```powershell
.\gradlew.bat :app:assembleRelease
.\gradlew.bat :app:testDebugUnitTest :app:lintRelease
```

macOS / Linux:

```sh
chmod +x gradlew
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest :app:lintRelease
```

初回ビルドでは Gradle Wrapper と依存ライブラリのダウンロードが行われます。Android SDK の場所は Android Studio に設定するか、環境変数などで指定してください。

ビルド成果物は `app/build/outputs/apk/release/` に生成されます。リリース APK は未署名です。配布・インストールには適切な署名が必要です。公式配布用署名鍵は公開していません。独自署名でビルドした場合、Google ログインには OAuth クライアントの署名証明書登録などの設定が別途必要になる場合があります。

## プライバシー

通常の同期ではバッテリー・充電状況などを公式サービスへ送信します。詳細統計の取得は Shizuku の利用許可を必要とします。詳しくは公式サービスのプライバシーポリシーを参照してください。

## ライセンス

CrossBat Android クライアントは [MIT License](LICENSE) の下で公開します。

- IBM Plex フォント: SIL Open Font License 1.1（[ライセンス全文](app/src/main/assets/IBM-Plex-OFL.txt)）
- AndroidX、Kotlin、その他の依存ライブラリには、それぞれのライセンスが適用されます。

MIT License は公式サービスのサーバーコードや第三者の著作物に適用されるものではありません。
