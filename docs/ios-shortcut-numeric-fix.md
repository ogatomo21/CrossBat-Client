# iOSショートカット v0.1.2i 修正
2027年1月2日

## 原因
公開v0.1.1の署名済み3ファイルを取得し、GitHub公開SHA-256に一致することを確認した後、AEA1内のplistを展開した。ユーザー作成のiCloud版3本と比べ、レベルの型が汎用変数（WFItemType 5）であり、ユーザー版は明示的な数値型（3）だった。また、fields は辞書ラッパー付きの配列であったのに対し、ユーザー版は文字列の配列だった。GHAは正規化済みファイルを作っていたが、署名時に生のCherriソースを再コンパイルし、正規化前出力を署名・比較していた。

## 対策
- Cherri v3.0.1のコンパイル後、normalize.pyで数値型、fieldsの素配列を正規化する。
- 正規化済みバイト列を公式Shortcuty APIのraw uploadにのみ渡す。URL、トークン、アカウント情報を含まない公開テンプレートに限定する。入力・出力SHA-256、署名mode、サイズを検証する。
- 署名済みAEA1を展開し、正規化済みplistとの完全一致（従来確認済みのバージョン・空トリガーメタデータ変更に限り許容）、23全アクション、数値levelの参照、fields、mode別status/plugged、JSONを再検査する。失敗時には配布しない。
- 既存Webhook URL・送信仕様を変更しない。通常版のstatus/plugged省略・iOS15互換を保持する。サーバーの型検証と権限は緩和しない。

## 検証
実配布v0.1.1の公開3ファイルのplistを正規化し、同じ署名APIで試験署名。全3本の署名後plist一致・数値型・配列形式・参照を確認した。Worker合成fixtureで通常版・充電/放電・旧iOS15の残量のみ、重複排除、測定欠落/文字列・小数値の拒否を確認。全155テスト成功。iOS/iPadOS実機のインポートと送信の確認は未完了。既存v0.1.1は変更しない。

## 配布手順
既存stable draft v0.1.2iを作成し、ios-shortcuts.yml の workflow_dispatch で release_tag=v0.1.2i を指定する。タグのコミットを固定し、3本の署名・内容検査・SHA256SUMS-iosを生成して、空のdraftに添付する。担当者が確認後公開する。公開済みの完全な4ファイルは公開イベントでSHAを検証し、再ビルド・上書きしない。手動のrelease_tag未指定はテストartifactのみ。

公式署名API: https://github.com/Shortcuty/Signing-Server-API-Documentation
