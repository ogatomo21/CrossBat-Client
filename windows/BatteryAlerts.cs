using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
namespace CrossBat;

internal sealed record BatteryAlert(string Id,string Device,string DeviceName,int Level,int Threshold,long Created,string Kind="low");
internal enum AlertPoll { NotDue, NoEvents, Accepted, TrayUnavailable, NetworkError, StorageError }

/// <summary>Local opt-in, account-bound cursor and dedupe; never stores device names or measurements.</summary>
internal sealed class BatteryAlerts {
    internal sealed record State(bool Enabled,long After,List<string> Seen);
    const int MaxSeen=256;
    readonly string path;
    readonly byte[] entropy;
    State state=new(false,0,[]);
    DateTimeOffset nextPoll=DateTimeOffset.MinValue;
    int failures;
    bool storageFailed;
    int pollInFlight;
    public static string FilePath(string folder)=>Path.Combine(folder,"notifications.bin");
    public bool Enabled=>state.Enabled;
    // Invalidate any awaited poll before account reset; do not write old session state.
    public void Deactivate()=>state=new(false,0,[]);
    public bool StorageFailed=>storageFailed;
    internal long After=>state.After;
    internal DateTimeOffset NextPoll=>nextPoll;

    public BatteryAlerts(string folder,string host,string token) {
        path=FilePath(folder);
        entropy=SHA256.HashData(Encoding.UTF8.GetBytes("CrossBat/notifications/v1\n"+host+"\n"+token));
        if(!File.Exists(path))return;
        try {
            if(new FileInfo(path).Length>128*1024)throw new InvalidDataException();
            var clear=ProtectedData.Unprotect(File.ReadAllBytes(path),entropy,DataProtectionScope.CurrentUser);
            try {
                var saved=JsonSerializer.Deserialize(clear, PersistedJson.Default.BatteryAlertsState);
                if(saved==null||saved.After<0||saved.Seen==null||saved.Seen.Count>MaxSeen||
                    saved.Seen.Any(id=>!ValidId(id)))throw new InvalidDataException();
                state=saved;
            }finally {CryptographicOperations.ZeroMemory(clear);}
        }catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or CryptographicException or JsonException or InvalidDataException) {
            storageFailed=true; // fail closed; explicit opt-in can repair unusable state
        }
    }

    void Commit(State next) {
        var clear=JsonSerializer.SerializeToUtf8Bytes(next, PersistedJson.Default.BatteryAlertsState);
        byte[] encrypted;
        try {encrypted=ProtectedData.Protect(clear,entropy,DataProtectionScope.CurrentUser);}
        finally {CryptographicOperations.ZeroMemory(clear);}
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var temp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
        try {File.WriteAllBytes(temp,encrypted);File.Move(temp,path,true);state=next;}
        finally {File.Delete(temp);}
    }
    public void SetEnabled(bool enabled) {
        if(enabled==state.Enabled&&!storageFailed)return;
        // Cursor zero means initialization is pending. Ask the server for its current watermark.
        try {Commit(new(enabled,0,[]));}
        catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or CryptographicException) {
            state=new(false,0,[]);storageFailed=true;throw;
        }
        storageFailed=false;failures=0;nextPoll=DateTimeOffset.MinValue;
    }
    static bool ValidId(string? id)=>id is {Length:>0 and <=128}&&!id.Any(char.IsControl);
    static (List<BatteryAlert> Events,long Next) Parse(JsonNode response,long after) {
        if(response is not JsonObject root||root["events"] is not JsonArray rows||rows.Count>100)throw new InvalidDataException();
        if(after==0){
            if(rows.Count!=0||root["nextAfter"] is not JsonValue nv||!nv.TryGetValue<long>(out var initial)||initial<=0)throw new InvalidDataException();
            return([],initial);
        }
        long cursor=after;
        var events=new List<BatteryAlert>();
        foreach(var row in rows) {
            if(row is not JsonObject o)throw new InvalidDataException();
            var id=o["id"]?.GetValue<string>();
            var device=o["device"]?.GetValue<string>();
            var name=o["deviceName"]?.GetValue<string>();
            var kind=o["kind"]?.GetValue<string>()??"low";
            var level=o["level"]?.GetValue<int>()??-1;
            if(
               o["threshold"] is not JsonValue tv||!tv.TryGetValue<int>(out var threshold)||
               o["created"] is not JsonValue cv||!cv.TryGetValue<long>(out var created)||
               !ValidId(id)||!ValidId(device)||name is not {Length:>0 and <=256}||
               threshold<(kind is "above" or "test"?0:1)||threshold>100||level>100||created<=cursor||
               !(kind switch {"low"=>level>=0&&level<=threshold,"below"=>level>=0&&level<threshold,
                 "above"=>level>threshold,"test"=>level==-1&&threshold==0&&device=="test","full" or "connected" or "disconnected"=>true,_=>false}))
                throw new InvalidDataException();
            events.Add(new(id!,device!,name,level,threshold,created,kind));cursor=created;
        }
        if(root["nextAfter"]?.GetValue<long>()!=cursor)throw new InvalidDataException();
        return(events,cursor);
    }
    AlertPoll Backoff(DateTimeOffset now,AlertPoll result) {
        failures=Math.Min(failures+1,5);nextPoll=now.AddMinutes(Math.Min(15,1<<failures));return result;
    }
    public async Task<AlertPoll> Poll(DateTimeOffset now,bool trayAvailable,
        Func<string,Task<JsonNode>> fetch,Func<IReadOnlyList<BatteryAlert>,bool> notify,bool wake=false) {
        if(Interlocked.Exchange(ref pollInFlight,1)!=0)return AlertPoll.NotDue;
        try{return await PollCore(now,trayAvailable,fetch,notify,wake);}
        finally{Volatile.Write(ref pollInFlight,0);}
    }
    async Task<AlertPoll> PollCore(DateTimeOffset now,bool trayAvailable,
        Func<string,Task<JsonNode>> fetch,Func<IReadOnlyList<BatteryAlert>,bool> notify,bool wake) {
        if(!Enabled||storageFailed||(now<nextPoll&&(!wake||failures>0)))return AlertPoll.NotDue;
        var requested=state;
        if(!trayAvailable)return Backoff(now,AlertPoll.TrayUnavailable);
        nextPoll=now.AddMinutes(1);
        List<BatteryAlert> events;long next;
        try {
            var payload=await fetch("automation-events?after="+(requested.After==0?"now":requested.After.ToString(CultureInfo.InvariantCulture))+"&channel=windows&v=3");
            if(!ReferenceEquals(state,requested)||!Enabled||storageFailed)return AlertPoll.NotDue;
            (events,next)=Parse(payload,requested.After);
        }catch(Exception ex) when(ex is HttpRequestException or TaskCanceledException or JsonException or InvalidDataException or InvalidOperationException or FormatException) {
            return ReferenceEquals(state,requested)&&Enabled&&!storageFailed?Backoff(now,AlertPoll.NetworkError):AlertPoll.NotDue;
        }
        var seen=state.Seen.ToHashSet(StringComparer.Ordinal);
        var fresh=events.Where(e=>seen.Add(e.Id)).ToList();
        if(events.Count==0&&next==After){failures=0;return AlertPoll.NoEvents;}
        var prior=state;
        // Persist before handing the group to Windows: prefer no repeat after a crash.
        // A rejected shell call rolls the cursor back and retries later.
        try {Commit(new(true,next,state.Seen.Concat(fresh.Select(e=>e.Id)).TakeLast(MaxSeen).ToList()));}
        catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or CryptographicException) {
            state=new(false,prior.After,prior.Seen);storageFailed=true;return AlertPoll.StorageError;
        }
        if(fresh.Count==0){failures=0;return AlertPoll.NoEvents;}
        if(notify(fresh)){failures=0;return AlertPoll.Accepted;}
        try {Commit(prior);}
        catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or CryptographicException) {
            state=new(false,next,state.Seen);storageFailed=true;return AlertPoll.StorageError;
        }
        return Backoff(now,AlertPoll.TrayUnavailable);
    }
    static string SafeName(string value) {
        var result=new StringBuilder();
        foreach(var rune in value.EnumerateRunes()){
            var cat=Rune.GetUnicodeCategory(rune);
            if(cat is UnicodeCategory.Control or UnicodeCategory.Format or UnicodeCategory.LineSeparator or UnicodeCategory.ParagraphSeparator)continue;
            if(result.Length+rune.Utf16SequenceLength>40)break;
            result.Append(rune);
        }
        return string.IsNullOrWhiteSpace(result.ToString())?"端末":result.ToString().Trim();
    }
    public static string Message(IReadOnlyList<BatteryAlert> events) {
        var lines=events.Take(3).Select(e=>e.Kind=="test"?"【テスト通知】通知の受信を確認できました。":SafeName(e.DeviceName)+"："+(e.Kind switch {
            "connected"=>"充電器に接続されました","disconnected"=>"充電器から取り外されました","full"=>"満充電になりました",
            _=>$"{e.Level}%（設定 {e.Threshold}%）"} )).ToList();
        if(events.Count>3)lines.Add($"ほか {events.Count-3} 件");
        return string.Join("\n",lines);
    }
}
