# CrossBat for Windows

CrossBatのWindowsクライアントです。Windows PCのバッテリー状態などを送信し、同じアカウントに登録した端末の状態をまとめて確認できます。

- 公式サービス: https://crossbat.ogatomo.net/
- 対応OS: Windows 10 バージョン2004（ビルド19041）以降 / Windows 11（x64）
- このソースのバージョン: 0.1.1

## 主な機能

- Googleアカウントでのログイン、端末の登録
- バッテリー残量・充電状況・外部電源接続状況・対応するネットワークの電波強度の送信（項目ごとに選択可能）
- 登録端末の一覧表示、送信の一時停止
- タスクトレイへの常駐
- Windows起動時の自動起動設定（MSIX版のみ）
- オフライン時の未送信データの一時保存と再送
- Windows DPAPIによるセッション情報と未送信データの保護

このページはWindowsクライアントについて説明しています。Web版とサーバーのソースは、このリポジトリには含まれません。Android版は [Android README](../android/README.md) を参照してください。通常の利用には公式サービスへの接続が必要です。

## 使い方

1. 公式サイトからWindows版を入手するか、以下の手順でビルドします。
2. CrossBatを起動し、「Googleでログイン」を選択します。ブラウザで認証を完了してください。
3. PCの名前と送信する項目を選択し、端末を登録します。
4. ウィンドウを閉じるとタスクトレイに移動します。完全に終了するには、アプリ内の「終了」を選択してください。

ログイン情報と未送信データはローカルPCのユーザー単位で保存します。サービスにデータを送信する機能があるため、詳細は公式サイトの利用規約・プライバシーポリシーをご確認ください。

## ソースからビルド

必要なもの:

- Windows x64
- .NET 10 SDK以降（対象フレームワークは .NET 10）
- PowerShell 7.2以降（MSIの作成時）
- NuGetへの接続（初回の依存関係取得時）

PowerShellで、リポジトリのルートから実行します。

```powershell
dotnet restore windows/CrossBat.csproj -p:Platform=x64 -p:WindowsPackageType=None
dotnet publish windows/CrossBat.csproj -c Release -p:Platform=x64 -p:WindowsPackageType=None -o dist/portable
```

`dist/portable/CrossBat.exe` を実行します。実行時に必要なファイルを同じフォルダに保持してください。

### MSIインストーラー

```powershell
pwsh -File installer/Build-Msi.ps1 -Version 0.1.1
```

初回はWiX Toolset 5.0.2をローカルに取得し、`dist/CrossBat-0.1.1-x64.msi` を作成します。MSIはユーザー単位でインストールされます。

この手順で作成するMSIはAuthenticode未署名です。公式配布用の秘密鍵・証明書は含まれません。インストーラーに同梱される `installer/update.pub` は公式更新マニフェストの署名を検証するための公開鍵です。公式更新の検証とAuthenticodeによるWindowsコード署名は別の仕組みです。独自改変版を配布する場合は、公式更新によって置き換わらないよう、独自の更新先と公開鍵を設定してください。

### テスト

```powershell
dotnet run --project test/windows/QueueTest.csproj -c Release
```

ローカルでのDPAPIによるキュー保護、再送、旧開発用接続の分離、更新署名・ハッシュ検証を確認します。サーバー側の統合テストは本リポジトリの対象外です。

### アイコンの再生成（任意）

アイコンは同梱済みなので、通常ビルドには不要です。編集したアイコンの変換にはNode.jsとImageMagickを使用します。

```powershell
node windows/Assets/make.mjs
```

## フォルダ構成

| フォルダ | 内容 |
| --- | --- |
| windows/ | C# / WinUI 3のアプリ本体 |
| windows/Assets/ | アイコンとフォント、フォントライセンス |
| installer/ | MSIを作成するためのWiX定義とPowerShellスクリプト |
| test/windows/ | クライアント単体テスト |
| design/ | アイコンの元画像 |

## ライセンス

CrossBatの独自ソースコードは[MIT License](LICENSE)で公開します。

IBM Plexフォントなどの第三者素材とライブラリには、それぞれのライセンスが適用されます。[第三者ライセンス](THIRD_PARTY_NOTICES.md)をご確認ください。