# Windows版の配布容量

2027年1月2日、Windows版のMSIとポータブルZIPを、ランタイム同梱のまま縮小した。Windows App SDK全機能のメタパッケージから、CrossBatに必要な分割パッケージだけを参照する構成へ変更した。

## 実測

公開中のv0.1.0配布ファイルと、ローカルのv0.1.2相当の未公開ビルドを比較した。単位はバイト数（MBは100万バイト換算）。

| 項目 | 公開v0.1.0 | 新構成の試験ビルド | 削減率 |
| --- | ---: | ---: | ---: |
| MSI | 76,357,606 B（76.36 MB） | 56,339,950 B（56.34 MB） | 26.2% |
| ポータブルZIP | 93,923,167 B（93.92 MB） | 70,957,881 B（70.96 MB） | 24.5% |
| ZIP展開時のファイル総量 | 232,190,375 B | 182,317,625 B | 21.5% |

以前のローカルv0.1.2のポータブルZIP（116,314,918 B）からは39.0%減。展開後の容量も約49.9 MB削減できている。バージョン間のソース差とビルド環境の差があるため、上記は設定変更だけの厳密な差分ではなく、実際の配布物どうしの比較である。

## 変更内容

- Windows App SDK 1.8の分割パッケージ `Microsoft.WindowsAppSDK.WinUI` 1.8.260803003 と `Microsoft.WindowsAppSDK.DWrite` 1.8.25122902 を参照する。Foundation、InteractiveExperiences、Baseは推移依存として解決される。
- CrossBatでは利用していないAI、ML、Widgets、ランタイムMSIX用パッケージの参照を取り除いた。旧ZIPの `DirectML.dll` と `onnxruntime.dll` だけで圧縮後19,878,461 Bあった。
- .NETの `SelfContained`、Windows App SDKの `WindowsAppSDKSelfContained` はいずれも `true` のまま。Windows 10 2004以降の既存x64要件とWinUI、フォント描画、トレイ、更新処理は変更しない。別途ランタイムの導入を求める方式や、未検証のトリミング、DLLの手作業での削除は採用していない。
- MSIはWiXの埋め込みCABをhigh圧縮、ZIPは.NETのSmallestSizeで作成する。圧縮強化のため、CIでの生成時間は長くなる場合がある。
- 配布スクリプトでは必須の.NET/WinUI/DWriteランタイムが同梱されていることと、不要なDirectML、ONNX Runtime、Widgetsが混入していないことを公開前に検査する。将来その機能を追加する場合は、この検査も明示的に更新する。

根拠: [Windows App SDK 1.8 リリースノート](https://learn.microsoft.com/en-us/windows/apps/windows-app-sdk/release-notes/windows-app-sdk-1-8)（コンポーネントNuGetパッケージ）、[自己完結型アプリの配置](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/self-contained-deploy/deploy-self-contained-apps)。

## 検証

Windowsの独立作業コピーで、実際のGitHub Actionsと同じ `installer/Build-Release.ps1 -Version 0.1.2` を実行した。

- Release publish、MSI生成、ZIP生成: 成功。
- ZIP全エントリのCRC検証: 成功（460ファイル）。
- MSIをインストールせずFileテーブルを読み取って確認: 460行。実行時DLL・XAMLリソース・ライセンス・公開更新検証鍵を確認。
- ZIPの `CrossBat.update` 非同梱を確認。MSIには従来どおり公開更新検証鍵を同梱する。
- Windows単体テスト: 更新署名検証、DPAPIキュー、旧開発接続の隔離、低電池通知のオプトイン・重複防止・再試行・ログアウト条件が合格。
- `coreclr.dll`、`hostfxr.dll`、`hostpolicy.dll`、`Microsoft.ui.xaml.dll`、`Microsoft.WindowsAppRuntime.dll`、`DWriteCore.dll` が同梱され、DirectML、ONNX Runtime、Widgetsが含まれていないことを確認。
- 追加した配布スクリプトの検査処理を生成済み成果物で検証し、スクリプト構文検査も成功。
- MSIは従来どおりAuthenticode未署名。

試験ビルドのSHA-256:

- MSI: `277E1C26AEE0B9C3AC139BFBBFACD6D7217376FEC303A424657F8812CCE7A23F`
- ZIP: `E9759D69DE4139E7BC470A22F7086DAB7D43F30D7CF1FAD5D48F71E7B2CC70B1`

インストールや実機起動は行っていない。新しいWindows UIと組み合わせた最終配布ビルド、実機でのインストール・起動確認は未実施。既存配布物の削除、コミット、push、GitHub Releaseの更新は行っていない。

### UI・通知機能統合後の再検証（2027年1月2日）

最新の CrossBat-Client の Windows UI と BatteryAlerts を含むソースを独立した一時作業コピーへ複製し、同じ `Build-Release.ps1 -Version 0.1.2` で試験用 MSI と ZIP を生成した。公開版 v0.1.0 と比較した実測値は次のとおり。

| 項目 | 容量（バイト） | 削減率 |
| --- | ---: | ---: |
| MSI | 56,348,142 | 26.2% |
| ZIP | 70,962,914 | 24.4% |
| ZIP 展開後 | 182,331,450 | 21.5% |

ZIP の460エントリ全体の CRC 検証に成功。必須ランタイム・XAMLリソースの存在を確認し、不要な DirectML、ONNX Runtime、Widgets は含まれていない。MSI の Authenticode は未署名。更新署名・ダウングレード防止・パッケージ、DPAPIキュー、旧開発接続の隔離、低電池通知の単体テストに再度合格した。

- MSI SHA-256: `02137E39C2051E061AA04BAB99948CE28504E524B8F25A98C76BC7EAB960DB67`
- ZIP SHA-256: `3FCF4855487267EDCE18E496E59526402E9A4B44311B428F108686983977471C`

この時点で、UI・通知機能を統合したローカルの試験用配布ビルドまで完了した。インストール、実際の画面表示・通知動作、正式リリースは未実施。コミット、push、配布中のファイルの更新は行っていない。

試験用成果物の保存先（メイン開発ツリーの `dist/`、正式公開前のファイル）:

- `dist/CrossBat-0.1.2-x64-integrated-preview.msi`
- `dist/CrossBat-0.1.2-win-x64-integrated-preview.zip`

コピー後の SHA-256 は上記と一致。既存配布物は上書きしていない。

### 左ナビ UI の試験版（2027年1月2日）

既存の0.1.2試験版から同一バージョンで更新できるよう、隔離コピー内のインストーラー定義だけを `AllowSameVersionUpgrades="yes"` に変更して再ビルドした。このMSIはローカル検証専用であり、正式配布には使用しない。正式ソース、アップデート処理、ユーザーデータの保存先は変更していない。

- MSI: `dist/CrossBat-0.1.2-left-nav-preview.msi`（56,352,238バイト）
- ZIP: `dist/CrossBat-0.1.2-left-nav-preview.zip`（70,973,112バイト）
- SHA-256 MSI: `627D419E4A00DB2E26A9A700FBA87F89D73CEADFD4A668C3F44442FCE27C686F`
- SHA-256 ZIP: `81861CFEB9E9E8F7C95C4A6383173CE4E1E3AD6FA78C27E63A364ADFE5307D02`

配布前のCRC検証（460エントリ）、単体テスト、コピー後のハッシュ照合に成功。MSIのProductNameはCrossBat、ProductVersionは0.1.2、UpgradeCodeは従来と同じ `{CA7C8D11-EC89-4124-A0A6-44D1A70BCA63}`、新ProductCodeは `{A477E1F5-EF7E-4A89-BE8A-DA81FAF2823D}`。Upgradeテーブルの検出上限0.1.2に対するAttributes値は1から513へ変化し、同一バージョンを対象に含めたことを確認。より新しいバージョンの検出条件は変えていない。Authenticode未署名。実際のインストール、更新操作、正式リリース、コミット、pushはこの試験では行っていない。

### トレイ UI 改善の試験版（2027年1月2日）

左ナビ試験版と同じ隔離ビルド方法を用い、最新のトレイ改善ソースから `Build-Release.ps1 -Version 0.1.2` を実行した。正式配布のインストーラー定義は変更せず、隔離コピーのMSIのみ同一バージョンからの更新を許可した。ローカル試験用であり、正式配布には使用しない。

- MSI: `dist/CrossBat-0.1.2-tray-preview.msi`（56,339,950バイト）
- ZIP: `dist/CrossBat-0.1.2-tray-preview.zip`（70,968,290バイト）
- SHA-256 MSI: `C54BFDFE9221DD415A8DE0B860187C8C91F279F15EC5F6882DC60901DF67FF79`
- SHA-256 ZIP: `5225FB9548177DD322F87FBE3B6A669A5B2D38A32F51868987CDD722C66C38C9`

ZIP全460エントリのCRC、展開容量182,384,407バイト、コピー後のハッシュ一致、単体テストの全項目合格を確認。MSIの製品名CrossBat、0.1.2、既存と同じUpgradeCode、異なるProductCode `{875BBC07-79DE-4C06-8F78-EE5CBB87F8C6}`、Upgrade属性513（同一バージョンを含む）とDowngrade属性2を確認した。Authenticode未署名。インストール・起動確認はこのビルド作業の対象外。

### 正式アイコンの復元版（2027年1月2日）

元の正式デザインの透明余白のみを調整した `Tray.ico` とタイトルバー用の `CrossBat.ico` を含む最新版を隔離環境で再ビルドした。MSIは同バージョン更新を許容する試験専用であり、正式配布設定の変更はない。

- MSI: `dist/CrossBat-0.1.2-tray-original-preview.msi`（56,417,875バイト）
- ZIP: `dist/CrossBat-0.1.2-tray-original-preview.zip`（71,012,175バイト）
- SHA-256 MSI: `67BDB127E76755E2AB6BB153404897719F6546FC06E88A6F12BA40E51A34697A`
- SHA-256 ZIP: `FFE926DFA81B6D3825B49E31CC2DBF8136AD8FA12341A840A21E64EA1D6BF3E3`

ZIPの全461エントリ（展開後182,756,933バイト）のCRC、両アイコンのソースとZIP内のSHA-256一致、Windows単体テスト、コピー後のSHA-256一致を確認した。ProductName CrossBat、ProductVersion 0.1.2、UpgradeCodeは従来と同じ。ProductCode `{48534D23-62BB-4088-8582-E781123AAC20}`、同一バージョンを含むUpgrade属性513、Downgrade属性2、Authenticode未署名を確認した。インストール・実機表示はこのビルド作業の対象外。

### 通知 v3 の試験版（2027年1月2日）

正式アイコン復元版を維持し、通知の改善を加えた最新ソースを隔離環境で再ビルドした。MSIは同一版から更新できる試験専用で、正式配布設定は変更していない。

- MSI: `dist/CrossBat-0.1.2-sample-notification-preview.msi`（56,401,491バイト）
- ZIP: `dist/CrossBat-0.1.2-sample-notification-preview.zip`（71,012,791バイト）
- SHA-256 MSI: `2F36E9F53D6F7575F2201C0D77396881D6E67BC1E416977B014899ED5D41F5BE`
- SHA-256 ZIP: `0D147148CC820F24B6D175F14303A89A4124318A24ED8DFFAD796DD44282268B`

ZIPの全461エントリ（展開後182,758,073バイト）のCRC、正式アイコンの維持、単体テスト、コピー後のSHA-256を確認した。ProductName CrossBat、ProductVersion 0.1.2、UpgradeCodeは従来どおり。ProductCode `{1C3766C3-EAEB-4AB9-88DA-37E6A7412B76}`、Upgrade属性513、Downgrade属性2、Authenticode未署名。インストール・実機確認はこのビルド作業の対象外。
