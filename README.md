# CrossBat Client

CrossBat は、複数の端末のバッテリー残量・充電状況などをまとめて確認できるサービスです。このリポジトリでは Android・Windows・iOS/iPadOS のクライアントを公開しています。

公式サービス: [crossbat.ogatomo.net](https://crossbat.ogatomo.net/)

## クライアント

| クライアント | 対応環境 | ソース・ビルド手順 |
| --- | --- | --- |
| Android | Android 9 以降 | [Android README](android/README.md) |
| Windows | Windows 10 2004 以降 / Windows 11（x64） | [Windows README](windows/README.md) |
| iOS / iPadOS | ショートカット App（iOS 15.8.8 で追加確認） | [iOS README](ios/README.md) |

配布ファイルは [GitHub Releases](https://github.com/ogatomo21/CrossBat-Client/releases) を参照してください。Windows 版には MSI インストーラーとポータブル ZIP、iOS/iPadOS 版には3種類の署名済みショートカットがあります。

## リポジトリ構成

```text
android/       Android クライアント
windows/       Windows クライアント
ios/           Cherri 製ショートカット3種
installer/     Windows インストーラーと配布ファイルの作成
test/windows/  Windows の単体テスト
design/        アイコンの原画像
docs/          開発・配布の資料
.github/       GitHub Actions
```

Web アプリ、サーバーコード、公式配布用署名鍵はこのリポジトリには含まれません。

## リリース

正式版の GitHub Release を公開すると、GitHub Actions が対応するタグのクライアントをビルドし、テストと署名検証を行ったうえで配布ファイルを添付します。設定方法や署名に関する注意事項は [リリース手順](docs/release.md) を参照してください。

## ライセンス

CrossBat のクライアント独自コードは [MIT License](LICENSE) で公開します。フォントや依存ライブラリにはそれぞれのライセンスが適用されます。

- Android: [IBM Plex OFL](android/app/src/main/assets/IBM-Plex-OFL.txt)
- Windows: [第三者ライセンス](windows/THIRD_PARTY_NOTICES.md)

