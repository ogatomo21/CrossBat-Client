# macOS の Google ログイン

macOS クライアントは Windows とは別の Desktop OAuth クライアント ID を使用します。

- サーバーの公開設定から macOS 用の ID（macosClientId）を取得します。
- ID が未設定の場合はログインを開始しません。Windows 用 ID への自動切替はしません。
- ログインは、従来と同じ外部ブラウザ、ループバック（127.0.0.1）、state、PKCE（S256）、nonce を使用します。
- 認可コードと PKCE verifier、nonce を専用 API（/api/v1/auth/google/macos）に送信します。OAuth クライアントシークレットはサーバー側のみで管理し、配布物には含めません。
- 既存の CrossBat アカウント・端末・セッションを維持します。従来の macOS 版も移行期間中に従来の API を利用できます。

## 検証

サーバー側では旧クライアントとの互換性、新しい audience の分離、nonce 不一致、リプレイ等を合成データで検証しています。クライアント側の設定デコードテストは旧形式・新形式・未設定を対象とし、実際の Google アカウントは使用しません。

公式資料: https://developers.google.com/identity/protocols/oauth2/native-app
