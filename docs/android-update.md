# Android版の更新と同期の安定化

## アプリの更新

起動時に公式 GitHub Releases の最新正式版を確認します。同一プロセスでの自動確認は15分間キャッシュし、「アプリの更新を確認」から手動で再取得できます。更新確認の通信はバッテリー同期と独立しており、通信エラーで同期を止めません。

新しいバージョンがある場合は「ダウンロードして更新」を選択してください。Androidの「このアプリからのインストールを許可」が無効な場合、OSの設定画面を開きます。利用者が許可して戻ってから、改めて更新ボタンを選びます。ダウンロード後はAndroid標準のインストール確認画面で更新します。無断インストールは行いません。

正式配布資産4点がそろったリリースのみ候補にし、APKのサイズ・SHA-256・パッケージ名・versionCode・versionName・既存の公式署名証明書を照合します。プレリリース、ダウングレード、不一致は拒否します。通信先は公式リポジトリとGitHubの配布先に限定します。途中で失敗したダウンロードは破棄します。

## 同期の安定化

- ログイン失効やアカウント削除でHTTP 401を受け取った場合、該当セッションのみ無効化し再ログインを案内します。
- 古いログインの応答が新しいログイン情報や電池統計を上書きしないよう、セッション世代を確認します。
- 不正測定をサーバーが400／422で拒否した場合は端末・送信項目の一致を再確認し、一致する場合のみ該当測定を除外して後続の同期を続けます。
- 電池状態の一時取得失敗は再試行し、破損した資格情報・JSONを安全に扱います。
- ShizukuのBinder呼び出しを25秒で打ち切り、後処理を実行します。

WorkManagerの同期周期は従来同様15分要求であり、Androidによる実際のバックグラウンド実行時刻は保証しません。

## 配布

既存の正式版 v0.1.0 には自動更新機能がありません。新しい更新機能入りAPKへ最初の一回だけ手動で更新し、その後アプリ内から更新を確認します。正式配布では既存のAPK署名を維持してください。旧APK・公開済みリリースは上書きしません。
## 検証記録
2027年1月1日、v0.1.1 / versionCode 1001 のローカル候補をビルドしました。単体テスト14件すべて合格（LocalCipher 3、Parser 4、SyncPolicy 4、ReleaseUpdatePolicy 3）、Lint成功、Release APKの生成成功。aaptでパッケージnet.ogatomo.crossbat、minSdk 28、targetSdk 37、版番号を確認しました。未署名APKのSHA-256: E04FFEB36CE974119EB8F8EE4883FAF804BE5B7FACC72C0E5428E94F8EB54C94。実機インストールや新バージョンの公開署名確認は未実施です。

## UI改善（Material 3 Expressive）

- ログイン画面の先頭にサービスの説明とGoogleログインを配置。機能紹介はその下。
- ログイン後は「端末」「設定」を分離。端末一覧の先頭は登録端末数・充電推奨台数・更新ボタン。送信設定、電池統計、アカウントとアプリ更新を設定側に集約。
- MaterialExpressiveTheme、OSのダイナミックカラー、Android 9〜11の緑系パレット、カードの角丸・余白・文字階層、独立スクロール状態を使用。更新がある場合だけ端末一覧に案内を表示。
- Android CLIで公式Material 3/Navigation barガイドを検索・取得した。導入済みCLIにはpreview/buildコマンドがないため既存Gradleでビルド。専用の読み取り専用Pixel 9 Pro AVDを試したがADB offlineのままで停止。実機にはインストールしていない。

最終UI候補：単体試験 14 件全合格、Lint／Releaseビルド成功。未署名APK 33519812 バイト、SHA-256 8E1D2E3810FD55967228355BA35CD29CD51BB886D9F66369AA1CCEB3259F4749（先行の未署名候補を置き換える）。

## 電池統計の手動同期
電池統計を有効にした状態で「電池統計を今すぐ同期」を選ぶと、23時間の定期取得制限と別に1回の収集を予約します。定期・手動の同時収集を直列化し、連打による同じ手動ジョブの重複を抑止します。ログアウトや同期停止時はキャンセルし、別セッション・別登録端末の送信を防ぎます。結果・最終取得時刻は設定画面に反映します。Shizuku権限とPlus条件は従来どおりです。

検証: 2027年1月1日、単体テスト15件・Lint・Releaseビルド成功。APK dist/CrossBat-0.1.1-shizuku-manual-signed.apk（SHA-256 A5ADC853543566AF3D246686FE025FBEC5757AF639E13075D709AFF5A507E453）を正式版と同じ鍵で署名・検証済み。Pixel 9aへ既存データを維持して上書きインストール成功。手動ボタンからの実際の統計送信は利用者による確認待ち。

## OS別タグ

Androidは安定版一覧を最大150件調べ、Android用（a）または無接尾辞のタグから必要アセットの揃った最大の数値版を選択します。他OSタグは無視し、versionName・versionCodeの照合からは接尾辞を除きます。

## Android 10端末での診断（2027-01-02、ローカル改善）

KYF42（API 29）のv0.1.1で「更新に失敗しました」の報告がありました。実機から公開リリースのメタデータ・チェックサム取得・APKのHEAD通信ができ、空き容量と不明なアプリのインストール許可も確認できました。v0.1.1の実際の更新ポリシーを現行v0.1.2のリリース情報で再現し、パッケージ、バージョン、SHA-256とAPI 29での署名も確認済みです。APK起動用Intentは端末のPackageInstallerで解決しました。旧版は例外詳細を破棄するため、個別の失敗段階は不明です。

改善版は、配布資産取得の接続タイムアウトを30秒、読み取り無通信タイムアウトを90秒としました。更新失敗時は、更新情報、チェックサム、転送、整合性、APK形式・署名、保存、インストール画面のどこで起きたか、およびHTTPステータス・DNS・TLS・タイムアウト等の分類を表示します。`CrossBatUpdate`のログには固定の段階・理由コードのみを記録し、URL、署名済みリダイレクトのクエリ、例外の生メッセージ、個人情報は出力しません。配布元・SHA-256・署名・バージョン検証は従来通り維持します。

既存v0.1.2は変更せず、次回のリリース候補として保留しています。実機へのインストールは実施していません。

## 追加調査で確定した原因：Android 9–11の署名取得API

KYF42の実機上で、旧版のJava HTTP処理（15秒接続・30秒読み取り、HTTPSリダイレクト制約）を一時shellプロセスで再現しました。Wi-Fi経由の公開APK全35,958,634バイト転送、SHA-256一致、Android 10のPackageParserによるバージョンと証明書確認に成功しました。CrossBat UIDに通信制限、VPN、Doze制限はありませんでした。

同じ実機の公開 `PackageManager.getPackageArchiveInfo` を旧新の実APKで比較しました。`GET_SIGNING_CERTIFICATES` 単独ではパッケージ・版情報は正しいのに `signingInfo` がnullでした。`GET_SIGNATURES` 併用時は旧版・v0.1.2とも現行署名1件を取得でき、固定証明書SHA-256と一致しました。これは [AOSP Issue 159537841](https://issuetracker.google.com/issues/159537841) のAndroid 9–11の既知不具合と一致します。

旧版は `signingInfo` がnullの場合に署名チェックを失敗として扱うため、KYF42で更新できなかった理由はこの署名収集不具合です。次回版はAPI 28～30に限りアーカイブ解析に両フラグを指定します。チェック対象は従来のmodern SigningInfoのみで、legacy署名配列をフォールバック採用しません。署名なし・複数署名・署名ローテーションを拒否し、現在の単一固定証明書との完全一致、インストール済みアプリとの署名一致、パッケージ・版・配布APKのSHA-256検証を保持します。API 31以降は従来フラグを維持します。追加調査時点では旧版アプリは変更していません。


追加調査後、利用者の指示によりKYF42を公式公開v0.1.2 APKで上書き更新しました。署名証明書・公開SHA-256とインストール後APKの一致、versionCode 1002、初回インストール日時の不変を確認しました。互換性修正は別の次回版候補として維持し、この際は導入していません。

## CodeQL #4: APK 更新処理の境界監査（2027-01-02）

公開 v0.1.2 の `AppUpdates.kt` に対する `java/android/arbitrary-apk-installation` はダウンロード元から FileProvider の URI を介した ACTION_VIEW へのデータフローを報告したものです。公開版は固定 GitHub リポジトリの HTTPS 配布先、限定リダイレクト、サイズ・SHA-256、パッケージ名・versionCode・versionName、インストール済みアプリと配布 APK の固定証明書を検証しています。MainActivity は起動用の MAIN/LAUNCHER のみを宣言し、外部 Intent のデータや extras を更新処理に渡しません。FileProvider は非公開、キャッシュ内 updates/ のみに限定され、読み取り URI 権限のみを付与します。このため、現時点で外部アプリや配布応答のみで任意の APK をインストールできる証拠はありません。ただし、任意 File を受理する内部 API、固定ファイル名再利用、暗黙 Intent は強化余地があります。

修正では、署名検証と URI 権限付与準備を単一の prepareInstaller に統合し、メタデータを再検証します。途中ファイルは共有範囲外の内部キャッシュ、完成ファイルは読み取り専用・ランダム名として保存し、実ファイルの SHA-256 と固定署名・版情報を再検証してから URI を生成します。後続更新による上書きを防ぎ、OS が非同期にファイルを読む期間を確保するため、生成後24時間未満の候補を削除せず、最大4件を保持します。失敗した候補は削除します。PackageManager の MATCH_SYSTEM_ONLY と FLAG_SYSTEM / FLAG_UPDATED_SYSTEM_APP によって有効・公開のシステムインストーラが一意の場合だけ明示 Component を選び、読み取り権限のみを付与します。候補なし・複数の場合は失敗として扱い、第三者ハンドラーへ渡しません。従来どおりユーザー自身が Android の確認画面で更新を承認します。API 28–30 の署名取得修正も維持します。

合成テストでは改ざんした配布メタデータ、同サイズのファイル差し替え、第三者・無効・複数インストーラ候補を拒否することを確認します。実端末への変更・公開・CodeQL アラートの dismiss は実施しません。新しいシステムインストーラ選択経路の OEM 実機互換性と CodeQL 再解析結果は未確認です。

検証結果：FirebaseなしのOSS構成、公式FCM構成ともに単体テスト50件、Lint、Release APK生成に成功しました。`MATCH_SYSTEM_ONLY` はAPI 24で追加された公開APIであり、minSdk 28を満たします。Android 11以降のパッケージ可視性はAPK MIME型に限定したqueriesで対応します。参考：[PackageManager](https://developer.android.com/reference/android/content/pm/PackageManager#MATCH_SYSTEM_ONLY)、[パッケージ可視性のユースケース](https://developer.android.com/training/package-visibility/use-cases)、[Android 17 AOSP PackageInstaller manifest](https://android.googlesource.com/platform/frameworks/base/+/android17-release/packages/PackageInstaller/AndroidManifest.xml)。

## CodeQL #8 / #9 追加対策（2027-01-02、未配布）

#8 の公式クエリでは FileProvider.getUriForFile の戻り値そのものが ExternalApkSource に分類され、APK MIME 型を設定する Intent.setDataAndType 等への到達を検出します。入力ファイルがアプリ専用領域にあるか、固定署名・ハッシュ・バージョンで検証されているかを判定するバリアは定義されていません。前版の対策後に同じ警告が残った理由はこれで説明できます。現行ソースから外部の任意 APK を起動できる攻撃経路は確認されませんでしたが、URI を渡す方式自体を廃し Android の PackageInstaller.Session API へ移行することで、追加の信頼境界を減らしました。警告を除外・dismiss する設定は追加していません。

- 配布元、サイズ、SHA-256、固定証明書、パッケージ名、版情報の検証を保持します。アプリ専用キャッシュの読み取り専用 APK がすべての検証を通過した場合のみ、プライベートな VerifiedApk 型に渡します。OS が所有する session に転送した実データも openRead で再度 SHA-256 とサイズを照合し、転送前後の一致が確認できなければ commit しません。FileProvider と APK MIME の暗黙 Intent は廃止します。
- API 31 以降は USER_ACTION_REQUIRED を指定します。API 28–30 も既存の不明なアプリのインストール許可と OS の確認画面を利用します。API 28 では AOSP の CONFIRM_PERMISSIONS、API 29 以降は CONFIRM_INSTALL を使うことを実ソースで確認しました。OEM が異なる確認形式を返した時は失敗として扱います。
- OS のコールバックにのみ使用する明示 PendingIntent は、受信専用の非公開 BroadcastReceiver に送ります。API 31 以降は OS がステータス extras を付けるため FLAG_MUTABLE が必要です（target 35 以降では immutable が拒否されます）。sessionId、ランダム UUID、自己パッケージ、OS の session 所有者が一致する場合のみ処理します。受け取った確認 Intent をそのまま転送せず、正しい action と sessionId、唯一の有効な公開システム Activity を検証してから、検証済み Component と自己 sessionId だけの明示 Intent を再構築します。確認画面の起動は前景 Activity に限定し、バックグラウンドの receiver から直接起動しません。
- 進行中 session はアプリ専用設定へ記録し、Activity 再開時に確認画面を再表示できるようにしました。取消、失敗した session の abandon、重複作成の防止、転送完了後の一時ファイル削除を実装しています。OS 確認画面は利用者の承認を必要とし、サイレントインストールのための権限は追加していません。
- #9 のテストは秘密や個人情報を使わず、固定の合成バイト列のみを書き込んでいました。それでも一時ファイルは Java NIO の createTempDirectory へ変更し、POSIX では所有者のみ rwx、Windows では NIO の安全な一時ディレクトリ作成を使用し、ファイルとディレクトリの両方を finally で削除します。

この変更はローカル試験用で、Git・リリース・実機への反映は行っていません。実機の PackageInstaller callback、OEM 確認画面、取消／再試行、画面復帰、API 28 と KYF42(API 29) の互換性、および CodeQL の新規解析結果を公開前に確認してください。

参考：[CodeQL APK installation help](https://codeql.github.com/codeql-query-help/java/java-android-arbitrary-apk-installation/)、[公式クエリ](https://github.com/github/codeql/blob/main/java/ql/lib/semmle/code/java/security/ArbitraryApkInstallationQuery.qll)、[公式ソース定義](https://github.com/github/codeql/blob/main/java/ql/lib/semmle/code/java/security/ArbitraryApkInstallation.qll)、[PackageInstaller.Session](https://developer.android.com/reference/android/content/pm/PackageInstaller.Session)、[SessionParams](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams)、[Android 9 AOSP](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-9.0.0_r61/services/core/java/com/android/server/pm/PackageInstallerSession.java)、[Android 10 AOSP](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-10.0.0_r47/services/core/java/com/android/server/pm/PackageInstallerSession.java)。

次回共通 v0.1.5（Android versionName 0.1.5／versionCode 1005）のローカル検証では、OSS構成と公式FCM構成がともに単体試験54件・Lint・Release APK生成に成功しました。実APKの UpdateInstallReceiver は exported=false、更新用 URI Provider は存在せず、OSS は Firebase なし、公式FCM は Messaging あり・Analytics なしです。ローカル署名検証では既存の単一証明書一致、APK署名v3、16KB alignment、パッケージ・版情報一致を確認しました。実機はADB未接続のため未検証、公開成果物とは別のローカル試験物です。#9の修正は [CodeQL公式の一時ファイル対策](https://codeql.github.com/codeql-query-help/java/java-local-temp-file-or-directory-information-disclosure/) に沿っています。

### CodeQL #10：インストールセッションの保存

更新用のコールバックで検証済みのシステムインストーラーのコンポーネント名などを SharedPreferences に平文保存していた。アカウントのトークンやパスワードを保存していた箇所ではないが、セッション ID、照合用 nonce、バージョン、コンポーネント、状態を専用の Android Keystore AES-256-GCM 鍵で暗号化し、AAD で用途を分離した上でアプリ専用のバックアップ対象外ディレクトリに AtomicFile で保存する構成へ変更。暗号化済みの保存内容を読み戻してから旧設定を消去し、旧版の未完了セッションは再実行せず、対象バージョンに到達していれば成功、それ以外は再試行可能な失敗として扱う。ログイン・送信設定・履歴は変更しない。破損、認証失敗、サイズ超過は確認画面を復元しない。既存のAPK署名・SHA-256・セッション所有者・システムコンポーネントの検証は維持する。
