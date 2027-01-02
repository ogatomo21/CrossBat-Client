package net.ogatomo.crossbat

import android.content.*
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.unit.dp
import androidx.credentials.*
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.work.*
import com.google.android.libraries.identity.googleid.*
import kotlinx.coroutines.*
import org.json.*
import rikka.shizuku.Shizuku

class MainActivity:ComponentActivity(){
    private val permission=Shizuku.OnRequestPermissionResultListener{_,result->
        if(result==0)enableStats() else message="Shizukuの権限がありません"
    }
    private var uiResumed by mutableStateOf(false)
    private var ssidPermission by mutableStateOf(false)
    private var mobileDetailsPermission by mutableStateOf(false)
    private var notificationPermission by mutableStateOf(false)
    private var pendingNotificationGeneration:String?=null
    private val notificationRequest=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        notificationPermission=AutomationNotifications.canPost(this)
        val api=session
        val generation=pendingNotificationGeneration
        pendingNotificationGeneration=null
        if(granted && notificationPermission && generation!=null && api?.statsGeneration()==generation){
            updateAutomationSetting(api,true)
        }else if(!granted || !notificationPermission){
            message=if(Build.VERSION.SDK_INT>=33 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
                "Androidの通知設定からCrossBatの通知を許可してください。"
                else "通知を受け取るにはAndroidの通知許可が必要です。"
        }
    }
    private fun openNotificationSettings(){
        try{startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,packageName))}
        catch(_:Exception){message="Androidの設定からCrossBatの通知を許可してください。"}
    }
    private fun updateAutomationSetting(api:Api,enabled:Boolean){
        try{
            if(api.setAutomationNotifications(enabled)){
                api.schedule()
                if(enabled)lifecycleScope.launch(Dispatchers.IO){AutomationNotifications.poll(api)}
            }
        }
        catch(_:Exception){message="通知設定を保存できませんでした。もう一度お試しください。"}
    }
    private fun enableAutomationNotifications(api:Api){
        try{
            AutomationNotifications.prepareChannel(this)
            notificationPermission=AutomationNotifications.canPost(this)
            if(notificationPermission){
                updateAutomationSetting(api,true)
            }else if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                val preference=getPreferences(MODE_PRIVATE)
                val generation=api.statsGeneration()?:return
                fun launch(){
                    if(session?.statsGeneration()!=generation)return
                    pendingNotificationGeneration=generation
                    preference.edit().putBoolean("notificationPermissionRequested",true).apply()
                    notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                when{
                    shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)->
                        android.app.AlertDialog.Builder(this).setTitle("低残量通知の許可")
                            .setMessage("設定した端末のバッテリー残量が少なくなったとき、Androidの通知でお知らせします。")
                            .setPositiveButton("続行"){_,_->launch()}
                            .setNegativeButton("キャンセル",null).show()
                    preference.getBoolean("notificationPermissionRequested",false)->{
                        openNotificationSettings()
                        message="通知の許可後、もう一度通知を有効にしてください。"
                    }
                    else->launch()
                }
            }else{
                openNotificationSettings()
                message="通知の許可後、もう一度通知を有効にしてください。"
            }
        }catch(_:SecurityException){message="Androidの設定からCrossBatの通知を許可してください。"}
    }
    private fun requestSsidPermission(){
        requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION),731)
    }
    private fun requestMobileDetailsPermission(){
        requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE),732)
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==732){
            mobileDetailsPermission=MobileNetworkReader.permitted(this)
            if(!mobileDetailsPermission) message="SIMごとの通信情報を取得するには電話の使用許可が必要です。"
        }
        if(requestCode==731){
            ssidPermission=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
            if(!ssidPermission) message="SSIDを取得するには正確な位置情報へのアクセス許可が必要です。"
        }
    }
    private var powerSaver by mutableStateOf(false)
    private var batteryOptimizationExempt by mutableStateOf(false)
    private fun updatePowerStatus(){
        val power=getSystemService(PowerManager::class.java)
        powerSaver=power.isPowerSaveMode
        batteryOptimizationExempt=power.isIgnoringBatteryOptimizations(packageName)
    }
    private fun openAppBatterySettings(){
        // Open Android's own UI; the user decides whether to change the setting.
        val intents=listOf(
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",packageName,null)),
            Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(android.provider.Settings.ACTION_SETTINGS)
        )
        for(intent in intents){
            try{startActivity(intent);return}
            catch(_:ActivityNotFoundException){}
            catch(_:SecurityException){}
        }
        message="Androidの設定を開けませんでした。設定アプリからCrossBatのバッテリー使用量を確認してください。"
    }
    override fun onResume(){
        super.onResume()
        updatePowerStatus()
        uiResumed=true
        NetworkPolicy.foreground=true
        notificationPermission=AutomationNotifications.canPost(this)
        ssidPermission=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        mobileDetailsPermission=MobileNetworkReader.permitted(this)
    }
    override fun onPause(){
        NetworkPolicy.foreground=false
        uiResumed=false
        super.onPause()
    }
    private var message by mutableStateOf("")
    private var hasPlus by mutableStateOf(false)
    private var stats by mutableStateOf(false)
    private var session by mutableStateOf<Api?>(null)
    private fun enableStats(){
        val api=session?:return
        if(!hasPlus)return
        stats=true
        api.prefs.edit().putBoolean("stats",true).apply()
        api.schedule()
        message="電池統計の取得を予約しました"
    }
    override fun onDestroy(){
        Shizuku.removeRequestPermissionResultListener(permission)
        super.onDestroy()
    }
    @OptIn(ExperimentalMaterial3ExpressiveApi::class,ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Shizuku.addRequestPermissionResultListener(permission)
        setContent {
            val dark=isSystemInDarkTheme()
            val colors=if(Build.VERSION.SDK_INT>=31){
                if(dark)dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            }else if(dark)darkColorScheme(primary=androidx.compose.ui.graphics.Color(0xFFA0E68B),onPrimary=androidx.compose.ui.graphics.Color(0xFF183C10),primaryContainer=androidx.compose.ui.graphics.Color(0xFF2B511F),onPrimaryContainer=androidx.compose.ui.graphics.Color(0xFFC2F5B3)) else lightColorScheme(primary=androidx.compose.ui.graphics.Color(0xFF276B20),onPrimary=androidx.compose.ui.graphics.Color.White,primaryContainer=androidx.compose.ui.graphics.Color(0xFFC9F6B8),onPrimaryContainer=androidx.compose.ui.graphics.Color(0xFF133D0D))
            val type=remember {
                val plex=FontFamily(Font(R.font.plex_regular), Font(R.font.plex_semibold,FontWeight.SemiBold))
                val base=Typography()
                base.copy(
                    displayLarge=base.displayLarge.copy(fontFamily=plex),
                    displayMedium=base.displayMedium.copy(fontFamily=plex),
                    displaySmall=base.displaySmall.copy(fontFamily=plex),
                    headlineLarge=base.headlineLarge.copy(fontFamily=plex),
                    headlineMedium=base.headlineMedium.copy(fontFamily=plex),
                    headlineSmall=base.headlineSmall.copy(fontFamily=plex),
                    titleLarge=base.titleLarge.copy(fontFamily=plex),
                    titleMedium=base.titleMedium.copy(fontFamily=plex),
                    titleSmall=base.titleSmall.copy(fontFamily=plex),
                    bodyLarge=base.bodyLarge.copy(fontFamily=plex),
                    bodyMedium=base.bodyMedium.copy(fontFamily=plex),
                    bodySmall=base.bodySmall.copy(fontFamily=plex),
                    labelLarge=base.labelLarge.copy(fontFamily=plex),
                    labelMedium=base.labelMedium.copy(fontFamily=plex),
                    labelSmall=base.labelSmall.copy(fontFamily=plex),
                )
            }
            MaterialExpressiveTheme(colorScheme=colors,typography=type){
                val options=mapOf("level" to "バッテリー残量","status" to "充電状態","plugged" to "外部電源","temperatureC" to "バッテリー温度","wifi" to "Wi-Fiの接続状況・電波強度","cell" to "モバイル通信の接続状況・電波強度")
                var fields by remember{mutableStateOf(emptySet<String>())}
                var editing by remember{mutableStateOf(false)}
                var name by remember{mutableStateOf(Build.MODEL)}
                var email by remember{mutableStateOf("")}
                var linked by remember{mutableStateOf<String?>(null)}
                var devices by remember{mutableStateOf(emptyList<JSONObject>())}
                var sync by remember{mutableStateOf(false)}
                var busy by remember{mutableStateOf(false)}
                var selected by remember{mutableStateOf<JSONObject?>(null)}
                var section by rememberSaveable { mutableIntStateOf(0) }
                val onboardingPrefs=remember { getPreferences(MODE_PRIVATE) }
                var powerGuideSeen by remember { mutableStateOf(onboardingPrefs.getBoolean("batteryGuideSeenV1",false)) }
                fun finishPowerGuide(){
                    onboardingPrefs.edit().putBoolean("batteryGuideSeenV1",true).apply()
                    powerGuideSeen=true
                }
                LaunchedEffect(session,linked,sync,batteryOptimizationExempt,uiResumed){
                    if(uiResumed && linked!=null && sync && batteryOptimizationExempt && !powerGuideSeen) finishPowerGuide()
                }
                val welcomeList = rememberLazyListState()
                val dashboardList = rememberLazyListState()
                val settingsList = rememberLazyListState()
                val scope=rememberCoroutineScope()
                val statsWorkManager=remember { WorkManager.getInstance(applicationContext) }
                val manualStatsFlow=remember { statsWorkManager.getWorkInfosForUniqueWorkFlow(StatsWork.MANUAL_NAME) }
                val manualStatsWorks by manualStatsFlow.collectAsState(initial=emptyList())
                val manualStatsBusy=manualStatsWorks.any{!it.state.isFinished}
                var statsStatus by remember(session) { mutableStateOf(session?.prefs?.getString("statsMessage",null)) }
                var statsLast by remember(session) { mutableLongStateOf(session?.prefs?.getLong("lastStats",0)?:0L) }
                var mobileDetailsEnabled by remember(session){mutableStateOf(session?.prefs?.getBoolean("sendMobileDetails",false)?:false)}
                var ssidEnabled by remember(session) { mutableStateOf(session?.prefs?.getBoolean("sendSsid",false)?:false) }
                var automationNotifications by remember(session) { mutableStateOf(session?.prefs?.getBoolean(AutomationNotifications.ENABLED,false)?:false) }
                var reportLast by remember(session) { mutableLongStateOf(session?.prefs?.getLong("lastReportAck",0)?:0L) }
                DisposableEffect(session){
                    val prefs=session?.prefs
                    val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
                        if(key==null||key==AutomationNotifications.ENABLED)automationNotifications=prefs?.getBoolean(AutomationNotifications.ENABLED,false)?:false
                        if(key==null||key=="lastReportAck") reportLast=prefs?.getLong("lastReportAck",0)?:0L
                        if(key==null||key=="statsMessage"||key=="lastStats"){
                            statsStatus=prefs?.getString("statsMessage",null)
                            statsLast=prefs?.getLong("lastStats",0)?:0L
                        }
                    }
                    prefs?.registerOnSharedPreferenceChangeListener(listener)
                    onDispose { prefs?.unregisterOnSharedPreferenceChangeListener(listener) }
                }
                var update by remember { mutableStateOf<ReleaseUpdatePolicy.Release?>(null) }
                var updateBusy by remember { mutableStateOf(false) }
                var updateText by remember { mutableStateOf("") }
                val installerRevision by UpdateInstallCallbacks.revision.collectAsState()
                val installerState=remember(installerRevision,uiResumed,updateBusy){
                    runCatching{UpdateInstallCallbacks.status(applicationContext)}.getOrDefault(UpdateInstallState.FAILED)
                }
                val installActive=installerState in listOf(UpdateInstallState.WAITING,UpdateInstallState.READY,UpdateInstallState.OPENED)
                fun openInstallerConfirmation(allowOpened:Boolean=false){
                    try{
                        val intent=UpdateInstallCallbacks.confirmationIntent(applicationContext,allowOpened)
                            ?:throw java.io.IOException("Confirmation unavailable")
                        startActivity(intent)
                        updateText="Androidの確認画面でインストールを進めてください"
                    }catch(e:Exception){
                        val diag=UpdateDiagnostic.from(e,UpdatePhase.INSTALLER)
                        android.util.Log.w("CrossBatUpdate",diag.log)
                        updateText="確認画面を開けませんでした。もう一度開くか、更新を取り消してください。"
                    }
                }
                LaunchedEffect(installerState,uiResumed,updateBusy){
                    // The callback never launches UI. Only a resumed Activity may do so.
                    if(!uiResumed||updateBusy)return@LaunchedEffect
                    when(installerState){
                        UpdateInstallState.READY->openInstallerConfirmation()
                        UpdateInstallState.WAITING->updateText="Androidのインストール確認を待っています"
                        UpdateInstallState.OPENED->updateText="Androidの確認画面でインストールを進めてください"
                        UpdateInstallState.SUCCESS->updateText="更新が完了しました"
                        UpdateInstallState.CANCELLED->updateText="更新を取り消しました"
                        UpdateInstallState.FAILED->updateText="インストールに失敗しました。もう一度更新を確認してください。"
                        else->Unit
                    }
                }
                fun checkUpdate(manual:Boolean){
                    if(updateBusy)return
                    updateBusy=true
                    scope.launch{
                        try{
                            update=withContext(Dispatchers.IO){AppUpdates.check(manual)}
                            updateText=if(update==null&&manual)"最新版です" else ""
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){
                            val diag=UpdateDiagnostic.from(e,UpdatePhase.METADATA)
                            android.util.Log.w("CrossBatUpdate",diag.log)
                            if(manual)updateText=diag.message
                        }
                        finally{updateBusy=false}
                    }
                }
                fun installUpdate(){
                    val release=update?:return
                    if(updateBusy||installActive)return
                    if(!packageManager.canRequestPackageInstalls()){
                        try{
                            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+packageName)))
                            updateText="このアプリからのインストールを許可してから、もう一度更新してください。"
                        }catch(_:Exception){updateText="Androidの設定からインストールを許可してください"}
                        return
                    }
                    updateBusy=true;updateText="更新をダウンロードしています…"
                    scope.launch{
                        try{
                            val job=coroutineContext[Job]
                            withContext(Dispatchers.IO){AppUpdates.prepareInstaller(applicationContext,release){job?.ensureActive()}}
                            updateText="Androidのインストール確認を待っています"
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){
                            val diag=UpdateDiagnostic.from(e,UpdatePhase.INSTALLER)
                            android.util.Log.w("CrossBatUpdate",diag.log)
                            updateText=diag.message
                        }
                        finally{updateBusy=false}
                    }
                }
                LaunchedEffect(Unit){checkUpdate(false)}

                fun clear(){
                    session?.logout()
                    session?.schedule()
                    section=0;editing=false;fields=emptySet<String>();session=null;devices=emptyList();linked=null;email="";stats=false;sync=false;selected=null
                }
                fun runAction(block:suspend ()->Unit){
                    if(busy)return
                    if(session?.valid()==false){clear();message="もう一度ログインしてください";return}
                    busy=true;message=""
                    scope.launch{
                        try{block()}
                        catch(e:CancellationException){throw e}
                        catch(e:GetCredentialCancellationException){message="ログインをキャンセルしました"}
                        catch(e:java.security.GeneralSecurityException){message="端末内の暗号化データを読み書きできませんでした"}
                        catch(e:ApiError){
                            if(e.status==401)clear()
                            message=when(e.status){
                                401->"もう一度ログインしてください"
                                402->{hasPlus=false; "電池統計にはPlusライセンスが必要です"}
                                403->"アカウントまたは端末のアクセス権を確認してください"
                                else->"サーバーに接続できません（${e.status}）"
                            }
                        }catch(e:Exception){if(session?.valid()==false){clear();message="もう一度ログインしてください"}else message="接続先、Googleアカウント、通信状態を確認してください"}
                        finally{busy=false}
                    }
                }
                suspend fun refresh(upload:Boolean,dueOnly:Boolean=false){
                    if(session?.valid()==false){clear();message="もう一度ログインしてください";return}
                    val api=session?:return
                    // Save the requested sample before checking the network;
                    // an offline manual refresh can then be retried by WorkManager.
                    if(upload)api.schedule()
                    if(upload&&api.prefs.getBoolean("sync",false))withContext(Dispatchers.IO){api.send(dueOnly=dueOnly)}
                    val me=withContext(Dispatchers.IO){JSONObject(api.request("me"))}
                    email=me.getString("email")
                    hasPlus=me.hasPlus()
                    linked=if(me.isNull("device"))null else me.getString("device")
                    val wasSync=api.prefs.getBoolean("sync",false)
                    val hadStats=api.prefs.getBoolean("stats",false)
                    if(linked==null){if(editing)fields=emptySet();editing=false;api.resetQueue()}
                    if(linked==null)api.prefs.edit().putBoolean("sync",false).putBoolean("stats",false).apply()
                    sync=api.prefs.getBoolean("sync",false)
                    stats=hasPlus&&api.prefs.getBoolean("stats",false)
                    if(!hasPlus)api.prefs.edit().putBoolean("stats",false).apply()
                    if(wasSync!=sync || hadStats!=stats)api.schedule()
                    devices=withContext(Dispatchers.IO){
                        val list=JSONArray(api.request("devices"))
                        List(list.length()){list.getJSONObject(it)}
                    }
                    scope.launch(Dispatchers.IO){AutomationNotifications.poll(api)}
                    message="更新しました　"+DateFormat.format("HH:mm",System.currentTimeMillis())
                }
                fun login()=runAction{
                    val api=Api(applicationContext,PUBLIC)
                    val credentials=run {
                        val (id,nonce)=withContext(Dispatchers.IO){
                            JSONObject(api.request("config")).getString("googleClientId") to JSONObject(api.request("auth/challenge",JSONObject())).getString("nonce")
                        }
                        val option=GetSignInWithGoogleOption.Builder(id).setNonce(nonce).build()
                        val request=GetCredentialRequest.Builder().addCredentialOption(option).build()
                        val result=try{CredentialManager.create(this@MainActivity).getCredential(this@MainActivity,request)}
                            catch(e:NoCredentialException){message="端末にGoogleアカウントを追加してください";return@runAction}
                        GoogleIdTokenCredential.createFrom(result.credential.data).idToken
                    }
                    session=withContext(Dispatchers.IO){
                        val result=api.request("auth/google",JSONObject().put("client","android").put("credential",credentials))
                        api.save(JSONObject(result).getString("token"))
                        Api.current(applicationContext)
                    }
                    refresh(false)
                }
                fun register(id:String?)=runAction{
                    val api=session!!
                    withContext(Dispatchers.IO){
                        if(id==null)api.request("devices",JSONObject().put("name",name.trim()).put("fields",JSONArray(fields)))
                        else api.request("devices/$id/connect",JSONObject())
                    }
                    val saved=withContext(Dispatchers.IO){JSONObject(api.request("me")).getJSONArray("fields")}
                    api.resetQueue()
                    api.prefs.edit().putStringSet("fields",List(saved.length()){saved.getString(it)}.toSet()).putBoolean("sync",true).apply()
                    refresh(true)
                    if(linked != null) section = 0
                }
                LaunchedEffect(Unit){
                    runAction{
                        session=withContext(Dispatchers.IO){
                            Api.current(applicationContext)?.let{saved->
                                if(saved.host==PUBLIC)saved else {
                                    // Never move a development token or pending data to the public service.
                                    saved.logout()
                                    saved.schedule()
                                    null
                                }
                            }
                        }
                        session?.let{refresh(true)}
                    }
                }
                // The dashboard refresh is only useful while its Activity is
                // visible. WorkManager owns background sampling and retries.
                LaunchedEffect(session,uiResumed){
                    if(session!=null && uiResumed){
                        delay(1000)
                        while(uiResumed && session!=null){
                            updatePowerStatus()
                            if(busy){delay(1000);continue}
                            runAction{
                                val current=session?:return@runAction
                                val due=current.prefs.getBoolean("sync",false) &&
                                    SyncPolicy.captureDue(current.prefs.getLong("lastCapture",0),System.currentTimeMillis())
                                refresh(due,dueOnly=true)
                            }
                            delay(if(powerSaver)180_000L else 120_000L)
                        }
                    }
                }
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Image(painterResource(R.drawable.crossbat), null, Modifier.size(32.dp))
                                    Text(if(session != null) if(section == 0) "端末" else "設定" else "CrossBat", style = type.titleLarge, fontWeight = FontWeight.SemiBold)
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface)
                        )
                    },
                    bottomBar = {
                        if(session != null) NavigationBar(containerColor = colors.surfaceContainer) {
                            NavigationBarItem(
                                selected = section == 0,
                                onClick = { section = 0 },
                                icon = { Icon(painterResource(R.drawable.ic_devices), null) },
                                label = { Text("端末") }
                            )
                            NavigationBarItem(
                                selected = section == 1,
                                onClick = { section = 1 },
                                icon = { Icon(painterResource(R.drawable.ic_settings), null) },
                                label = { Text("設定") }
                            )
                        }
                    }
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
                        LazyColumn(
                            Modifier.widthIn(max = 720.dp).fillMaxSize(),
                            state = if(session == null) welcomeList else if(section == 0) dashboardList else settingsList,
                            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if(busy || message.isNotBlank()) item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.large,
                                    color = colors.surfaceContainerLow
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if(busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            ContainedLoadingIndicator(Modifier.size(28.dp))
                                            Text("処理中…", style = type.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                        }
                                        if(message.isNotBlank()) Text(message, style = type.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                    }
                                }
                            }
                            val api = session
                            if(api == null) {
                                item { Welcome(busy) { login() } }
                            } else if(section == 0) {
                                item {
                                    val low = devices.count(::isLowBattery)
                                    val canShowLow = devices.any{fieldVisible(it,"level") && fieldVisible(it,"status")}
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                            Text("登録端末 ${devices.size}台", style = type.titleLarge,
                                                fontWeight = FontWeight.SemiBold, modifier=Modifier.semantics { heading() })
                                            if(canShowLow) Text(if(low>0)"充電推奨 ${low}台" else "充電が必要な端末はありません",
                                                style=type.bodyMedium,color=if(low>0)colors.error else colors.onSurfaceVariant)
                                        }
                                        FilledTonalIconButton(onClick = { runAction { refresh(true) } }, enabled = !busy,
                                            modifier=Modifier.size(48.dp)) {
                                            Icon(painterResource(R.drawable.ic_refresh), "今すぐ更新")
                                        }
                                    }
                                }
                                if(linked == null) item {
                                    SettingsPanel("この端末を追加") {
                                        Text("この端末の送信設定を選択してください。", style = type.bodyMedium, color = colors.onSurfaceVariant)
                                        Button({ section = 1 }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) { Text("端末を登録する") }
                                    }
                                }
                                if(update != null) item {
                                    SettingsPanel("新しいバージョンがあります", emphasized = true) {
                                        Text("v" + update!!.version + " が利用できます。", style = type.bodyMedium)
                                        FilledTonalButton({ section = 1 }, Modifier.fillMaxWidth()) { Text("更新の詳細") }
                                    }
                                }
                                if(devices.isEmpty()) item {
                                    SettingsPanel("まだ端末がありません") {
                                        Text("端末を登録すると、ここに残量と充電状況が表示されます。", style = type.bodyMedium, color = colors.onSurfaceVariant)
                                    }
                                }
                                items(prioritizeOwnDevice(devices, linked) { it.getString("id") }, key = { it.getString("id") }) { d ->
                                    DashboardDeviceCard(d, linked == d.optString("id"), linked == null && d.optString("kind") == "android", busy,
                                        onSelect = { selected = d }, onReconnect = { register(d.getString("id")) })
                                }
                            } else {
                                item { SectionTitle("端末と同期") }
                                if(linked == null || editing) item {
                                    SettingsPanel(if(linked == null) "この端末を登録" else "送信項目の編集") {
                                        if(linked == null) {
                                            Text("端末一覧に表示する名前と、同期する情報を選んでください。", style = type.bodyMedium, color = colors.onSurfaceVariant)
                                            OutlinedTextField(name, { name = it.take(64) }, label = { Text("この端末の名前") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                        }
                                        Text("送信する項目（${fields.size}件選択中）", style = type.titleSmall)
                                        if(fields.isEmpty()) Text("1つ以上選んでください", style = type.bodySmall, color = colors.onSurfaceVariant)
                                        options.forEach { (field, title) ->
                                            val checked = field in fields
                                            Surface(modifier = Modifier.fillMaxWidth().toggleable(checked, enabled = !busy, role = Role.Checkbox) { on ->
                                                fields = if(on) fields + field else fields - field
                                            }, shape = MaterialTheme.shapes.medium, color = if(checked) colors.primaryContainer else colors.surfaceContainerLow,
                                                contentColor = if(checked) colors.onPrimaryContainer else colors.onSurface) {
                                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    Checkbox(checked, null, enabled = !busy)
                                                    Text(title, style = type.bodyMedium)
                                                }
                                            }
                                        }
                                        if(editing) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button({ runAction {
                                                    withContext(Dispatchers.IO) { api.request("devices/$linked/fields", JSONObject().put("fields", JSONArray(fields))) }
                                                    editing = false
                                                    refresh(true)
                                                } }, Modifier.weight(1f), enabled = !busy && fields.isNotEmpty()) { Text("保存") }
                                                OutlinedButton({ editing = false }, enabled = !busy) { Text("キャンセル") }
                                            }
                                        } else Button({ register(null) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                            enabled = !busy && name.isNotBlank() && fields.isNotEmpty()) { Text("この端末を登録して同期") }
                                    }
                                } else item {
                                    SettingsPanel("この端末の同期") {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("バックグラウンド同期", style = type.titleMedium)
                                                Text(if(sync) "有効" else "停止中", style = type.bodySmall, color = colors.onSurfaceVariant)
                                            }
                                            Switch(sync, { on ->
                                                sync = on; api.prefs.edit().putBoolean("sync", on).apply(); api.schedule()
                                                if(on) runAction { refresh(true) }
                                            }, modifier=Modifier.semantics{contentDescription="バックグラウンド同期"}, enabled = !busy)
                                        }
                                        if(sync) {
                                            Text("通常は15分ごと・Androidの実行条件により遅れる場合があります。", style = type.bodySmall, color = colors.onSurfaceVariant)
                                            Text(if(reportLast>0) "最終送信成功　"+DateFormat.format("MM/dd HH:mm",reportLast) else "最終送信成功時刻はまだ記録されていません", style = type.bodySmall, modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
                                            Text(
                                                if(batteryOptimizationExempt) "電池の最適化：対象外" else "電池の最適化：有効（同期が遅れる場合があります）",
                                                style=type.bodySmall,color=colors.onSurfaceVariant
                                            )
                                            OutlinedButton({openAppBatterySettings()},Modifier.fillMaxWidth()){
                                                Text("アプリのバッテリー設定を開く")
                                            }
                                            if(powerSaver){
                                                Text("バッテリーセーバーがオンのため、自動同期が遅れる場合があります。", style=type.bodyMedium, color=colors.error)
                                                OutlinedButton({
                                                    try{startActivity(Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS))}
                                                    catch(_:Exception){startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))}
                                                },Modifier.fillMaxWidth()){Text("省電力設定を開く")}
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("接続中のWi-Fi名（SSID）を送信",style=type.titleMedium)
                                                Text("Wi-Fiの送信項目が有効な場合のみ。位置の推測につながる情報です。初期設定はオフ。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                            }
                                            Switch(ssidEnabled,{ on ->
                                                if(api.setSsidEnabled(on)){
                                                    ssidEnabled=on
                                                    if(on&&!ssidPermission)requestSsidPermission()
                                                }
                                            },modifier=Modifier.semantics{contentDescription="接続中のWi-Fi名（SSID）を送信"},enabled=!busy)
                                        }
                                        if(ssidEnabled){
                                            Text("アプリを表示中、正確な位置情報の使用許可と端末の位置情報が有効な場合だけ取得します。圏外・権限不足・バックグラウンドでは送信しません。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                            if(!ssidPermission) OutlinedButton({requestSsidPermission()},Modifier.fillMaxWidth()){Text("SSID取得の許可を設定")}
                                        }
                                        HorizontalDivider()
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                            Column(Modifier.weight(1f)){
                                                Text("SIMごとの通信情報を送信",style=type.titleMedium)
                                                Text("通信項目が有効な場合だけ。接続先・通信方式・電波を送信します。電話番号やSIM識別子は送りません。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                            }
                                            Switch(mobileDetailsEnabled,{on->
                                                if(api.setMobileDetailsEnabled(on)){
                                                    mobileDetailsEnabled=on
                                                    if(on&&!mobileDetailsPermission)requestMobileDetailsPermission()
                                                }
                                            },modifier=Modifier.semantics{contentDescription="SIMごとの通信情報を送信"},enabled=!busy)
                                        }
                                        if(mobileDetailsEnabled){
                                            Text("アプリ表示中に取得できた情報だけ送信します。電話の使用許可が必要です。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                            if(!mobileDetailsPermission) OutlinedButton({requestMobileDetailsPermission()},Modifier.fillMaxWidth(),enabled=!busy){Text("電話の使用許可を設定")}
                                        }
                                        FilledTonalButton({ runAction {
                                            val saved = withContext(Dispatchers.IO) { JSONObject(api.request("me")).getJSONArray("fields") }
                                            fields = List(saved.length()) { saved.getString(it) }.toSet()
                                            editing = true
                                        } }, Modifier.fillMaxWidth(), enabled = !busy) { Text("送信項目を変更") }
                                    }
                                }
                                item { SectionTitle("通知") }
                                item {
                                    SettingsPanel("バッテリー残量通知") {
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("低残量通知を受け取る",style=type.titleMedium)
                                                Text("Webのオートメーションで、このアカウントの端末ごとに通知する残量を設定します。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                            }
                                            Switch(automationNotifications,{on->
                                                if(on)enableAutomationNotifications(api)
                                                else updateAutomationSetting(api,false)
                                            },modifier=Modifier.semantics{contentDescription="低残量通知を受け取る"},enabled=!busy)
                                        }
                                        if(FcmTransport.available)Text("公式版では通知を許可するとGoogleのプッシュ通知を利用できます。測定値・端末名はGoogleへ送らず、通知内容はCrossBatから取得します。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                        if(!notificationPermission){
                                            Text("Androidの通知許可が必要です。",style=type.bodyMedium,color=colors.error)
                                            OutlinedButton({openNotificationSettings()},Modifier.fillMaxWidth()){Text("通知の設定を開く")}
                                        }
                                        if(automationNotifications)Text("確認は通常15分ごとです。省電力設定や通信状態によって遅れる場合があります。送信を停止していても通知は確認します。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                    }
                                }
                                if(linked != null && sync && hasPlus && !editing) item {
                                    SettingsPanel("電池統計") {
                                        Text("Shizukuを使い、1日1回、画面点灯時間と推定消費量の集計値を送信します。", style = type.bodyMedium, color = colors.onSurfaceVariant)
                                        FilledTonalButton({
                                            if(stats) {
                                                stats = false; api.prefs.edit().putBoolean("stats", false).apply(); api.schedule()
                                            } else runAction {
                                                withContext(Dispatchers.IO) { api.request("devices/$linked/battery-stats") }
                                                if(!Shizuku.pingBinder()) message = "Shizukuを起動してください"
                                                else if(Shizuku.checkSelfPermission() == 0) enableStats()
                                                else Shizuku.requestPermission(42)
                                            }
                                        }, Modifier.fillMaxWidth(), enabled = !busy) { Text(if(stats) "電池統計を停止" else "電池統計を有効にする") }
                                        if(stats) {
                                            Button({ runAction {
                                                if(!Shizuku.pingBinder()) { message="Shizukuを起動してください"; return@runAction }
                                                if(Shizuku.checkSelfPermission()!=0) { message="Shizukuの許可済みアプリからCrossBatに権限を付与してください"; return@runAction }
                                                linked?.let { api.syncStatsNow(it) }
                                            } }, Modifier.fillMaxWidth().heightIn(min=48.dp), enabled=!busy && !manualStatsBusy) {
                                                Text(if(manualStatsBusy) "電池統計を同期中…" else "電池統計を今すぐ同期")
                                            }
                                            if(manualStatsBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                            Text(statsStatus ?: "初回の収集を待っています", style = type.bodyMedium, modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
                                            if(statsLast > 0) Text("最終取得　" + DateFormat.format("MM/dd HH:mm", statsLast), style = type.bodySmall, color = colors.onSurfaceVariant)
                                        }
                                    }
                                }
                                item { SectionTitle("アカウントとアプリ") }
                                item {
                                    SettingsPanel("アカウント") {
                                        Text(email.ifBlank { "ログイン中" }, style = type.bodyLarge, modifier = Modifier.fillMaxWidth())
                                        OutlinedButton({ runAction { try { withContext(Dispatchers.IO) { api.request("auth/logout", JSONObject()) } } finally { clear() } } },
                                            Modifier.fillMaxWidth(), enabled = !busy) { Text("ログアウト") }
                                    }
                                }
                            }
                            if(api == null || section == 1) item {
                                SettingsPanel("アプリの更新", emphasized = update != null) {
                                    Text("バージョン " + BuildConfig.VERSION_NAME, style = type.bodyMedium, color = colors.onSurfaceVariant)
                                    update?.let { release ->
                                        Text("v" + release.version + " が利用できます", style = type.titleMedium)
                                        Button({ installUpdate() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !updateBusy && !installActive) { Text("ダウンロードして更新") }
                                    }
                                    if(installerState==UpdateInstallState.READY||installerState==UpdateInstallState.OPENED)
                                        Button({openInstallerConfirmation(true)},Modifier.fillMaxWidth(),enabled=!updateBusy){Text("インストール確認画面を開く")}
                                    if(installActive) OutlinedButton({
                                        if(!updateBusy)scope.launch{
                                            updateBusy=true
                                            try{withContext(Dispatchers.IO){UpdateInstallCallbacks.cancel(applicationContext)}}
                                            catch(e:Exception){ updateText="更新を取り消せませんでした" }
                                            finally{updateBusy=false}
                                        }
                                    },Modifier.fillMaxWidth(),enabled=!updateBusy){Text("更新を取り消す")}
                                    if(updateBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    OutlinedButton({ checkUpdate(true) }, Modifier.fillMaxWidth(), enabled = !updateBusy) { Text("アプリの更新を確認") }
                                    if(updateText.isNotBlank()) Text(updateText, style = type.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                }
                            }
                        }
                    }
                }

                if(uiResumed && SyncPolicy.showPowerGuide(linked!=null,sync,powerGuideSeen,batteryOptimizationExempt)){
                    AlertDialog(
                        onDismissRequest={finishPowerGuide()},
                        title={Text("バックグラウンド同期の設定")},
                        text={
                            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Text("画面を閉じていてもバッテリー残量を送信できるように、CrossBatの電池の最適化を解除することをおすすめします。")
                                Text("アプリ情報 → バッテリー使用量 → バックグラウンドでの使用を許可 → 制限なし",style=type.bodyMedium,fontWeight=FontWeight.SemiBold)
                                Text("表示名はAndroidのバージョンや機種によって異なります。解除すると電池の消費が増える場合があります。15分ごとの送信を保証するものではありません。",style=type.bodySmall,color=colors.onSurfaceVariant)
                                if(powerSaver) Text("端末のバッテリーセーバーがオンの場合も同期が遅れることがあります。",style=type.bodySmall,color=colors.error)
                            }
                        },
                        confirmButton={Button({openAppBatterySettings()}){Text("設定を開く")}},
                        dismissButton={TextButton({finishPowerGuide()}){Text("後で")}}
                    )
                }

                selected?.let{original->
                    val d=devices.firstOrNull{it.optString("id")==original.optString("id")}?:return@let
                    ModalBottomSheet(onDismissRequest={selected=null}){
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp).padding(bottom=24.dp),
                            verticalArrangement=Arrangement.spacedBy(14.dp)
                        ){
                            Text(platformLabel(d),style=type.labelLarge,color=colors.onSurfaceVariant)
                            Text(d.optString("name"),style=type.headlineSmall)
                            d.optJSONObject("deviceInfo")?.let{info->
                                for((key,label) in listOf("manufacturer" to "メーカー","model" to "機種","osVersion" to "OSバージョン")){
                                    val value=NetworkPolicy.metadataValue(info.optString(key,""))
                                    if(value!=null)DetailMetric(label,value)
                                }
                            }
                            DashboardBattery(d)
                            Text(deviceFreshness(d),style=type.bodyMedium,color=colors.onSurfaceVariant)
                            if(fieldVisible(d,"temperatureC")){
                                DetailMetric("バッテリー温度",d.optDouble("temperatureC").takeIf{it.isFinite()}?.let{"$it ℃"}?:"不明")
                            }
                            if(fieldVisible(d,"plugged")){
                                DetailMetric("外部電源",when(d.optInt("plugged",-1)){1->"接続中";0->"未接続";else->"不明"})
                            }
                            if(fieldVisible(d,"wifi")){
                                DetailMetric("Wi-Fi",networkLabel(d,"wifi",3))
                                val info=d.optJSONObject("networkInfo")
                                val ssid=info?.optString("ssid","")?.takeIf{
                                    info.opt("wifiConnected")==true && NetworkPolicy.normalizeSsid("\""+it+"\"")!=null
                                }
                                if(ssid!=null)SignalMetric("SSID",ssid,d.optInt("wifi",-1),true)
                            }
                            if(fieldVisible(d,"cell")){
                                DetailMetric("モバイル通信",networkLabel(d,"cell",4))
                                val networks=d.optJSONObject("networkInfo")?.optJSONArray("mobileNetworks")
                                if(networks!=null){
                                    for(index in 0 until minOf(networks.length(),2)){
                                        val net=networks.optJSONObject(index)?:continue
                                        val slot=net.optInt("slot",-1).takeIf{it in 1..2}?:continue
                                        val carrier=MobileNetworkPolicy.carrier(net.optString("carrier","")) ?: "接続先不明"
                                        val state=when(net.opt("inService") as? Boolean){true->"圏内";false->"圏外・未登録";null->"状態不明"}
                                        val technology=net.optString("technology","").takeIf{it in setOf("5G","5G+","4G+","4G","3G","2G","1x")}
                                        val detail=listOfNotNull(carrier,technology,state).joinToString(" · ")
                                        SignalMetric("SIM $slot",detail,net.optInt("signalLevel",-1),false)
                                    }
                                }
                            }
                            Button(
                                {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(PUBLIC+"/devices/"+d.getString("id"))))},
                                Modifier.fillMaxWidth().heightIn(min=48.dp)
                            ){Text("Webで履歴を見る")}
                            TextButton({selected=null},Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("閉じる")}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPanel(title: String, emphasized: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if(emphasized) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if(emphasized) colors.onPrimaryContainer else colors.onSurface
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SectionTitle(title:String){
    Text(title,Modifier.padding(start=4.dp,top=10.dp,bottom=2.dp).semantics{heading()},
        style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.SemiBold)
}

private fun batteryLevel(d:JSONObject)=d.optInt("level",-1).takeIf{fieldVisible(d,"level") && it in 0..100}

private fun isLowBattery(d:JSONObject):Boolean{
    val measured=d.optLong("measured",0)
    return fieldVisible(d,"status") && batteryLevel(d)?.let{it<=20}==true &&
        measured>0 && System.currentTimeMillis()-measured<=3600000 &&
        d.optString("status")=="discharging"
}

private fun deviceFreshness(d:JSONObject):String{
    val stamp=d.optLong("measured",0)
    if(stamp<=0)return if((d.optJSONArray("fields")?.length()?:0)>0)"受信待ち" else "登録待ち"
    val time=DateFormat.format("MM/dd HH:mm",stamp)
    return if(System.currentTimeMillis()-stamp>3600000)"最終受信 $time（1時間以上前）" else "最終受信 $time"
}

private fun platformLabel(d:JSONObject)=when(d.optString("kind")){
    "android"->"Android"
    "windows"->"Windows"
    "webhook"->"Webhook"
    "ios"->"iOS"
    else->d.optString("kind").ifBlank{"端末"}
}

private fun batteryStatus(d:JSONObject)=when(d.optString("status")){
    "charging"->"充電中"
    "full"->"満充電"
    "not_charging"->"充電停止中"
    "discharging"->"放電中"
    else->"状態不明"
}

private fun fieldVisible(d:JSONObject,field:String):Boolean{
    val fields=d.optJSONArray("fields")?:return false
    return NetworkPolicy.fieldSelected((0 until fields.length()).map{fields.optString(it)}.toSet(),field)
}

private fun networkLabel(d:JSONObject,field:String,max:Int):String{
    val info=d.optJSONObject("networkInfo")
    val state=info?.opt(if(field=="wifi")"wifiConnected" else "mobileConnected")
    val signal=signalLabel(d,field,max)
    return when(state){
        true->if(signal=="不明" || signal=="未接続" || signal=="非対応") "接続中" else "接続中 ・ $signal"
        false->"未接続"
        else->if(signal=="不明")"不明" else "接続状況不明 ・ $signal"
    }
}

private fun signalLabel(d:JSONObject,field:String,max:Int):String{
    if(d.isNull(field))return "不明"
    val level=d.optInt(field,-2)
    return when{
        level==-1->"非対応"
        level==0->"未接続"
        level in 1..max->"$level / $max"
        else->"不明"
    }
}

@Composable
private fun DashboardDeviceCard(d:JSONObject,own:Boolean,canReconnect:Boolean,busy:Boolean,onSelect:()->Unit,onReconnect:()->Unit){
    val colors=MaterialTheme.colorScheme
    val low=isLowBattery(d)
    val container=if(low) colors.errorContainer else if(own) colors.secondaryContainer else colors.surfaceContainerLow
    val content=if(low) colors.onErrorContainer else if(own) colors.onSecondaryContainer else colors.onSurface
    Card(onClick=onSelect,modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,
        colors=CardDefaults.cardColors(containerColor=container,contentColor=content)){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    Text(platformLabel(d)+if(own)" · この端末" else "",style=MaterialTheme.typography.labelMedium)
                    Text(d.optString("name"),style=MaterialTheme.typography.titleLarge,
                        fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(fieldVisible(d,"status")) Text(batteryStatus(d),style=MaterialTheme.typography.bodyMedium)
                }
                if(fieldVisible(d,"level"))Text(batteryLevel(d)?.let{"$it%"}?:"不明",
                    style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.SemiBold)
            }
            batteryLevel(d)?.let{level->
                LinearProgressIndicator(progress={level/100f},modifier=Modifier.fillMaxWidth().height(8.dp),
                    color=if(low)colors.error else colors.primary)
            }
            if(fieldVisible(d,"wifi"))Text("Wi-Fi　"+networkLabel(d,"wifi",3),style=MaterialTheme.typography.bodySmall)
            if(fieldVisible(d,"cell"))Text("モバイル通信　"+networkLabel(d,"cell",4),style=MaterialTheme.typography.bodySmall)
            if(low)Text("充電をおすすめします",style=MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(deviceFreshness(d),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                Text("詳細 ›",style=MaterialTheme.typography.labelLarge)
            }
            if(canReconnect)TextButton(onReconnect,enabled=!busy,modifier=Modifier.heightIn(min=48.dp)){Text("以前の送信設定で再接続")}
        }
    }
}

@Composable
private fun DashboardBattery(d:JSONObject){
    val showLevel=fieldVisible(d,"level")
    val showStatus=fieldVisible(d,"status")
    if(!showLevel && !showStatus)return
    val level=batteryLevel(d)
    val colors=MaterialTheme.colorScheme
    val foreground=if(isLowBattery(d))colors.error else colors.primary
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        if(showLevel) Text(level?.let{"$it%"}?:"残量不明",style=MaterialTheme.typography.displayMedium,fontWeight=FontWeight.SemiBold)
        if(showStatus) Text(batteryStatus(d),if(showLevel) Modifier.weight(1f).padding(start=12.dp) else Modifier,style=MaterialTheme.typography.titleMedium,textAlign=if(showLevel) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start)
    }
    if(level!=null)LinearProgressIndicator(
        progress={level/100f},
        modifier=Modifier.fillMaxWidth(),
        color=foreground
    )
}

@Composable
private fun DetailMetric(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,
            textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun SignalMetric(label:String,value:String,level:Int,wifi:Boolean){
    val colors=MaterialTheme.colorScheme
    val max=if(wifi)3 else 4
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Canvas(Modifier.size(24.dp).semantics{contentDescription=if(level in 0..max)"電波 $level / $max" else "電波不明"}){
            if(wifi){
                for(i in 1..3){
                    val radius=size.width*i/7f
                    drawArc(color=if(level>=i)colors.primary else colors.outlineVariant,
                        startAngle=225f,sweepAngle=90f,useCenter=false,
                        topLeft=androidx.compose.ui.geometry.Offset(center.x-radius,size.height*0.8f-radius),
                        size=androidx.compose.ui.geometry.Size(radius*2,radius*2),
                        style=androidx.compose.ui.graphics.drawscope.Stroke(width=2.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round))
                }
                drawCircle(if(level>0)colors.primary else colors.outlineVariant,1.5.dp.toPx(),androidx.compose.ui.geometry.Offset(center.x,size.height*0.8f))
            }else{
                val width=size.width/6f
                for(i in 1..4){
                    val height=size.height*i/5f
                    drawRoundRect(if(level>=i)colors.primary else colors.outlineVariant,
                        topLeft=androidx.compose.ui.geometry.Offset((i-1)*size.width/4f,size.height-height),
                        size=androidx.compose.ui.geometry.Size(width,height),cornerRadius=androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
                }
            }
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(label,style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
            Text(value,style=MaterialTheme.typography.bodyMedium)
        }
    }
}
