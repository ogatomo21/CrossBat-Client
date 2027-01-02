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

## 署名サービスの一時障害と手動署名
2027年1月2日、正式GHA run 53279138452 の正規化は成功したものの、Shortcuty APIがHTTP 403を返した。非公開診断ではGET /healthz と署名POSTに Cloudflare の challenge（CF-Mitigated: challenge）が返り、同一条件の通常再試行でも解消しなかった。再確認run 53280704176 もヘルスチェックで403だったため、署名POSTせず停止した。遮断の具体的な判断条件はサービス運営側でしか確認できない。CI署名の再開方法はサービスへ確認予定であり、アクセス制限を回避する変更は行わない。

当面は同じリリースタグのGHAでコンパイル・正規化のみ実施し、秘密情報のない未署名テンプレートを本人が手動署名する。手動署名入力・GHAの同タグ成果物・返却されたAEA1を ios/verify_manual_release.py で照合する。署名入力とGHA成果物は、ランダム生成されたUUID・GroupingIdentifier・OutputUUIDの参照関係を保った置換を除き、型と全内容が一致する必要がある。AEA1展開後の内容は元入力と一致（以前確認済みのクライアントバージョン変更および空のトリガー削除のみ許容）させる。3本全てが検査を通過した場合のみ、新しい配布候補ディレクトリに公式名3本と SHA256SUMS-ios を作成する。署名前のファイルはリリースへ添付しない。

例:
```sh
python3 ios/verify_manual_release.py \
  --manual-unsigned manual-unsigned --gha-unsigned gha-unsigned \
  --signed returned-signed --output verified-ios
```

手動署名済みのファイルは、同タグGHAの検証とローカル署名照合を行ったことをリリース時に明記する。署名サービスによる実行可否および実機動作は別途確認が必要。
