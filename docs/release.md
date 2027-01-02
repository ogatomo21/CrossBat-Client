# リリース手順

## GitHub の設定

正式版の Release が公開された時、`release.yml`（Android・Windows）、`ios-shortcuts.yml`（iOS/iPadOS）が実行されます。プレリリースは対象外です。GitHub のリポジトリ設定で Actions を有効にしてください。公開後にアセットを追加する構成なので、公開済み Release の編集を禁止する Immutable releases が有効な場合は、この方式での配布はできません。Immutable releases を使う場合は、ドラフトまたはタグ作成時にビルドし、全アセットを添付してから公開する構成に変更してください。

### Android の署名

GitHub のリポジトリ設定 `Settings > Secrets and variables > Actions` で、公式 Android APK の署名に使用している**既存の鍵**に対応する以下の Repository secrets を登録してください。

| Secret | 内容 |
| --- | --- |
| `KEYSTORE_BASE64` | 既存の署名キーストアを Base64 化した内容 |
| `KEY_ALIAS` | 既存の鍵エイリアス |
| `KEYSTORE_PASSWORD` | キーストアのパスワード |
| `KEY_PASSWORD` | 鍵エントリのパスワード |

Secret 名と Base64 化したキーストアの利用方法は [KaraPlay の Release workflow](https://github.com/ogatomo21/KaraPlay/blob/master/.github/workflows/release.yaml) と共通です。ただし、KaraPlay の署名鍵を流用するものではありません。CrossBat の既存署名鍵をこのリポジトリに登録してください。

既存の公式 APK の公開署名証明書の SHA-256:

```text
1E5352C1310FC30E4C699EE279BDAB3DDCBA765E20CE14B0FE76B663C3AA37E7
```

署名処理後に `apksigner verify` でこの証明書との一致を必須とします。未設定、署名不一致、署名検証失敗の場合はビルド済み APK の公開を止めます。署名鍵とパスワードは GitHub Secrets のみに登録し、リポジトリ、README、コミット、Actions のログへ書き込まないでください。公開証明書の指紋は秘密情報ではありません。

KaraPlay は Gradle の署名設定で APK を生成しますが、CrossBat は秘密情報を一時ファイルにだけ展開し、ビルド後に apksigner で署名・検証します。JDK は CrossBat のビルド確認済みの 23 を使用します。Android ジョブは、必要な SDK platform 37.1 と Build-tools 36.0.0 を搭載する GitHub ホストの Ubuntu 24.04 に固定します。SDK ファイルを事前検査し、不足時のみランナーの sdkmanager から取得します。ABI 分割 APK ではなく、単一の APK を配布します。

Windows の MSI / ZIP は Authenticode 署名を行っていません。ソースに含まれる公開更新検証鍵 `installer/update.pub` は Authenticode 証明書とは別です。更新マニフェスト生成・署名はこのワークフローの対象外です。

## 新しい正式版を公開する

1. 変更をレビューし、ソースを対象タグにまとめます。
2. `v1.2.3` または `1.2.3` 形式でタグを作成します。各桁に余分な先頭の 0 は付けません。MSI の制限に合わせ、major と minor は 255 以下、Android の versionCode 用に patch は 999 以下、全体として 0.0.0 は不可です。
3. そのタグで正式版 Release を公開します。
4. Actions の `Release builds`、`Build three iOS shortcuts` が成功し、以下の8ファイルが Release に添付されたことを確認します。

| ファイル | 用途 |
| --- | --- |
| CrossBat-Android.apk | 既存の公式 Android 署名鍵で署名・検証済みの APK |
| CrossBat-Windows-x64.msi | Windows x64 MSI（Authenticode 未署名） |
| CrossBat-Windows-x64.zip | Windows x64 ポータブル版 |
| SHA256SUMS | 上記3ファイルの SHA-256 チェックサム |
| CrossBat.shortcut | iOS/iPadOS 通常版 |
| CrossBat-Charging.shortcut | 充電開始 |
| CrossBat-Discharging.shortcut | 充電終了 |
| SHA256SUMS-ios | 上記3種類のショートカットの SHA-256 チェックサム |

Android の versionName および Windows の配布バージョンはタグと同じ値です。Android の versionCode は major × 1,000,000 + minor × 1,000 + patch で求めます。正式版では前回値より大きいタグを選んでください。

## 配布確認

Android・Windows の添付は両方のビルドに成功した場合だけ行います。iOS/iPadOS は独立した GHA で Cherri v3.0.1 + Shortcuty による3種類のビルド・署名・内容照合が成功した場合だけ添付します。各プラットフォームのチェックサムファイルは分離し、8ファイルすべての存在とチェックサムを確認してください。手動 iOS ワークフローは artifact のみ作成します。配布ページは有効な安定版の配布ファイルを検出して更新します。

同名アセットの上書きは行いません。途中でアセット添付に失敗した場合は Release 上の状態を確認し、作成途中のアセットのみを管理者が整理してから再実行してください。Release そのものの削除や既存配布物の上書きは自動で行いません。

このCIには、サーバー側コードのデプロイや公式サイトの変更は含まれません。

