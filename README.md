# CrossBat Client

CrossBat は、複数の端末のバッテリー残量・充電状況などをまとめて確認できるサービスです。このリポジトリでは Android・Windows・iOS/iPadOS・macOS のクライアントを公開しています。

公式サービス: [crossbat.ogatomo.net](https://crossbat.ogatomo.net/)

## クライアント

| クライアント | 対応環境 | ソース・ビルド手順 |
| --- | --- | --- |
| Android | Android 9 以降 | [Android README](android/README.md) |
| Windows | Windows 10 2004 以降 / Windows 11（x64） | [Windows README](windows/README.md) |
| iOS / iPadOS | ショートカット App（iOS 15.8.8 で追加確認） | [iOS README](ios/README.md) |
| macOS（試験版） | macOS 13以降 / Apple Silicon・Intel | [macOS README](macos/README.md) |

配布ファイルは [GitHub Releases](https://github.com/ogatomo21/CrossBat-Client/releases) を参照してください。Windows 版には MSI インストーラーとポータブル ZIP、iOS/iPadOS 版には3種類の署名済みショートカットがあります。macOS試験版はDMG（標準）とZIP（予備）で、アドホック署名・未公証です。

## リポジトリ構成

```text
android/       Android クライアント
windows/       Windows クライアント
ios/           Cherri 製ショートカット3種
macos/         SwiftUI macOS クライアント
installer/     Windows インストーラーと配布ファイルの作成
test/windows/  Windows の単体テスト
design/        アイコンの原画像
docs/          開発・配布の資料
.github/       GitHub Actions
```

Web アプリ、サーバーコード、公式配布用署名鍵はこのリポジトリには含まれません。

## リリース

GitHub Actionsがタグに対応したクライアントをビルドし、テストと署名検証を行ったうえで配布ファイルを添付します。公開前ドラフトへの添付を優先し、完成済みのReleaseは上書きしません。設定方法や署名に関する注意事項は [リリース手順](docs/release.md) を参照してください。

## ライセンス

CrossBat のクライアント独自コードは [MIT License](LICENSE) で公開します。フォントや依存ライブラリにはそれぞれのライセンスが適用されます。

- Android: [IBM Plex OFL](android/app/src/main/assets/IBM-Plex-OFL.txt)
- Windows: [第三者ライセンス](windows/THIRD_PARTY_NOTICES.md)
