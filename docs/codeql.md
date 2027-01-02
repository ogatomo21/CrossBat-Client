# CodeQL 高度な設定

## 原因

2027年1月1日のJava/Kotlin自動ビルドはGradleの一般的なtestClassesを実行し、Androidプロジェクトにそのタスクがないため失敗しました。後続のdefault setupではKotlinが対象から外れた状態でした。設定を隠したり、Kotlinを除外したりせず、実際のAndroidビルドを使うAdvanced setupへ移行します。

## 対象

- Android Java/Kotlin：JDK23・SDK37.1/Build Tools36.0.0。OSS版と公式FCM版を独立DBで解析し、両方のソースを含めます（FCM設定は実プロジェクトへ接続できない合成のコンパイル専用値）。
- macOS Swift：Intel macOS 15上で swift test を実行してソース・テストを抽出します。
- Windows C#、JavaScript/TypeScript、Python、GitHub Actions：現在成功しているビルド不要モードを維持します。
- 全言語で既存のExtendedに相当するsecurity-extendedクエリを維持します。main push・PR・週次・手動で実行します。

PRはpull_requestで実行し、実アカウント・Firebase・署名Secretsは使用しません。配布物公開・ユーザーデータアクセス・Store提出は行いません。checkoutの認証情報は保存せず、既知の公式Action commitに固定しています。CodeQL actionのSHAは依存更新時に定期的に見直してください。

## 切替と確認

1. Advanced workflowと公開対象をレビューします。
2. GitHub設定のCodeQL default setupのみを解除します（既存のDependabot、secret scanning、push protection、有料プランは変更しません）。default setup有効中はAdvanced解析のSARIFアップロードが拒否されるため、同時運用しません。
3. .github/workflows/codeql.yml を署名コミットでmainへ反映し、実行結果を確認します。
4. 全7ジョブが成功し、6言語の結果（Java/KotlinはOSSとFCM別category）がGitHub Code scanningに登録されたことをAPIとtool statusで確認します。Kotlinの抽出ファイル数と警告も確認します。
5. 不成功時はエラーログを確認して修正し、直ちに切替を完了できない場合はAdvanced workflowの実行を停止して以前のdefault setup（extended・weekly・remote）を復元します。Kotlin未解析の問題が残ることは明記し、他言語のスキャンを停止したままにしません。

公式資料：
- https://docs.github.com/en/code-security/reference/code-scanning/troubleshoot-analysis-errors/kotlin-detected-in-no-build
- https://docs.github.com/en/code-security/how-tos/find-and-fix-code-vulnerabilities/configure-code-scanning/configuring-advanced-setup-for-code-scanning
- https://docs.github.com/en/code-security/reference/code-scanning/codeql/build-options-for-compiled-languages
- https://docs.github.com/en/code-security/reference/code-scanning/workflow-configuration-options
- https://codeql.github.com/docs/codeql-overview/supported-languages-and-frameworks/
