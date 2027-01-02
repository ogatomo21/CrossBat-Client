# CrossBat iOS ショートカット

共有された iOS 15 のショートカット3本を Cherri v3.0.1 で逆コンパイルし、再ビルドできるように整理しました。

- CrossBat: バッテリー残量、端末名、機種名、OS、プラットフォーム
- CrossBat-Charging: 上記に加えて充電状態と電源接続（true）
- CrossBat-Discharging: 上記に加えて放電状態と電源接続（false）

初回の取り込み時に各自の CrossBat Webhook URL を入力します。通常版は元のショートカットと同じく status / plugged の値を送信しません。各版の fields は level/status/plugged を宣言します。各版を追加し、充電器接続/解除・バッテリー残量などの個人用オートメーションを設定してください。

## ビルドと署名

Cherri v3.0.1 で各 .cherri をコンパイルします。Cherri の生のコンパイル出力には、バッテリー取得アクションを参照する変数型（WFItemType 5）が使われます。normalize.py による検証では、元の Apple ファイルと同じ明示的な数値型（3）と旧形式の配列にも変換可能であることを確認しています。

署名サービスの直接APIは403を返したため、GHAの検証試験では Cherri の公式 Shortcuty クライアントを使用しました。署名済みファイルは、同じビルドの署名前 plist と全アクション・パラメータを照合済みです。署名した候補はCherriの生出力（変数型5）であり、上記の正規化を施したファイルの署名ではありません。iOS 15.8.8 実機で通常のファイルからの追加、および Safari の Web Share API を使った共有シート経由の追加に成功しました。数値送信と各オートメーションの実動作は引き続き実機確認の対象です。

署名サービス: https://github.com/Shortcuty/Signing-Server-API-Documentation

正式版 GitHub Release を公開すると `ios-shortcuts.yml` が自動ビルド・署名し、3本と SHA256SUMS-ios を添付します。手動実行では署名済み成果物を Actions artifact として生成するだけで、Release には添付しません。プレリリース・ドラフトは対象外です。既存 Android/Windows の SHA256SUMS とは分離し、同名アセットは上書きしません。Apple ID や署名鍵は GitHub Secrets に保存する必要はありません。署名は公開テンプレートのみを外部サービス Shortcuty に渡して行います。署名・内容照合が失敗した場合は公開しません。

## インストール

[公式ダウンロードページ](https://crossbat.ogatomo.net/download) から各ショートカットを選び、共有シートでショートカット App に渡してください。共有が利用できない場合はファイルをダウンロードして開けます。Apple の追加・通信許可の確認は必要です。iOS 15.8.8 の非公式直接インポートURLにはクラッシュがあるため使用しません。

## ライセンス

CrossBat のショートカットと独自コードは [MIT License](LICENSE) （2027年）で公開します。Cherriなどの第三者ソフトウェアはそれぞれのライセンスに従います。
