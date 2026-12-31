# 第三者ライセンス

CrossBat独自コードのMITライセンスは、以下の第三者コンポーネントのライセンスに代わるものではありません。

| コンポーネント | バージョン / ライセンス | 参照 |
| --- | --- | --- |
| IBM Plex（同梱書体） | SIL Open Font License 1.1 | [同梱ライセンス](Assets/IBM-Plex-OFL.txt) |
| Microsoft.WindowsAppSDK | 1.8.260921001 | [NuGetのライセンス情報](https://www.nuget.org/packages/Microsoft.WindowsAppSDK/1.8.260921001) |
| Microsoft.Windows.SDK.BuildTools | 10.0.26100.4948 | [NuGetのライセンス情報](https://www.nuget.org/packages/Microsoft.Windows.SDK.BuildTools/10.0.26100.4948) |
| System.Security.Cryptography.ProtectedData | 10.0.0 | [NuGetのライセンス情報](https://www.nuget.org/packages/System.Security.Cryptography.ProtectedData/10.0.0) |
| WiX Toolset（インストーラー生成時のみ） | 5.0.2 | [NuGetのライセンス情報](https://www.nuget.org/packages/wix/5.0.2) |

フォント以外の上記依存関係はソースリポジトリに再配布せず、ビルド時に取得します。バイナリを再配布する場合は、利用するランタイム・依存パッケージの条件および同梱通知を別途確認してください。