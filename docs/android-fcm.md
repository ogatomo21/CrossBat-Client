# Androidのプッシュ通知（FCM）

v0.1.2から、公式配布のAndroid APKはFirebase Cloud Messaging（FCM）による通知取得のきっかけを受け取ります。Googleへ送信される通知用データは固定の種別とイベントIDのみです。端末名、バッテリー残量、ユーザー情報はFCMの通知ペイロードに含めません。イベントの詳細は認証済みCrossBat APIから取得します。

## ビルド

通常のOSSビルドにはFirebase Messaging SDKもFirebase設定も入りません。従来のWorkManagerポーリングは継続し、FCMを利用できない場合も通知を取得できます。

```bash
cd android
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

FCMに対応した公式ビルドでは、同一パッケージ（`net.ogatomo.crossbat`）のFirebase Androidクライアント設定JSONを用意し、そのファイルパスを環境変数 `CROSSBAT_FIREBASE_CONFIG` に設定します。

```bash
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease -Pcrossbat.fcm=true
```

Google Firebase Messaging SDK 26.0.3を使用し、Firebase Analyticsは使用しません。サーバーのFCM送信に使うサービスアカウントの秘密鍵はクライアントに含めず、管理側のWorkers Secretで扱います。Firebaseの設定JSONもリポジトリへ追加しません。

公式リリースのGitHub Actionsは、OSS標準版でのテスト・ビルド後、`FIREBASE_ANDROID_CONFIG` から公開用Android構成をrunnerの一時ファイルに書き出し、公式版をビルドします。一時ファイルは終了時に削除し、既存の配布用署名でAPKを署名して証明書・パッケージ・バージョンを検証します。

FCMの登録は端末・セッションに紐付けられ、通知設定やログアウト等に応じて解除します。通知の取得は従来の認証・同意・重複排除に従います。サービス側のポリシーについては [プライバシーポリシー](https://crossbat.ogatomo.net/privacy) を参照してください。
