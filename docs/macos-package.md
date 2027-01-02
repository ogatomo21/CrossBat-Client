# macOS クライアントの配布

macOS 13 以降を対象に、Apple Silicon（arm64）と Intel（x86_64）向けのDMGを標準、ZIPを予備として別々に作成する。SwiftUIとOS標準フレームワークを利用するため、別途Swiftランタイムや巨大な自己完結型の実行環境を同梱しない方針。

## GitHub Actions

`.github/workflows/macOS-client.yml` は既存のAndroid・Windows・iOSのワークフローから独立している。

- 手動実行時は version だけを入力すれば試験用artifactを作成する（Releaseへの添付はしない）。release_tag のみを入力すると、先にGitへ発行したm付きタグの既存draft prereleaseを検証して配布用成果物を添付する。
- macOS専用mタグのprereleaseが対象。例えば v0.1.3m では数値版0.1.3を使い、署名済みGitタグのコミットを固定し、タイトルは CrossBat v0.1.3m の形式として、両アーキテクチャで `swift test` と `swift build -c release` を実行する。どちらかが失敗した場合、macOSの公開処理は実行しない。
- GitHub標準ランナーの `macos-15`（Apple Silicon）と `macos-15-intel`（Intel）を使用し、実行ファイルのアーキテクチャも検証する。
- ZIPの再展開後にコード署名・アーキテクチャ・CRCを確認する。両方の試験を通過した場合だけReleaseへの添付処理に進む。

プレリリースの添付ファイルは次の5点。既存の `SHA256SUMS` や `SHA256SUMS-ios` は変更しない。同名ファイルが存在する場合は上書きせず停止する。

| ファイル | 対象 |
| --- | --- |
| CrossBat-macOS-arm64.dmg | Apple Silicon（標準） |
| CrossBat-macOS-x86_64.dmg | Intel（標準） |
| CrossBat-macOS-arm64.zip | Apple Silicon（予備） |
| CrossBat-macOS-x86_64.zip | Intel（予備） |
| SHA256SUMS-macos | 上記4ファイルのSHA-256 |

## 署名と公証

現在の配布スクリプトは `codesign --sign -` によるアドホック署名のみを行う。Developer ID 署名、公証、Mac App Store 配布には対応していない。署名用の証明書やAppleアカウントの認証情報を登録する必要はないが、ダウンロード後のGatekeeperによる起動許可は保証できない。Gatekeeperの設定変更は行わない。

一般利用者が安心して利用できる配布方式にするには、Developer ID Application証明書を用いた署名とAppleの公証サービスによる確認が必要。アドホック署名でバージョンを更新した際のKeychainデータへのアクセス継続も未検証であり、初回利用と更新の両方を実機で検証する必要がある。

## 配布形式

標準は圧縮DMG（UDZO）。DMGにはCrossBat.appとApplicationsへのシンボリックリンクを配置します。再マウントしてリンク・アプリ署名・CPUアーキテクチャ・Info.plistを照合し、失敗時は公開を停止します。ZIPは展開による手動配置用の予備です。Mac App Storeは使用しません。アドホック署名・未公証のため、一般配布の起動可否は保証できません。

## ローカルでの試験

macOSでXcodeのコマンドラインツールとPython 3が利用できる状態にして、リポジトリのルートで実行する。

```sh
(cd macos && swift test)
bash macos/package.sh 0.1.3 "$(uname -m)" "$PWD/dist/macos-preview"
```

既存の出力先への上書きを防止するため、最後の引数はまだ存在しない絶対パスにする。実行ファイルのスクリプトは署名済み.appの生成、DMGとZIPの作成、DMG検証・読み取り専用マウント・Applications symlink・アプリ署名/アーキテクチャ/Info.plist一致、ZIPの再展開による検査を行う。

## 検証状況

2027年1月2日現在、Windows開発環境でワークフロー構文・シェル構文・plist・配布時のファイル名とチェックサム処理を確認した。合成ZIPを用いて、正しい構造の受理・誤った版番号および不正パス、正式PNGの欠落の拒否も確認した。非Darwin環境および不正な版番号ではパッケージ生成を停止することも確認した。新しいDMG配布手順でのmacOSランナー検証と実機の初回起動・更新・通知・バックグラウンド動作は未確認。macOS向けサーバーの登録・認証・通知契約の整合性と実機の動作を確認してから正式版の公開に進む。

参考:
- [GitHub-hosted runners reference](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
- [Apple: Notarizing macOS software before distribution](https://developer.apple.com/documentation/security/notarizing-macos-software-before-distribution/)

### 先行ビルド試験

Apple Silicon・Intelでネイティブコンパイル、各7件の単体テスト（計14件）、アドホック署名とZIPの再展開後の厳格署名検査に合格しました。これは先行試験であり、正式なDMG配布版の実機動作を保証するものではありません。現在の標準配布はApplicationsリンク付きDMG、ZIPは予備です。初回起動、Keychain更新、通知許可、サーバーとの認証・登録・送信、Developer ID署名・公証は未検証です。
