package net.ogatomo.crossbat

import android.content.*
import android.net.Uri
import android.os.*
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
            }else if(dark)darkColorScheme() else lightColorScheme()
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
                val options=mapOf("level" to "バッテリー残量","status" to "充電状態","plugged" to "外部電源","temperatureC" to "バッテリー温度","wifi" to "Wi-Fiの電波強度","cell" to "モバイル通信の電波強度")
                var fields by remember{mutableStateOf(emptySet<String>())}
                var editing by remember{mutableStateOf(false)}
                var name by remember{mutableStateOf(Build.MODEL)}
                var email by remember{mutableStateOf("")}
                var linked by remember{mutableStateOf<String?>(null)}
                var devices by remember{mutableStateOf(emptyList<JSONObject>())}
                var sync by remember{mutableStateOf(false)}
                var busy by remember{mutableStateOf(false)}
                var selected by remember{mutableStateOf<JSONObject?>(null)}
                val scope=rememberCoroutineScope()
                fun clear(){
                    session?.logout()
                    session?.schedule()
                    editing=false;fields=emptySet<String>();session=null;devices=emptyList();linked=null;email="";stats=false;sync=false;selected=null
                }
                fun runAction(block:suspend ()->Unit){
                    if(busy)return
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
                        }catch(e:Exception){message="接続先、Googleアカウント、通信状態を確認してください"}
                        finally{busy=false}
                    }
                }
                suspend fun refresh(upload:Boolean){
                    val api=session?:return
                    val me=withContext(Dispatchers.IO){JSONObject(api.request("me"))}
                    email=me.getString("email")
                    hasPlus=me.hasPlus()
                    linked=if(me.isNull("device"))null else me.getString("device")
                    if(linked==null){if(editing)fields=emptySet();editing=false;api.resetQueue()}
                    if(linked==null)api.prefs.edit().putBoolean("sync",false).putBoolean("stats",false).apply()
                    sync=api.prefs.getBoolean("sync",false)
                    stats=hasPlus&&api.prefs.getBoolean("stats",false)
                    if(!hasPlus)api.prefs.edit().putBoolean("stats",false).apply()
                    api.schedule()
                    devices=withContext(Dispatchers.IO){
                        if(sync&&upload)api.send()
                        val list=JSONArray(api.request("devices"))
                        List(list.length()){list.getJSONObject(it)}
                    }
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
                LaunchedEffect(session){
                    if(session!=null)while(true){delay(60000);if(!busy)runAction{refresh(false)}}
                }
                Scaffold{padding->
                    LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(),contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                        item{
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Image(painterResource(R.drawable.crossbat),null,Modifier.size(44.dp))
                                Text("CrossBat",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.SemiBold)
                            }
                            if(email.isNotBlank())Text(email,color=colors.primary)
                            if(busy)Row(
                                modifier=Modifier.fillMaxWidth().padding(top=8.dp),
                                verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(12.dp)
                            ){
                                ContainedLoadingIndicator(Modifier.size(36.dp))
                                Text("処理中…",style=type.bodyMedium,
                                    modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
                            }
                            if(message.isNotBlank())Surface(
                                modifier=Modifier.fillMaxWidth().padding(top=12.dp),
                                shape=MaterialTheme.shapes.medium,
                                color=colors.surfaceContainerHigh,
                                contentColor=colors.onSurface
                            ){
                                Text(message,Modifier.padding(12.dp).semantics{liveRegion=LiveRegionMode.Polite},style=type.bodyMedium)
                            }
                        }
                        val api=session
                        if(api==null){
                            item{
                                Welcome(busy){login()}
                            }

                        }else{
                            item{
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    Button({runAction{refresh(true)}},modifier=Modifier.weight(1f).heightIn(min=48.dp),enabled=!busy){Text("今すぐ更新")}
                                    TextButton({runAction{try{withContext(Dispatchers.IO){api.request("auth/logout",JSONObject())}}finally{clear()}}},modifier=Modifier.heightIn(min=48.dp),enabled=!busy){Text("ログアウト")}
                                }
                            }
                            if(linked==null||editing)item{
                                if(linked==null){
                                    Text("この端末を追加",style=type.headlineSmall)
                                    Text("端末一覧に表示する名前と、同期する情報を選んでください。",Modifier.padding(vertical=10.dp),color=colors.onSurfaceVariant)
                                }
                                if(linked==null)OutlinedTextField(name,{name=it.take(64)},label={Text("この端末の名前")},singleLine=true,modifier=Modifier.fillMaxWidth())
                                Text("送信する項目（${fields.size}件選択中）",Modifier.padding(top=20.dp),style=MaterialTheme.typography.titleMedium)
                                if(fields.isEmpty())Text("1つ以上選んでください",color=colors.onSurfaceVariant)
                                options.forEach{(field,title)->
                                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(field in fields,enabled=!busy,role=Role.Checkbox){on->fields=if(on)fields+field else fields-field},verticalAlignment=Alignment.CenterVertically){
                                        Checkbox(field in fields,null,Modifier.padding(12.dp),enabled=!busy)
                                        Text(title)
                                    }
                                }
                                if(editing){
                                    Row{
                                        FilledTonalButton({runAction{
                                            withContext(Dispatchers.IO){api.request("devices/$linked/fields",JSONObject().put("fields",JSONArray(fields)))}
                                            editing=false
                                            refresh(true)
                                        }},enabled=!busy&&fields.isNotEmpty()){Text("保存")}
                                        TextButton({editing=false},enabled=!busy){Text("キャンセル")}
                                    }
                                }else Button({register(null)},Modifier.fillMaxWidth().heightIn(min=52.dp),enabled=!busy&&name.isNotBlank()&&fields.isNotEmpty()){Text("この端末を登録して同期")}
                            }else item{
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                    Column(Modifier.weight(1f)){
                                        Text("この端末のデータを送信",style=type.titleMedium)
                                        Text(if(sync)"バックグラウンド同期を有効にしています" else "送信は停止中",
                                            style=type.bodySmall,color=colors.onSurfaceVariant)
                                    }
                                    Switch(sync,{on->
                                        sync=on;api.prefs.edit().putBoolean("sync",on).apply();api.schedule()
                                        if(on)runAction{refresh(true)}
                                    },enabled=!busy)
                                }
                                OutlinedButton({runAction{
                                    val saved=withContext(Dispatchers.IO){JSONObject(api.request("me")).getJSONArray("fields")}
                                    fields=List(saved.length()){saved.getString(it)}.toSet()
                                    editing=true
                                }},enabled=!busy){Text("送信項目を変更")}
                                if(sync&&hasPlus){
                                    Text("1日1回、Shizukuで画面点灯時間と推定消費量を集計し、集計値だけを送信します。",style=MaterialTheme.typography.bodyMedium)
                                    OutlinedButton({
                                        if(stats){
                                            stats=false;api.prefs.edit().putBoolean("stats",false).apply();api.schedule()
                                        }else runAction{
                                            withContext(Dispatchers.IO){api.request("devices/$linked/battery-stats")}
                                            if(!Shizuku.pingBinder())message="Shizukuを起動してください"
                                            else if(Shizuku.checkSelfPermission()==0)enableStats()
                                            else Shizuku.requestPermission(42)
                                        }
                                    },enabled=!busy){Text(if(stats)"電池統計を停止" else "電池統計を有効にする")}
                                    if(stats){
                                        Text(api.prefs.getString("statsMessage",null)?:"初回の収集を待っています")
                                        val last=api.prefs.getLong("lastStats",0)
                                        if(last>0)Text("最終取得　"+DateFormat.format("MM/dd HH:mm",last))
                                    }
                                }
                            }
                            item{
                                val low=devices.count{isLowBattery(it)}
                                Text("端末一覧",style=type.headlineSmall)
                                Text("${devices.size}台"+if(low>0)" · 充電推奨 ${low}台" else "",
                                    style=type.bodyMedium,color=if(low>0)colors.error else colors.onSurfaceVariant)
                                if(devices.isEmpty())Surface(
                                    modifier=Modifier.fillMaxWidth().padding(top=8.dp),
                                    shape=MaterialTheme.shapes.large,color=colors.surfaceContainer
                                ){
                                    Text("まだ登録されている端末はありません。",Modifier.padding(20.dp),
                                        style=type.bodyMedium,color=colors.onSurfaceVariant)
                                }
                            }
                            items(devices,key={it.getString("id")}){d->
                                DashboardDeviceCard(
                                    d=d,
                                    own=linked==d.optString("id"),
                                    canReconnect=linked==null&&d.optString("kind")=="android",
                                    busy=busy,
                                    onSelect={selected=d},
                                    onReconnect={register(d.getString("id"))}
                                )
                            }
                        }
                    }
                }
                selected?.let{original->
                    val d=devices.firstOrNull{it.optString("id")==original.optString("id")}?:original
                    ModalBottomSheet(onDismissRequest={selected=null}){
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp).padding(bottom=24.dp),
                            verticalArrangement=Arrangement.spacedBy(14.dp)
                        ){
                            Text(platformLabel(d),style=type.labelLarge,color=colors.onSurfaceVariant)
                            Text(d.optString("name"),style=type.headlineSmall)
                            DashboardBattery(d)
                            Text(deviceFreshness(d),style=type.bodyMedium,color=colors.onSurfaceVariant)
                            if(fieldVisible(d,"temperatureC")){
                                DetailMetric("バッテリー温度",if(d.isNull("temperatureC"))"不明" else d.optDouble("temperatureC").toString()+" ℃")
                            }
                            if(fieldVisible(d,"plugged")){
                                DetailMetric("外部電源",when(d.optInt("plugged",-1)){1->"接続中";0->"未接続";else->"不明"})
                            }
                            if(fieldVisible(d,"wifi"))DetailMetric("Wi-Fi",signalLabel(d,"wifi",3))
                            if(fieldVisible(d,"cell"))DetailMetric("モバイル通信",signalLabel(d,"cell",4))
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

private fun batteryLevel(d:JSONObject)=d.optInt("level",-1).takeIf{it in 0..100}

private fun isLowBattery(d:JSONObject):Boolean{
    val measured=d.optLong("measured",0)
    return batteryLevel(d)?.let{it<=20}==true &&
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
    if(!d.isNull(field))return true
    val fields=d.optJSONArray("fields")?:return false
    return (0 until fields.length()).any{fields.optString(it)==field}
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
    val container=when{low->colors.errorContainer;own->colors.primaryContainer;else->colors.surfaceContainer}
    val content=when{low->colors.onErrorContainer;own->colors.onPrimaryContainer;else->colors.onSurface}
    Card(onClick=onSelect, modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.extraLarge,
        colors=CardDefaults.cardColors(containerColor=container,contentColor=content)){
        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(platformLabel(d)+if(own)" · この端末" else "",style=MaterialTheme.typography.labelLarge)
                Text(d.optString("name"),style=MaterialTheme.typography.titleLarge,
                    fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            DashboardBattery(d)
            if(low)Text("充電をおすすめします",style=MaterialTheme.typography.labelLarge)
            Text(deviceFreshness(d),style=MaterialTheme.typography.bodySmall)
            Text("詳細を見る ›",style=MaterialTheme.typography.labelLarge)
            if(canReconnect)TextButton(onReconnect,enabled=!busy){Text("以前の送信設定で再接続")}
        }
    }
}

@Composable
private fun DashboardBattery(d:JSONObject){
    val level=batteryLevel(d)
    val colors=MaterialTheme.colorScheme
    val foreground=if(isLowBattery(d))colors.error else colors.primary
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        Text(level?.let{"$it%"}?:"–",style=MaterialTheme.typography.displayMedium,fontWeight=FontWeight.SemiBold)
        Text(batteryStatus(d),Modifier.weight(1f).padding(start=12.dp),style=MaterialTheme.typography.titleMedium,textAlign=androidx.compose.ui.text.style.TextAlign.End)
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
        Text(value,style=MaterialTheme.typography.titleMedium)
    }
}
