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
2. タグは `vMAJOR.MINOR.PATCH` に必要に応じて対象OSの接尾辞を付けます。各桁の先頭ゼロは禁止、major/minorは255以下、patchは999以下、0.0.0は禁止です。
3. Releaseのタイトルは必ず CrossBat とタグを空白1つでつないだ表記にします（例：CrossBat v0.1.2、CrossBat v0.1.3m）。
4. Actions で指定したOSのビルドとチェックサム生成が成功し、対象のアセットが添付されたことを確認します。

| タグ例 | 対象 |
| --- | --- |
| `v0.1.7w` | Windowsのみ |
| `v0.1.6a` | Androidのみ |
| `v0.1.5i` | iOS/iPadOSのみ |
| `v0.1.8m` | macOSのみ |
| `v0.1.5` | Android・Windows・iOS/iPadOS・macOS |

接尾辞なしは複数OS更新を表し、必ずしも全OSが対象ではありません。新しい共通版は `scripts/release_scopes.json` で対象OSを明示します。数値版は全プラットフォーム共通の通番です。接尾辞は配布対象を指定するためだけに使い、別の版番号の系列にはなりません。例えば `v0.1.6i` を予約した時点で `v0.1.6`、`v0.1.6a`、`v0.1.6w`、`v0.1.6m` は新規リリースに使えません。公開済み・プレリリース・下書き・ReleaseがないGitタグのすべてを予約済みとし、次は予約済みの最大数値版より大きい番号を選びます。

タグを作成する前と、ドラフトの全資産を確認して公開する直前に `python scripts/release_tag.py v0.1.5i --channel ios --check-existing` を実行します（`GITHUB_REPOSITORY=ogatomo21/CrossBat-Client` を環境変数に設定、GitHub CLIで認証済みであること）。例の番号は実行時の最新予約に応じて変更し、対象OSに対応するチャネルを選びます。GHAもGitHubのタグとReleaseを全ページ参照して検証します。現在の最大番号の同一タグを再実行することはできますが、別のタグへの番号流用や過去番号の新規配布はできません。

共通通番の導入以前に作成した公開済みタグ・Release・アセットは変更しません。旧公開タグの既存アセット検証のみ例外として扱い、旧版の作り直しや新規公開には利用しません。ダウンロード一覧や更新確認では、引き続き各プラットフォームに対応する最新の公開済み配布物を選びます。


接尾辞は正式版の対象指定であり、プレリリースではありません。macOSのm付きタグでは別のプレリリースを利用し、v0.1.2の自動ビルド対象外です。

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
| CrossBat-macOS-arm64.dmg | macOS Apple Silicon（標準） |
| CrossBat-macOS-x86_64.dmg | macOS Intel（標準） |
| CrossBat-macOS-arm64.zip | macOS Apple Silicon（予備） |
| CrossBat-macOS-x86_64.zip | macOS Intel（予備） |
| SHA256SUMS-macos | 上記4ファイルの SHA-256 チェックサム |

Android の versionName と Windows の配布バージョンはタグの数値部分です（接尾辞を除外）。MSIXは末尾に .0 を追加します。Android の versionCode は major × 1,000,000 + minor × 1,000 + patch で求めます。正式版では前回値より大きいタグを選んでください。macOSの正式対応はサーバーの登録・認証・通知契約との整合性を確認したうえで公開してください。

## 配布確認

Android・Windows の同時リリースでは両方のビルドが成功した場合だけ添付します。対象OS単独の場合は対応アセットと共通 SHA256SUMS を添付します。iOS/iPadOS は独立した GHA で Cherri v3.0.1 + Shortcuty による3種類のビルド・署名・内容照合が成功した場合だけ添付します。今後のmacOSプレリリースは両アーキテクチャのネイティブビルドとテストが成功した場合だけ添付予定です。macOS はアドホック署名のみでDeveloper ID署名・公証は未対応です。各プラットフォームのチェックサムファイルは分離し、対象OSのファイルの存在とチェックサムを確認してください。手動 iOS ワークフローは artifact のみ作成します。配布ページは対象OSごとに完全な安定版を検出して更新します。

同名アセットの上書きは行いません。途中でアセット添付に失敗した場合は Release 上の状態を確認し、作成途中のアセットのみを管理者が整理してから再実行してください。Release そのものの削除や既存配布物の上書きは自動で行いません。

このCIには、サーバー側コードのデプロイや公式サイトの変更は含まれません。


## v0.1.2（プッシュ通知版）の例外

v0.1.2はAndroid・Windowsの正式版のみ。iOS/iPadOSはv0.1.1を維持し、macOSは別のプレリリースとします。Windowsは従来のJIT自己完結型MSI/ZIPのみ配布し、Microsoft Storeには公開しません。署名済みGitタグを作成し、先にドラフトReleaseを作成します。Release buildsを手動実行し、release_tagにv0.1.2を指定します。ドラフト内のAPK・MSI・ZIP・SHA256SUMSが完成し、SHA-256・APKの既存署名・内部バージョンを照合してから公開します。このタグは公開イベントによる重複ビルドを行いません。


## v0.1.3m（macOS試験版）

Release名は必ず CrossBat {tag} とします。例：CrossBat v0.1.3m。タグは署名付きで先にGitへpushし、GitHubでプレリリースのドラフトを作成します。macOS専用GHAを release_tag=v0.1.3m として手動実行し、Apple Silicon・Intel向けのDMG・ZIPとSHA256SUMS-macosをすべて検証してから公開します。一般の最新安定版には設定しません。Developer ID署名・公証は未対応です。詳細は [macOS配布手順](macos-package.md) を参照してください。


## CI の信頼境界

公式配布の手動起動は正規リポジトリの main ブランチに限定します。まず main の検証コードで、厳密なタグ形式、GitHub が検証済みと判定した署名付き annotated tag、main の祖先であるコミット、実際のコミット SHA の一致を確認します。各ビルドでも再検証してから、対象コミットだけを detached HEAD として取得します。プレビューは main の実行 SHA を検証します。配布物を添付する権限付きジョブはタグのソースコードをチェックアウト・実行せず、信頼済み main の検証処理と固定された資産検証・アップロードだけを行います。チェックアウトの資格情報保持やリリースビルドの共有キャッシュは利用せず、GitHub Actions の `cache-mode: none` で復元・保存を禁止します。署名の検証と main の祖先チェックに加え、main とリリースタグの変更権限を管理者に限定してください。既存の公開タグ・配布物は変更しません。


## v0.1.5（全4プラットフォーム共通版）

Windows は従来の標準 JIT 版 MSI と ZIP を配布し、Microsoft Store には公開しません。タグの署名・コミットを検証し、ソース版内の配布範囲マニフェストと main の記載が一致することを各 CI で確認します。ドラフトに Android APK、Windows MSI・ZIP と共通 SHA256SUMS、macOS の2種類のDMG・ZIP と SHA256SUMS-macos、iOS/iPadOS の3種類の署名済みショートカットと SHA256SUMS-ios の計13資産が揃ってから公開します。macOS はアドホック署名のみの試験版であり、公証・Developer ID署名は未実施です。

iOS/iPadOS の今回は手動署名を使用します。GHA の Build three iOS shortcuts を `release_tag=v0.1.5`、`unsigned_only=true` で実行すると正規化済みの署名前3ファイルと SHA256SUMS-unsigned-ios が検証用 artifact にのみ保存され、署名サービスの呼び出しや Release への添付は行いません。手動署名後には元の未署名データとの完全比較、GHA の正規化結果との処理内容照合、署名済みファイルのハッシュ確認を経て添付します。
