# CrossBat iOS ショートカット

共有された iOS 15 のショートカット3本を Cherri v3.0.1 で逆コンパイルし、再ビルドできるように整理しました。

- CrossBat: バッテリー残量、端末名、機種名、OS、プラットフォーム
- CrossBat-Charging: 上記に加えて充電状態と電源接続（true）
- CrossBat-Discharging: 上記に加えて放電状態と電源接続（false）

初回の取り込み時に各自の CrossBat Webhook URL を入力します。通常版は元のショートカットと同じく status / plugged の値を送信しません。各版の fields は level/status/plugged を宣言します。各版を追加し、充電器接続/解除・バッテリー残量などの個人用オートメーションを設定してください。

## ビルドと署名

Cherri v3.0.1 で各 .cherri をコンパイルし、normalize.py で元の iOS 15 形式に合わせます。バッテリー残量は取得結果を明示的な数値型（WFItemType 3）で参照し、fields は文字列の配列として送ります。通常版は level のみ、充電開始・終了版は status と plugged を加えます。

2027年1月2日、v0.1.1 の公開署名物に正規化前の変数型（5）と配列形式が残っており、JSONの測定値が欠落する不具合を調査しました。正規化後にCherriを再実行していた署名工程を廃止し、正規化済みバイト列を公式Shortcuty APIへ直接送信する方式に変更しました。送信前の数値型・参照・配列・秘密URL不在を検査し、入出力SHA-256を照合します。返された署名物を展開し、正規化済みplistとの一致およびJSON形式を再検証します。実機での動作確認は別途必要です。

署名サービス: https://github.com/Shortcuty/Signing-Server-API-Documentation

正式版 GitHub Release を公開すると `ios-shortcuts.yml` が自動ビルド・署名し、3本と SHA256SUMS-ios を添付します。手動実行では署名済み成果物を Actions artifact として生成するだけで、Release には添付しません。プレリリース・ドラフトは対象外です。既存 Android/Windows の SHA256SUMS とは分離し、同名アセットは上書きしません。Apple ID や署名鍵は GitHub Secrets に保存する必要はありません。署名は公開テンプレートのみを外部サービス Shortcuty に渡して行います。署名・内容照合が失敗した場合は公開しません。

## インストール

[公式ダウンロードページ](https://crossbat.ogatomo.net/download) から各ショートカットを選び、共有シートでショートカット App に渡してください。共有が利用できない場合はファイルをダウンロードして開けます。Apple の追加・通信許可の確認は必要です。iOS 15.8.8 の非公式直接インポートURLにはクラッシュがあるため使用しません。

## ライセンス

CrossBat のショートカットと独自コードは [MIT License](LICENSE) （2027年）で公開します。Cherriなどの第三者ソフトウェアはそれぞれのライセンスに従います。
