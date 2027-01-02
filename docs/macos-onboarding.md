# macOS 初期設定

## 画面と操作

初回ログインから「ログイン」「端末」「通知」「完了」の4ステップに分ける。ログイン済み・登録済みユーザーの画面は従来どおり。

- ログイン：機能説明とGoogleログインを独立表示。ブラウザへ移動した後の待機画面、キャンセル、再試行を用意する。
- 端末：バッテリー搭載Macは端末名と送信項目を編集・登録できる。登録完了後は同期状況と手動同期を表示する。既存端末への再接続にも対応する。バッテリー非搭載Macは登録不要の閲覧専用として案内する。
- 通知：任意の設定。「通知を有効にする」を押した場合のみmacOSへ許可要求を送る。「あとで設定する」でスキップし、設定画面でいつでも変更できる。
- 完了：端末一覧へ進む。ウィンドウを閉じてもメニューバーに常駐することをここで説明する。

登録通信の応答が失われた場合、登録/再接続を直ちに繰り返さず、サーバーの登録状況を再取得してから判断する。戻る・途中終了を用意し、後から登録を再開できる。自動起動は今回追加しない。

## 既存データ

セッションの setupCompleted はoptional。旧セッションは未設定のままでもセットアップを強制しない。新規セッションと利用者が再開を選んだ場合のみ false として進行を保存し、完了/途中終了時にtrueへ変更する。Keychainの既存トークン、送信項目、キュー、停止状態、通知選択を保持する。ログインのキャンセルではOAuthタスクとループバック待受を取り消し、キャンセル後のトークン保存を防止する。外部ブラウザ自体は閉じない。

この変更はv0.1.4mのプレリリース向け。実ユーザーによるGoogle認証・本番通信・通知許可は今回の隔離検証に含めない。
## macOSの標準デザインへの統一

- AppleのmacOS HIGに沿って、通常画面はNavigationSplitViewとsidebar Listで「端末一覧」「設定」「更新」をラベル付きで表示する。選択中の項目を視覚的・キーボード操作で把握できる。
- 端末一覧は自端末とその他の端末を区別し、標準Listの行で残量・状態・測定日時を表示する。設定と更新は標準のgrouped Form、LabeledContent、Toggleを用いる。
- 通常画面の初期サイズ760×620、初期設定540×520。最低サイズを設け、狭い画面はスクロールで対応する。同一モードのステップ移動でサイズを強制変更しない。
- 初期設定の進行表示は標準ProgressView。主要操作は固定フッターに置き、狭いウィンドウでも登録・次へ・戻る・取消が見切れないようにする。色・背景・文字はシステム配色に準拠しライト/ダーク両方で使用可能。ロゴは従来の素材をそのまま使う。
- メニューバー常駐・同期・通知・閲覧専用・再接続・更新・既存設定は維持する。設定は標準のCommand+,からも既存画面を開く。

参考（Apple公式）:
- https://developer.apple.com/design/human-interface-guidelines/designing-for-macos
- https://developer.apple.com/design/human-interface-guidelines/sidebars
- https://developer.apple.com/design/human-interface-guidelines/split-views
- https://developer.apple.com/design/human-interface-guidelines/toolbars
- https://developer.apple.com/design/human-interface-guidelines/settings
- https://developer.apple.com/documentation/swiftui/navigationsplitview

先行改善のmacOS ARM64試験では10/10 unit tests、OAuthループバック取消、実NSWindow撮影12枚、DMG検証、Intelクロスコンパイルが成功。全体UIとフッター固定後も、10/10 unit tests、ARM64アプリ起動・DMG検証・17枚実NSWindow撮影・x86_64クロスコンパイルが成功した。ライト/ダークの通常画面760×648（タイトルバー込み）、初期設定540×548、狭幅420×468で登録CTAが固定下端に表示されることを確認。macOS 13実機、Intel実機での起動、実ユーザー認証、本番API・通知受信は未検証。正式なプレリリース成果物は両アーキテクチャのGHAで別途検証する。