using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using CrossBat;

static void Check(bool ok) {
    if (!ok) throw new InvalidOperationException("Queue check failed");
}
var root = Directory.CreateTempSubdirectory("crossbat-queue-").FullName;
var file = Path.Combine(root,"reports.bin");
var now = DateTime.UtcNow;
ReportQueue Load() => new(root,"https://example.test","session1");
JsonObject Sample(int n) => new() {
    ["eventId"]="original-event-"+n, ["measuredAt"]=now.AddMinutes(n),
    ["level"]=32, ["wifi"]=2, ["cell"]=3
};
try {
    using var signer=ECDsa.Create(ECCurve.NamedCurves.nistP256);
    var pin=Convert.ToBase64String(signer.ExportSubjectPublicKeyInfo());
    byte[] msi=Encoding.UTF8.GetBytes("test package");
    var release=new Updates.Release("0.1.1","https://example.test/update.msi",Convert.ToHexString(SHA256.HashData(msi)),msi.Length);
    var payload=System.Text.Json.JsonSerializer.SerializeToUtf8Bytes(release, UpdateJson.Default.Release);
    var manifest=new Updates.Manifest(Convert.ToBase64String(payload),Convert.ToBase64String(signer.SignData(payload,HashAlgorithmName.SHA256)));
    Check(Updates.Verify(manifest,pin,new Version(0,1,0,0))==release);
    Check(Updates.Verify(manifest,pin,new Version(0,1,1,0))==null);
    Check(Updates.Verify(manifest,pin,new Version(1,0,0,0))==null);
    Check(Updates.Matches(new MemoryStream(msi),release));
    msi[0]^=1;
    Check(!Updates.Matches(new MemoryStream(msi),release));
    payload[0]^=1;
    try{Updates.Verify(manifest with { Payload=Convert.ToBase64String(payload) },pin,new Version(0,1,0));Check(false);}
    catch(CryptographicException){}
    Console.WriteLine("Update signature, downgrade and package checks passed");
    // Verify persisted V1 Pascal-case JSON produced by the existing non-AOT builds.
    var oldQueueFile=Path.Combine(root,"reports.bin");
    var legacyQueueFixture=Encoding.UTF8.GetBytes("{\"Device\":\"legacy\",\"Fields\":[\"level\"],\"Rows\":[{\"eventId\":\"legacy-event\",\"measuredAt\":\"2027-01-02T00:00:00Z\",\"level\":null}]}");
    var oldEntropy=SHA256.HashData(Encoding.UTF8.GetBytes("CrossBat/reports/v1\nhttps://example.test\nsession1"));
    File.WriteAllBytes(oldQueueFile,ProtectedData.Protect(legacyQueueFixture,oldEntropy,DataProtectionScope.CurrentUser));
    var oldQueue=Load(); Check(oldQueue.Count==1&&oldQueue.Fields!.Contains("level"));
    await oldQueue.Flush(row=>{Check(row.ContainsKey("level")&&row["level"]==null&&row["eventId"]!.GetValue<string>()=="legacy-event");return Task.CompletedTask;});
    oldQueue.Clear();
    var legacyAlertDir=Path.Combine(root,"legacy-alerts"); Directory.CreateDirectory(legacyAlertDir);
    var oldAlertEntropy=SHA256.HashData(Encoding.UTF8.GetBytes("CrossBat/notifications/v1\nhttps://example.test\nsession1"));
    File.WriteAllBytes(BatteryAlerts.FilePath(legacyAlertDir),ProtectedData.Protect(Encoding.UTF8.GetBytes("{\"Enabled\":true,\"After\":1234,\"Seen\":[\"legacy-id\"]}"),oldAlertEntropy,DataProtectionScope.CurrentUser));
    var oldAlert=new BatteryAlerts(legacyAlertDir,"https://example.test","session1"); Check(oldAlert.Enabled&&oldAlert.After==1234);
    File.Delete(BatteryAlerts.FilePath(legacyAlertDir)); Directory.Delete(legacyAlertDir);
    Console.WriteLine("Legacy V1 Pascal-case DPAPI data and explicit null compatible");
    var queue=Load();
    queue.Configure("phone",["level","wifi","cell"]);
    queue.Enqueue(Sample(-1441));
    queue.Enqueue(Sample(0));
    var data=File.ReadAllBytes(file);
    Check(!Encoding.UTF8.GetString(data).Contains("original-event"));
    try { new ReportQueue(root,"https://example.test","session2"); Check(false); }
    catch(CryptographicException) {}
    queue=Load();
    queue.Trim(now);
    Check(queue.Count==1);
    try { await queue.Flush(_=>throw new HttpRequestException()); Check(false); }
    catch(HttpRequestException) {}
    queue=Load();
    Check(queue.Count==1);
    queue.Configure("phone",["wifi"]);
    queue=Load();
    await queue.Flush(row=>{
        Check(row.Count==3 && row["wifi"]!.GetValue<int>()==2);
        Check(row["eventId"]!.GetValue<string>()=="original-event-0");
        Check(row["measuredAt"]!.GetValue<DateTime>()==now);
        return Task.CompletedTask;
    });
    Check(Load().Count==0);
    queue.Configure("phone",["level","wifi","cell"]);
    queue.Enqueue(Sample(-1));
    queue.Enqueue(Sample(0));
    queue.Configure("phone",["level","wifi"],resampling:true);
    Check(Load().Count==1);
    queue.Configure("phone",["cell"]);
    Check(Load().Count==0);
    queue.Configure("phone",["level","wifi","cell"]);
    for(int i=-100;i<=0;i++)queue.Enqueue(Sample(i));
    Check(Load().Count==100);
    int n=-99;
    await queue.Flush(row=>{
        Check(row["eventId"]!.GetValue<string>()=="original-event-"+n++);
        return Task.CompletedTask;
    });
    Check(Load().Count==90);
    queue.Configure("other",["wifi"]);
    Check(Load().Count==0);
    var bytes=File.ReadAllBytes(file);
    bytes[^1]^=1;
    File.WriteAllBytes(file,bytes);
    try {Load();Check(false);}catch(CryptographicException) {}
    Check(File.ReadAllBytes(file).SequenceEqual(bytes));
    queue.Clear();
    Check(!File.Exists(file));
    Console.WriteLine("Windows DPAPI queue checks passed");
    var migration=Path.Combine(root,"migration");
    var legacy=new Api(migration){Host="http://127.0.0.1:1234",Token="legacy-token",Paused=true};
    legacy.Save();
    var legacyQueue=new ReportQueue(migration,legacy.Host,legacy.Token!);
    legacyQueue.Configure("legacy-device",["level"]);legacyQueue.Enqueue(Sample(0));
    var current=new Api(migration);
    Check(!current.Load()&&current.Token==null&&current.Host=="https://crossbat.ogatomo.net");
    Check(!File.Exists(ReportQueue.FilePath(migration)));
    var archive=Directory.GetDirectories(migration).Single();
    var restored=new Api(archive);Check(restored.Load(allowDevelopment:true)&&restored.Token==legacy.Token);
    Check(new ReportQueue(archive,legacy.Host,legacy.Token!).Count==1);
    Directory.Delete(migration,true);
    Console.WriteLine("Legacy development connection isolated without upload");
    var alertsDir=Path.Combine(root,"alerts");
    var alertFile=BatteryAlerts.FilePath(alertsDir);
    var start=new DateTimeOffset(now);
    long cursor=start.ToUnixTimeMilliseconds();
    BatteryAlerts Alerts()=>new(alertsDir,"https://example.test","session1");
    JsonNode EventResponse(long after,params (string id,long created,int level,int threshold)[] values) {
        var events=new JsonArray();
        foreach(var v in values)events.Add((JsonNode)new JsonObject{
            ["id"]=v.id,["device"]="phone",["deviceName"]="端末A",["level"]=v.level,
            ["threshold"]=v.threshold,["created"]=v.created
        });
        return new JsonObject{["events"]=events,["nextAfter"]=values.Length==0?after:values[^1].created};
    }
    var alerts=Alerts();
    int callCount=0,noticeCount=0;
    Func<string,Task<JsonNode>> ShouldNotFetch=_=>throw new InvalidOperationException("Fetch not expected");
    Check(!alerts.Enabled && await alerts.Poll(start,true,ShouldNotFetch,_=>false)==AlertPoll.NotDue);
    alerts.SetEnabled(true);
    Check(alerts.Enabled&&Alerts().Enabled&&alerts.After==0);
    Check(await alerts.Poll(start.AddMinutes(-1),true,path=>{
        Check(path=="automation-events?after=now&channel=windows&v=3");
        return Task.FromResult(EventResponse(cursor));
    },_=>{Check(false);return false;})==AlertPoll.NoEvents);
    Check(Alerts().After==cursor);
    Check(!new BatteryAlerts(alertsDir,"https://example.test","session2").Enabled);
    var response=EventResponse(cursor,("evt-1",cursor+1,20,20),("evt-2",cursor+2,10,30));
    Check(await alerts.Poll(start,true,path=>{
        callCount++;
        Check(path==$"automation-events?after={cursor}&channel=windows&v=3");
        return Task.FromResult(response);
    },batch=>{
        noticeCount+=batch.Count;
        Check(BatteryAlerts.Message(batch).Contains("20%")&&BatteryAlerts.Message(batch).Length<=255);
        return true;
    })==AlertPoll.Accepted);
    Check(callCount==1&&noticeCount==2&&Alerts().After==cursor+2);
    var stateCipher=File.ReadAllBytes(alertFile);
    Check(!Encoding.UTF8.GetString(stateCipher).Contains("evt-1")&&!Encoding.UTF8.GetString(stateCipher).Contains("端末A"));
    Check(await alerts.Poll(start.AddSeconds(30),true,ShouldNotFetch,_=>false)==AlertPoll.NotDue);
    Check(await alerts.Poll(start.AddSeconds(31),true,_=>Task.FromResult(EventResponse(cursor+2)),_=>{Check(false);return false;},wake:true)==AlertPoll.NoEvents);
    alerts=Alerts();
    // A repeated ID from an unexpected replay must not produce another alert.
    Check(await alerts.Poll(start.AddMinutes(1),true,_=>Task.FromResult(EventResponse(cursor+2,("evt-1",cursor+3,19,20))),
        _=>{noticeCount++;return true;})==AlertPoll.NoEvents);
    Check(noticeCount==2&&Alerts().After==cursor+3);
    Check(await alerts.Poll(start.AddMinutes(2),true,_=>Task.FromResult(EventResponse(cursor+3,("bad",cursor+4,80,20))),
        _=>{noticeCount++;return true;})==AlertPoll.NetworkError);
    Check(alerts.After==cursor+3&&alerts.NextPoll==start.AddMinutes(4));
    Check(await alerts.Poll(start.AddMinutes(3),true,ShouldNotFetch,_=>false)==AlertPoll.NotDue);
    Check(await alerts.Poll(start.AddMinutes(4),true,_=>Task.FromResult(EventResponse(cursor+3,("evt-3",cursor+4,15,20))),
        _=>false)==AlertPoll.TrayUnavailable);
    Check(Alerts().After==cursor+3);
    Check(await alerts.Poll(start.AddMinutes(8),true,_=>Task.FromResult(EventResponse(cursor+3,("evt-3",cursor+4,15,20))),
        _=>true)==AlertPoll.Accepted);
    Check(Alerts().After==cursor+4);
    Check(await alerts.Poll(start.AddMinutes(9),false,ShouldNotFetch,_=>false)==AlertPoll.TrayUnavailable);
    alerts.SetEnabled(false);
    Check(!Alerts().Enabled&&await alerts.Poll(start.AddMinutes(11),true,ShouldNotFetch,_=>false)==AlertPoll.NotDue);
    alerts.SetEnabled(true);
    Check(Alerts().After==0);
    Check(await alerts.Poll(start.AddMinutes(12),true,path=>{
        Check(path=="automation-events?after=now&channel=windows&v=3");
        return Task.FromResult(EventResponse(cursor+750000));
    },_=>{Check(false);return false;})==AlertPoll.NoEvents);
    Check(Alerts().After==cursor+750000);
    // A delayed response after disabling notifications (even with a new opt-in)
    // must not advance the new cursor or emit the previous event.
    var late=new TaskCompletionSource<JsonNode>(TaskCreationOptions.RunContinuationsAsynchronously);
    var latePoll=alerts.Poll(start.AddMinutes(13),true,_=>late.Task,_=>{Check(false);return true;});
    Check(await alerts.Poll(start.AddMinutes(14),true,ShouldNotFetch,_=>false)==AlertPoll.NotDue);
    alerts.SetEnabled(false);
    alerts.SetEnabled(true);
    late.SetResult(EventResponse(cursor+750000,("late",cursor+750001,15,20)));
    Check(await latePoll==AlertPoll.NotDue);
    Check(Alerts().Enabled&&Alerts().After==0);
    Check(await alerts.Poll(start.AddMinutes(15),true,_=>Task.FromResult(EventResponse(cursor+750010)),_=>false)==AlertPoll.NoEvents);
    var sample=new JsonObject{["events"]=new JsonArray(new JsonObject{["id"]="test-uuid",["device"]="test",["deviceName"]="CrossBat",["level"]=null,["threshold"]=0,["kind"]="test",["created"]=cursor+750011}),["nextAfter"]=cursor+750011};
    Check(await alerts.Poll(start.AddMinutes(16),true,_=>Task.FromResult<JsonNode>(sample),batch=>{
        Check(BatteryAlerts.Message(batch).Contains("テスト通知")&&!BatteryAlerts.Message(batch).Contains("%"));return true;
    })==AlertPoll.Accepted);
    var dirtyName=new BatteryAlert("x","phone","端末A\u202E\n"+new string('A',100),20,20,cursor);
    var grouped=BatteryAlerts.Message(new[]{dirtyName,dirtyName,dirtyName,dirtyName});
    Check(!grouped.Contains('\u202E')&&grouped.Contains("ほか 1 件")&&grouped.Length<=255);
    var alertApi=new Api(alertsDir){Token="session1",Host="https://example.test"};
    alertApi.Save();alertApi.Token=null;alertApi.Save();
    Check(!File.Exists(alertFile));
    Directory.Delete(alertsDir);
    Console.WriteLine("Windows low-battery alerts: opt-in, DPAPI identity, cursor, replay, validation, backoff, tray retry, logout passed");
    if(args.Length==1){
        var origin=new Uri(args[0]);
        Check(origin.IsLoopback && origin.Scheme=="http");
        var fresh=Path.Combine(root,"first-login");
        Check(!Directory.Exists(fresh));
        var login=new Api(fresh);
        await login.Login(origin.GetLeftPart(UriPartial.Authority),"");
        var api=new Api(fresh);
        api.Load(allowDevelopment:true);
        Check(api.Token!=null && api.Token==login.Token && api.Host==login.Host);
        login.Token=null;
        login.Save();
        Directory.Delete(fresh);
        Console.WriteLine("First login and DPAPI session restore passed");
        var device=(await api.Call("devices",new JsonObject{["name"]="Queue test",["fields"]=new JsonArray("level","wifi","cell")}))["id"]!.ToString();
        ReportQueue Restart()=>new(root,api.Host,api.Token!);
        queue=Restart();
        queue.Configure(device,["level","wifi","cell"]);
        queue.Enqueue(Sample(-1));
        queue.Enqueue(Sample(0));
        try{
            await queue.Flush(async row=>{
                await api.Call("reports",row);
                throw new HttpRequestException("Simulated lost acknowledgement");
            });
        }catch(HttpRequestException e) when(e.Message=="Simulated lost acknowledgement"){}
        queue=Restart();
        Check(queue.Count==2);
        await api.Call("devices/"+device+"/fields",new JsonObject{["fields"]=new JsonArray("level","wifi")});
        var fields=(await api.Call("me"))["fields"]!.AsArray().Select(x=>x!.ToString()).ToHashSet();
        queue.Configure(device,fields);
        await queue.Flush(row=>api.Call("reports",row));
        var history=(await api.Call("devices/"+device+"/history")).AsArray();
        Check(Restart().Count==0 && history.Count==2);
        Check(history[0]!["cell"]!.GetValue<int>()==3 && history[1]!["cell"]==null);
        Console.WriteLine("HTTP retry, deduplication and field checks passed");
    }
} finally {
    File.Delete(file);
    Directory.Delete(root);
}
