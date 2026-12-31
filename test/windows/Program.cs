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
    var payload=System.Text.Json.JsonSerializer.SerializeToUtf8Bytes(release);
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
        var device=(await api.Call("devices",new{name="Queue test",fields=new[]{"level","wifi","cell"}}))["id"]!.ToString();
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
        await api.Call("devices/"+device+"/fields",new{fields=new[]{"level","wifi"}});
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
